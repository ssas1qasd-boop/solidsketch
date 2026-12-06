#!/usr/bin/env python3
"""Owner 2026-12-06 14:35 Cairo (5b signing): APK Signature Scheme v2 + v3 signer and verifier that also takes a Zip64 APK.
apksigner / apksig refuse Zip64 ("ZIP64 APK not supported"); our big APK (apk_zip64.py) is Zip64.
Clean implementation from the public spec (source.android.com: APK Signature Scheme v2, v3; PKWARE APPNOTE 4.3.14-4.3.15
for the Zip64 end of central directory record and locator), laid out like apksig's output (Apache-2.0, used as the
reference for the layout only: signing block right before the central directory, v2 then v3 pair, verity padding pair to a
4096 multiple, v2's stripping-protection attribute when v3 is present, v3 signer for SDK 28..2^31-1,
RSA PKCS#1 v1.5 + SHA-256 = 0x0103 / ECDSA + SHA-256 = 0x0201, 1 MiB chunks).
Zip64: the "EOCD section" of the digest is everything after the central directory (Zip64 EOCD record + locator + EOCD), with
the central directory offset (record, and EOCD if it is not 0xFFFFFFFF) and the locator's record offset written as if there
were no signing block - the same rule the spec gives for the plain EOCD. The APK is streamed (5+ GB), never read whole.
  apk_sign64.py sign --ks debug.keystore --ks-pass android --alias androiddebugkey [--key-pass P] --in in.apk --out out.apk
  apk_sign64.py verify out.apk
Test: tools/train/tests/test_apk_sign64.py; CI: stock apksigner verifies our non-Zip64 output and matches it byte for byte."""
import hashlib, io, os, struct, sys

MAGIC = b"APK Sig Block 42"
V2, V3, PAD = 0x7109871A, 0xF05368C0, 0x42726577
STRIP_ATTR = 0xBEEFF00D
RSA_SHA256, EC_SHA256 = 0x0103, 0x0201
CHUNK = 1 << 20
V3_MIN, V3_MAX = 28, 0x7FFFFFFF


class Key:
    def __init__(self, priv, cert):
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric import rsa
        self.priv = priv; self.cert_der = cert.public_bytes(serialization.Encoding.DER)
        self.pub_der = cert.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        self.alg = RSA_SHA256 if isinstance(priv, rsa.RSAPrivateKey) else EC_SHA256
        self.cert_sha256 = hashlib.sha256(self.cert_der).hexdigest()

    def sign(self, data):
        from cryptography.hazmat.primitives import hashes
        from cryptography.hazmat.primitives.asymmetric import padding, ec
        if self.alg == RSA_SHA256: return self.priv.sign(data, padding.PKCS1v15(), hashes.SHA256())
        return self.priv.sign(data, ec.ECDSA(hashes.SHA256()))


def load_key(ks, password, alias=None, key_password=None):
    """The key + certificate of a PKCS#12 keystore (keytool's default; debug.keystore)."""
    from cryptography.hazmat.primitives.serialization import pkcs12
    with open(ks, "rb") as f: data = f.read()  # small
    priv, cert, _ = pkcs12.load_key_and_certificates(data, (key_password or password).encode())
    if priv is None or cert is None: raise ValueError(f"no key/certificate in {ks}")
    return Key(priv, cert)


def lp(b): return struct.pack("<I", len(b)) + b
def seq(items): return lp(b"".join(lp(x) for x in items))


class Sections:
    pass


def _src(x):
    return io.BytesIO(x) if isinstance(x, (bytes, bytearray)) else (open(x, "rb") if isinstance(x, str) else x)


def _at(f, off, n):
    f.seek(off); b = f.read(n)
    if len(b) != n: raise ValueError("truncated APK")
    return b


def zip_sections(x):
    """Where the parts of an APK are: entries end, signing block, central directory, Zip64 record / locator, EOCD."""
    f = _src(x); f.seek(0, 2); size = f.tell(); z = Sections(); z.size = size
    lo = max(0, size - 22 - 0xFFFF); tail = _at(f, lo, size - lo); e = len(tail) - 22
    while e >= 0:
        if tail[e:e + 4] == b"PK\x05\x06" and e + 22 + struct.unpack("<H", tail[e + 20:e + 22])[0] == len(tail): break
        e -= 1
    if e < 0: raise ValueError("no end of central directory")
    z.eocd_off = lo + e; eocd = tail[e:e + 22]
    z.count, z.cd_size, z.cd_off = struct.unpack("<HII", eocd[10:20])
    z.zip64 = z.eocd_off >= 20 and _at(f, z.eocd_off - 20, 4) == b"PK\x06\x07"
    z.z64_rec_off = z.z64_loc_off = z.z64_cd_off = None
    if z.zip64:
        z.z64_loc_off = z.eocd_off - 20
        z.z64_rec_off = struct.unpack("<Q", _at(f, z.z64_loc_off + 8, 8))[0]
        rec = _at(f, z.z64_rec_off, 56)
        if rec[:4] != b"PK\x06\x06": raise ValueError("bad Zip64 end of central directory record")
        rsize = struct.unpack("<Q", rec[4:12])[0]
        if z.z64_rec_off + 12 + rsize != z.z64_loc_off: raise ValueError("Zip64 record does not end at the locator")
        z.count, z.cd_size, z.cd_off = struct.unpack("<QQQ", rec[32:56]); z.z64_cd_off = z.cd_off
        if z.cd_off + z.cd_size != z.z64_rec_off: raise ValueError("Zip64 record does not follow the central directory")
    elif z.cd_off + z.cd_size != z.eocd_off: raise ValueError("EOCD does not follow the central directory")
    z.sb_off = None
    if z.cd_off >= 32 and _at(f, z.cd_off - 16, 16) == MAGIC:
        n = struct.unpack("<Q", _at(f, z.cd_off - 24, 8))[0]; start = z.cd_off - n - 8
        if start < 0 or struct.unpack("<Q", _at(f, start, 8))[0] != n: raise ValueError("bad APK signing block")
        z.sb_off = start
    z.entries_end = z.sb_off if z.sb_off is not None else z.cd_off
    z.f = f
    return z


def tail_bytes(z, cd_start):
    """Everything after the central directory, with its offsets written for a central directory at cd_start."""
    t = bytearray(_at(z.f, z.cd_off + z.cd_size, z.size - z.cd_off - z.cd_size)); base = z.cd_off + z.cd_size
    e = z.eocd_off - base
    if z.zip64:
        r, l = z.z64_rec_off - base, z.z64_loc_off - base
        struct.pack_into("<Q", t, r + 48, cd_start); struct.pack_into("<Q", t, l + 8, cd_start + z.cd_size)
        if struct.unpack_from("<I", t, e + 16)[0] != 0xFFFFFFFF:
            if cd_start >= 0xFFFFFFFF: struct.pack_into("<I", t, e + 16, 0xFFFFFFFF)
            else: struct.pack_into("<I", t, e + 16, cd_start)
    else:
        if cd_start >= 0xFFFFFFFF: raise ValueError("central directory past 4 GiB in a non-Zip64 APK")
        struct.pack_into("<I", t, e + 16, cd_start)
    return bytes(t)


def content_digest(z):
    """v2/v3 content digest (SHA-256 chunked): entries, central directory, tail as if the signing block were absent."""
    chunks = []
    def ranges(off, n):
        z.f.seek(off)
        while n > 0:
            k = min(CHUNK, n); b = z.f.read(k)
            if len(b) != k: raise ValueError("truncated APK")
            chunks.append(hashlib.sha256(b"\xa5" + struct.pack("<I", k) + b).digest()); n -= k
    ranges(0, z.entries_end); ranges(z.cd_off, z.cd_size)
    t = tail_bytes(z, z.entries_end)
    for i in range(0, len(t), CHUNK):
        b = t[i:i + CHUNK]; chunks.append(hashlib.sha256(b"\xa5" + struct.pack("<I", len(b)) + b).digest())
    return hashlib.sha256(b"\x5a" + struct.pack("<I", len(chunks)) + b"".join(chunks)).digest()


def v2_block(key, digest):
    sd = seq([struct.pack("<I", key.alg) + lp(digest)]) + seq([key.cert_der]) + seq([struct.pack("<II", STRIP_ATTR, 3)])
    signer = lp(sd) + seq([struct.pack("<I", key.alg) + lp(key.sign(sd))]) + lp(key.pub_der)
    return seq([signer])


def v3_block(key, digest):
    sd = seq([struct.pack("<I", key.alg) + lp(digest)]) + seq([key.cert_der]) + struct.pack("<II", V3_MIN, V3_MAX) + seq([])
    signer = lp(sd) + struct.pack("<II", V3_MIN, V3_MAX) + seq([struct.pack("<I", key.alg) + lp(key.sign(sd))]) + lp(key.pub_der)
    return seq([signer])


def signing_block(pairs):
    body = b"".join(struct.pack("<QI", len(v) + 4, i) + v for i, v in pairs)
    size = 8 + len(body) + 8 + 16
    if size % 4096:
        pad = 4096 - size % 4096
        if pad < 12: pad += 4096
        body += struct.pack("<QI", pad - 8, PAD) + b"\0" * (pad - 12); size += pad
    return struct.pack("<Q", size - 8) + body + struct.pack("<Q", size - 8) + MAGIC


def sign(src, out, key):
    z = zip_sections(src); d = content_digest(z)
    blk = signing_block([(V2, v2_block(key, d)), (V3, v3_block(key, d))])
    tmp = out + ".part"
    with open(tmp, "wb") as w:
        def copy(off, n):
            z.f.seek(off)
            while n > 0:
                b = z.f.read(min(1 << 22, n)); w.write(b); n -= len(b)
        copy(0, z.entries_end); w.write(blk); copy(z.cd_off, z.cd_size); w.write(tail_bytes(z, z.entries_end + len(blk)))
    z.f.close(); os.replace(tmp, out); return 0


def _items(b):
    """A length-prefixed sequence of length-prefixed items."""
    out, p = [], 0
    while p < len(b):
        n = struct.unpack_from("<I", b, p)[0]; out.append(b[p + 4:p + 4 + n]); p += 4 + n
    if p != len(b): raise ValueError("bad sequence")
    return out


def _lp(b, p):
    n = struct.unpack_from("<I", b, p)[0]; return b[p + 4:p + 4 + n], p + 4 + n


def block_pairs(b_or_path, z=None):
    z = z or zip_sections(b_or_path)
    if z.sb_off is None: return []
    blk = _at(z.f, z.sb_off, z.cd_off - z.sb_off); body = blk[8:-24]; p = 0; out = []
    while p < len(body):
        n, i = struct.unpack_from("<QI", body, p); out.append((i, body[p + 12:p + 8 + n])); p += 8 + n
    return out


def block_ids(b, z=None): return [i for i, _ in block_pairs(b, z)]


def _check_signer(signer, v3, digest, res):
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import padding, ec
    sd, p = _lp(signer, 0)
    if v3: smin, smax = struct.unpack_from("<II", signer, p); p += 8
    sigs, p = _lp(signer, p); pub, p = _lp(signer, p)
    q = 0; digs, q = _lp(sd, q); certs, q = _lp(sd, q)
    if v3: dmin, dmax = struct.unpack_from("<II", sd, q); q += 8
    attrs, q = _lp(sd, q)
    pk = serialization.load_der_public_key(pub); ok = False
    for s in _items(sigs):
        alg = struct.unpack_from("<I", s)[0]; sig, _ = _lp(s, 4)
        try:
            if alg == RSA_SHA256: pk.verify(sig, sd, padding.PKCS1v15(), hashes.SHA256()); ok = True
            elif alg == EC_SHA256: pk.verify(sig, sd, ec.ECDSA(hashes.SHA256())); ok = True
        except Exception: return False
    if not ok: return False
    dd = {struct.unpack_from("<I", x)[0]: _lp(x, 4)[0] for x in _items(digs)}
    if not dd or any(a in dd and dd[a] != digest for a in (RSA_SHA256, EC_SHA256)) or not any(a in dd for a in (RSA_SHA256, EC_SHA256)): return False
    c = _items(certs)
    if not c: return False
    cert = x509.load_der_x509_certificate(c[0])
    if cert.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo) != pub: return False
    res["cert_sha256"] = hashlib.sha256(c[0]).hexdigest()
    if v3:
        if (smin, smax) != (dmin, dmax): return False
        res["v3_sdk"] = (smin, smax)
    else:
        for a in _items(attrs):
            if struct.unpack_from("<I", a)[0] == STRIP_ATTR: res["v2_strip_attr"] = struct.unpack_from("<I", a, 4)[0]
    return True


def verify(path):
    res = {"ok": False, "v2": False, "v3": False, "cert_sha256": None, "v2_strip_attr": None, "v3_sdk": None, "error": None}
    try:
        z = zip_sections(path)
        if z.sb_off is None: res["error"] = "not signed with v2/v3"; return res
        d = content_digest(z); pairs = dict(block_pairs(path, z))
        for bid, name, v3 in ((V2, "v2", False), (V3, "v3", True)):
            if bid in pairs: res[name] = all(_check_signer(s, v3, d, res) for s in _items(_lp(pairs[bid], 0)[0])) and bool(_items(_lp(pairs[bid], 0)[0]))
        if res["v2_strip_attr"] == 3 and not res["v3"]: res["error"] = "v3 stripped"
        res["ok"] = res["v2"] and (res["v3"] or V3 not in pairs) and not res["error"]
        z.f.close()
    except Exception as e:
        res["error"] = f"{type(e).__name__}: {e}"
    return res


def main(argv):
    def opt(name, default=None):
        return argv[argv.index(name) + 1] if name in argv else default
    if argv[:1] == ["sign"]:
        key = load_key(opt("--ks"), opt("--ks-pass"), opt("--alias"), opt("--key-pass"))
        sign(opt("--in"), opt("--out"), key); r = verify(opt("--out"))
        print(f"signed {opt('--out')}: v2 {r['v2']} v3 {r['v3']}"); return 0 if r["ok"] else 1
    if argv[:1] == ["verify"]:
        r = verify(argv[1]); z = zip_sections(argv[1])
        print(f"Verifies: {str(r['ok']).lower()}\nVerified using v2 scheme: {str(r['v2']).lower()}\nVerified using v3 scheme: {str(r['v3']).lower()}\n"
              f"Zip64: {str(z.zip64).lower()}\nSigner #1 certificate SHA-256 digest: {r['cert_sha256']}" + (f"\nERROR: {r['error']}" if r["error"] else ""))
        return 0 if r["ok"] else 1
    print(__doc__); return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""apk_sign64.py (owner 2026-12-06 14:35, 5b signing): APK Signature Scheme v2 + v3 signer and verifier that also takes a
Zip64 APK (apksigner refuses Zip64). Checks: a small APK and a Zip64 APK (apk_zip64.py with a small --limit) are signed
and verify with our verifier; tampering any section fails; the signing block sits right before the central directory, is
4096-aligned like apksigner's (padding pair), carries v2 (with the v3 stripping-protection attribute) and v3 blocks; the
Zip64 EOCD record / locator / EOCD point at the moved central directory and Python's zipfile still reads every entry;
signing again gives the same bytes. Stock apksigner is the CI check (non-Zip64 byte compare). No network.
Run: python3 tools/train/tests/test_apk_sign64.py"""
import io, os, struct, subprocess, sys, tempfile, zipfile
HERE = os.path.dirname(os.path.abspath(__file__)); EX = os.path.join(HERE, "..", "export")
sys.path.insert(0, EX)
import apk_sign64 as s64
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
ks = f"{D}/k.p12"
subprocess.run(["keytool", "-genkeypair", "-keystore", ks, "-storetype", "PKCS12", "-storepass", "android", "-keypass", "android",
                "-alias", "androiddebugkey", "-keyalg", "RSA", "-keysize", "2048", "-validity", "3650", "-dname", "CN=Android Debug,O=Android,C=US"],
               check=True, capture_output=True)
key = s64.load_key(ks, "android", "androiddebugkey")
# a small APK-like zip (stored + deflated entries)
with zipfile.ZipFile(f"{D}/small.apk", "w") as z:
    z.writestr(zipfile.ZipInfo("AndroidManifest.xml"), b"\x03\x00\x08\x00" + b"m" * 300)
    z.writestr("classes.dex", b"dex\n035\0" + os.urandom(5000), compress_type=zipfile.ZIP_DEFLATED)
    z.writestr(zipfile.ZipInfo("assets/a.bin"), os.urandom(3 * 1024 * 1024 + 17))   # > 1 MiB: several chunks
check("signs a small APK", s64.sign(f"{D}/small.apk", f"{D}/small-s.apk", key) == 0)
v = s64.verify(f"{D}/small-s.apk")
check("our verifier: v2 and v3 verified, same certificate", v["ok"] and v["v2"] and v["v3"] and v["cert_sha256"] == key.cert_sha256)
b = open(f"{D}/small-s.apk", "rb").read(); z = s64.zip_sections(b)
check("signing block right before the central directory, 4096-aligned with a padding pair", z.sb_off is not None
      and b[z.cd_off - 16:z.cd_off] == b"APK Sig Block 42" and (z.cd_off - z.sb_off) % 4096 == 0 and 0x42726577 in s64.block_ids(b, z))
check("block ids: v2 0x7109871a then v3 0xf05368c0", [i for i in s64.block_ids(b, z) if i != 0x42726577] == [0x7109871a, 0xf05368c0])
check("v2 signed data has the stripping-protection attribute (v3 present)", v["v2_strip_attr"] == 3)
check("v3 signer sdk range 28..2^31-1", v["v3_sdk"] == (28, 0x7FFFFFFF))
check("zipfile reads the signed APK, every entry intact", zipfile.ZipFile(io.BytesIO(b)).testzip() is None)
s64.sign(f"{D}/small-s.apk", f"{D}/small-s2.apk", key)
check("signing again gives the same bytes (old block dropped)", open(f"{D}/small-s2.apk", "rb").read() == b)
def tampered(off):
    t = bytearray(b); t[off] ^= 1; open(f"{D}/t.apk", "wb").write(t); return not s64.verify(f"{D}/t.apk")["ok"]
check("tampering an entry, the central directory or the EOCD fails", tampered(100) and tampered(z.cd_off + 10) and tampered(len(b) - 5))
# Zip64: apk_zip64.py with a small limit writes the Zip64 records on a small file
big = f"{D}/part.bin"; open(big, "wb").write(os.urandom(2 * 1024 * 1024 + 5))
r = subprocess.run([sys.executable, os.path.join(EX, "apk_zip64.py"), f"{D}/small-s.apk", f"{D}/z64.apk", big, "--limit", "4096"], capture_output=True, text=True)
check("apk_zip64.py makes a Zip64 APK (test input)", r.returncode == 0 and "zip64=yes" in r.stdout)
check("stock-style check: our signer refuses nothing, signs the Zip64 APK", s64.sign(f"{D}/z64.apk", f"{D}/z64-s.apk", key) == 0)
v = s64.verify(f"{D}/z64-s.apk"); b = open(f"{D}/z64-s.apk", "rb").read(); z = s64.zip_sections(b)
check("Zip64: v2 + v3 verify with our verifier", v["ok"] and v["v2"] and v["v3"] and z.zip64)
check("Zip64: record, locator and EOCD point at the moved central directory", z.cd_off == z.z64_cd_off and z.z64_rec_off == z.cd_off + z.cd_size
      and b[z.cd_off - 16:z.cd_off] == b"APK Sig Block 42")
zz = zipfile.ZipFile(io.BytesIO(b))
check("Zip64: zipfile reads every entry, the big part intact", zz.testzip() is None and zz.read("assets/model/part.bin") == open(big, "rb").read())
def tampered64(off):
    t = bytearray(b); t[off] ^= 1; open(f"{D}/t.apk", "wb").write(t); return not s64.verify(f"{D}/t.apk")["ok"]
check("Zip64: tampering the record or the locator fails", tampered64(z.z64_rec_off + 30) and tampered64(z.z64_rec_off + 56 + 9))
# streaming: never loads the APK whole (big files); the CLI
r = subprocess.run([sys.executable, os.path.join(EX, "apk_sign64.py"), "sign", "--ks", ks, "--ks-pass", "android", "--alias", "androiddebugkey",
                    "--in", f"{D}/z64.apk", "--out", f"{D}/cli.apk"], capture_output=True, text=True)
r2 = subprocess.run([sys.executable, os.path.join(EX, "apk_sign64.py"), "verify", f"{D}/cli.apk"], capture_output=True, text=True)
check("CLI sign + verify (prints Verified v2 v3 and the certificate digest)", r.returncode == 0 and r2.returncode == 0 and "Verified using v2 scheme: true" in r2.stdout
      and "Verified using v3 scheme: true" in r2.stdout and open(f"{D}/cli.apk", "rb").read() == b)
check("reads the input in chunks (no whole-file read)", "read()" not in open(os.path.join(EX, "apk_sign64.py")).read().replace(".read()  # small", ""))
print(f"apk sign64: {ok}/{n}"); sys.exit(0 if ok == n else 1)

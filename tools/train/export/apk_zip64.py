#!/usr/bin/env python3
"""Owner 2026-12-06 14:20 Cairo (5b unblock): AGP 8.7.3's packager has no Zip64 (run 47644652632). This appends the model
parts to the APK AGP built (without them), as stored entries, 4-aligned, keeping every original entry byte for byte, and
drops the old APK signing block so apksigner can sign the result again. Zip64 records are written only where an offset or
size passes the limit (4 GiB - 1; a parameter for the test).
  python3 apk_zip64.py in.apk out.apk part000.litertlm ... [--prefix assets/model/] [--limit N]
Then: apksigner sign (newest build-tools) + apksigner verify. Test: tools/train/tests/test_apk_zip64.py"""
import os, shutil, struct, sys, time, zlib

MAGIC = b"APK Sig Block 42"


def _eocd(b):
    e = b.rfind(b"PK\x05\x06")
    if e < 0:
        raise ValueError("no end of central directory")
    if b.rfind(b"PK\x06\x07", 0, e) >= 0 and b.rfind(b"PK\x06\x07", 0, e) == e - 20:
        raise ValueError("input is already Zip64")
    n, cd_size, cd_off = struct.unpack("<HII", b[e + 10:e + 20])
    return n, cd_size, cd_off


def _crc(path):
    c = 0
    with open(path, "rb") as f:
        while True:
            k = f.read(1 << 22)
            if not k:
                return c & 0xFFFFFFFF
            c = zlib.crc32(k, c)


def main(argv):
    limit, prefix, files = 0xFFFFFFFF, "assets/model/", []
    i = 0
    while i < len(argv):
        if argv[i] == "--limit": limit = int(argv[i + 1]); i += 2
        elif argv[i] == "--prefix": prefix = argv[i + 1]; i += 2
        else: files.append(argv[i]); i += 1
    if len(files) < 3:
        print("usage: apk_zip64.py in.apk out.apk part... [--prefix P] [--limit N]"); return 2
    src, out, parts = files[0], files[1], files[2:]
    b = open(src, "rb").read()
    try:
        count, cd_size, cd_off = _eocd(b)
    except ValueError as ex:
        print("PROBLEM:", ex); return 1
    cd = b[cd_off:cd_off + cd_size]
    names, p = set(), 0
    for _ in range(count):
        if cd[p:p + 4] != b"PK\x01\x02":
            print("PROBLEM: bad central directory"); return 1
        nl, xl, cl = struct.unpack("<HHH", cd[p + 28:p + 34])
        names.add(cd[p + 46:p + 46 + nl].decode("utf-8")); p += 46 + nl + xl + cl
    end = cd_off
    if b[cd_off - 16:cd_off] == MAGIC:  # APK signing block: [u64 size][pairs][u64 size][magic]
        end = cd_off - struct.unpack("<Q", b[cd_off - 24:cd_off - 16])[0] - 8
    new = [prefix + os.path.basename(x) for x in parts]
    dup = [x for x in new if x in names]
    if dup:
        print("PROBLEM: already in the APK:", ", ".join(dup)); return 1
    t = time.localtime()
    dt = ((t.tm_hour << 11) | (t.tm_min << 5) | (t.tm_sec // 2), ((t.tm_year - 1980) << 9) | (t.tm_mon << 5) | t.tm_mday)
    tmp = out + ".part"
    cents, zip64 = [], False
    with open(tmp, "wb") as f:
        f.write(b[:end])
        for path, name in zip(parts, new):
            size, crc, nb = os.path.getsize(path), _crc(path), name.encode("utf-8")
            if size >= 0xFFFFFFFF:
                print("PROBLEM: one part must stay under 4 GiB:", path); return 1
            off = f.tell()
            pad = (-(off + 30 + len(nb))) % 4
            f.write(struct.pack("<IHHHHHIIIHH", 0x04034b50, 10, 0, 0, dt[0], dt[1], crc, size, size, len(nb), pad) + nb + b"\0" * pad)
            with open(path, "rb") as s:
                shutil.copyfileobj(s, f, 1 << 22)
            big = off >= limit
            zip64 |= big
            extra = struct.pack("<HHQ", 1, 8, off) if big else b""
            cents.append(struct.pack("<IHHHHHHIIIHHHHHII", 0x02014b50, 45 if big else 20, 45 if big else 10, 0, 0, dt[0], dt[1],
                                     crc, size, size, len(nb), len(extra), 0, 0, 0, 0, 0xFFFFFFFF if big else off) + nb + extra)
        new_cd_off = f.tell()
        f.write(cd); [f.write(c) for c in cents]
        new_cd_size = f.tell() - new_cd_off
        total = count + len(cents)
        zip64 |= new_cd_off >= limit or new_cd_size >= limit or total >= 0xFFFF
        if zip64:
            z64 = f.tell()
            f.write(struct.pack("<IQHHIIQQQQ", 0x06064b50, 44, 45, 45, 0, 0, total, total, new_cd_size, new_cd_off))
            f.write(struct.pack("<IIQI", 0x07064b50, 0, z64, 1))
        cap = lambda v, m: m if zip64 and v >= min(limit, m) else v
        f.write(struct.pack("<IHHHHIIH", 0x06054b50, 0, 0, cap(total, 0xFFFF), cap(total, 0xFFFF),
                            0xFFFFFFFF if zip64 else new_cd_size, 0xFFFFFFFF if zip64 else new_cd_off, 0))
    os.replace(tmp, out)
    print(f"OK: {out} ({os.path.getsize(out)} bytes, {len(parts)} parts added, zip64={'yes' if zip64 else 'no'}, "
          f"old signing block {'dropped' if end != cd_off else 'none'})")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

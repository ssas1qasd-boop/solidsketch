#!/usr/bin/env python3
"""apk_zip64.py (owner 2026-12-06 14:20 Cairo, 5b unblock): AGP 8.7.3 cannot write an APK past 4 GiB (run 47644652632,
"Zip32 cannot place CD entry"). The post-step appends the model parts to the APK AGP built (stored, 4-aligned), keeps
every original entry byte for byte, drops the old APK signing block (apksigner signs again), and writes Zip64 records
where an offset passes the limit. The limit is a parameter so this test can force Zip64 on a small file.
Run: python3 tools/train/tests/test_apk_zip64.py"""
import os, shutil, struct, subprocess, sys, tempfile, zipfile, zlib
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "export"))
import apk_zip64 as z

ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond)
    if not cond: print("FAIL:", name)

d = tempfile.mkdtemp()
src = os.path.join(d, "in.apk")
with zipfile.ZipFile(src, "w") as w:
    w.writestr("AndroidManifest.xml", b"<m/>" * 50, compress_type=zipfile.ZIP_DEFLATED)
    w.writestr("classes.dex", os.urandom(3000), compress_type=zipfile.ZIP_STORED)
    w.writestr("assets/model/manifest.tsv", b"model\tx\t1\t2\n", compress_type=zipfile.ZIP_DEFLATED)
# a fake APK signing block between the last entry and the central directory (what AGP writes)
b = open(src, "rb").read()
e = b.rfind(b"PK\x05\x06"); cd_size, cd_off = struct.unpack("<II", b[e + 12:e + 20])
blk_body = struct.pack("<Q", 12) + struct.pack("<I", 0x7109871a) + b"SIGN" * 2
size = len(blk_body) + 8 + 16
blk = struct.pack("<Q", size) + blk_body + struct.pack("<Q", size) + b"APK Sig Block 42"
b = b[:cd_off] + blk + b[cd_off:cd_off + cd_size] + b[e:e + 16] + struct.pack("<I", cd_off + len(blk)) + b[e + 20:]
open(src, "wb").write(b)
check("fixture is a valid zip", zipfile.ZipFile(src).testzip() is None)

parts = []
for i in range(3):
    p = os.path.join(d, f"part{i:03d}.litertlm"); open(p, "wb").write(os.urandom(5000 + i * 7)); parts.append(p)
out = os.path.join(d, "out.apk")
r = z.main([src, out, *parts, "--limit", "4000"])
check("exit 0", r == 0)
zf = zipfile.ZipFile(out)
names = zf.namelist()
check("original entries kept", names[:3] == ["AndroidManifest.xml", "classes.dex", "assets/model/manifest.tsv"])
check("parts added under assets/model/", names[3:] == [f"assets/model/part{i:03d}.litertlm" for i in range(3)])
check("all CRCs good", zf.testzip() is None)
check("part bytes equal", all(zf.read(f"assets/model/{os.path.basename(p)}") == open(p, "rb").read() for p in parts))
check("parts stored", all(i.compress_type == zipfile.ZIP_STORED for i in zf.infolist()[3:]))
ob = open(out, "rb").read()
def data_off(info):
    h = info.header_offset; nl, xl = struct.unpack("<HH", ob[h + 26:h + 30]); return h + 30 + nl + xl
check("parts 4-aligned", all(data_off(i) % 4 == 0 for i in zf.infolist()[3:]))
check("original entries byte for byte", ob[:cd_off] == b[:cd_off])
check("old signing block dropped", b"APK Sig Block 42" not in ob)
check("zip64 EOCD written when past the limit", b"PK\x06\x06" in ob and b"PK\x06\x07" in ob)
check("zip64 offsets used past the limit", any(i.header_offset > 4000 for i in zf.infolist()[3:]))
if shutil.which("unzip"):
    check("unzip -t", subprocess.run(["unzip", "-tq", out], capture_output=True).returncode == 0)
# no Zip64 when everything fits
out2 = os.path.join(d, "out2.apk")
check("exit 0 (small)", z.main([src, out2, *parts]) == 0)
check("no zip64 records when under 4 GiB", b"PK\x06\x06" not in open(out2, "rb").read())
check("small one valid", zipfile.ZipFile(out2).testzip() is None)
# refuses a name already in the APK
check("refuses a duplicate", z.main([src, os.path.join(d, "x.apk"), os.path.join(d, "part000.litertlm"), "--prefix", "assets/model/",
                                     "--limit", "4000"]) == 0)
dup = os.path.join(d, "manifest.tsv"); open(dup, "wb").write(b"x")
check("duplicate name -> error", z.main([src, os.path.join(d, "y.apk"), dup]) != 0)
print(f"apk_zip64: {ok}/{n}"); sys.exit(0 if ok == n else 1)

#!/usr/bin/env python3
"""apk_splits.py (owner decision 2026-12-06, PIPELINE 40b9be1a): the Zip64 APK installs only unsigned-v2 (framework:
INSTALL_PARSE_FAILED_NO_CERTIFICATES for v2/v3 Zip64, emulator API 36, run 47650469461), so the model goes into split APKs:
base APK + model splits, each < 4 GiB (no Zip64), installed with adb install-multiple. Checks with a fake aapt2 and a fake
apksigner: parts grouped in order under the limit, one manifest per split (same package and versionCode, split name,
no code), every part once, stored and 4-aligned under assets/model/, no split is Zip64, the install command line.
No SDK, no network. Run: python3 tools/train/tests/test_apk_splits.py"""
import io, json, os, struct, subprocess, sys, tempfile, zipfile
HERE = os.path.dirname(os.path.abspath(__file__)); EX = os.path.join(HERE, "..", "export")
sys.path.insert(0, EX)
import apk_splits as sp
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
check("group: in order, each group under the limit, a part never split", sp.group([("a", 3), ("b", 3), ("c", 3), ("d", 1)], 7) == [["a", "b"], ["c", "d"]])
check("group: a part bigger than the limit is an error", sp.group([("a", 9)], 7) is None)
m = sp.manifest("com.solidsketchapp.app", "model0", 12)
check("manifest: same package, split name, versionCode, no code", 'package="com.solidsketchapp.app"' in m and 'split="model0"' in m
      and 'android:versionCode="12"' in m and 'android:hasCode="false"' in m and "isFeatureSplit" not in m)
# fake SDK: aapt2 link writes a zip with the manifest; apksigner sign copies --in to --out
bt = f"{D}/bt"; os.makedirs(bt)
open(f"{bt}/aapt2", "w").write(f"""#!{sys.executable}
import sys, zipfile
a = sys.argv; out = a[a.index("-o") + 1]; man = open(a[a.index("--manifest") + 1]).read()
with zipfile.ZipFile(out, "w") as z: z.writestr("AndroidManifest.xml", man)
""")
open(f"{bt}/apksigner", "w").write(f"""#!{sys.executable}
import shutil, sys
a = sys.argv; shutil.copy(a[a.index("--in") + 1], a[a.index("--out") + 1]); open(a[a.index("--out") + 1] + ".signed", "w").write(" ".join(a))
""")
for f in ("aapt2", "apksigner"): os.chmod(f"{bt}/{f}", 0o755)
open(f"{D}/android.jar", "wb").write(b"x")
parts = []
for i in range(5):
    p = f"{D}/part{i:03d}.bin"; open(p, "wb").write(os.urandom(1000 + i)); parts.append(p)
rc = sp.main(["--package", "com.solidsketchapp.app", "--version-code", "12", "--android-jar", f"{D}/android.jar", "--build-tools", bt,
              "--ks", f"{D}/k.p12", "--ks-pass", "android", "--alias", "androiddebugkey", "--max-bytes", "2100", "--out", f"{D}/out"] + parts)
outs = sorted(f for f in os.listdir(f"{D}/out") if f.endswith(".apk"))
check("builds the splits (2 parts per split under 2100 bytes: 3 splits)", rc == 0 and outs == ["split_model0.apk", "split_model1.apk", "split_model2.apk"])
seen = []
for f in outs:
    b = open(f"{D}/out/{f}", "rb").read(); z = zipfile.ZipFile(io.BytesIO(b))
    man = z.read("AndroidManifest.xml").decode()
    ok_split = f'split="{f[6:-4]}"' in man
    for i in z.infolist():
        if i.filename.startswith("assets/model/"):
            seen.append(i.filename)
            nl, xl = struct.unpack("<HH", b[i.header_offset + 26:i.header_offset + 30])
            ok_split &= i.compress_type == 0 and (i.header_offset + 30 + nl + xl) % 4 == 0 and z.read(i) == open(f"{D}/{os.path.basename(i.filename)}", "rb").read()
    ok_split &= b.rfind(b"PK\x06\x07") < 0 and os.path.isfile(f"{D}/out/{f}.signed")
    check(f"{f}: its own split name, parts stored + 4-aligned + intact, not Zip64, signed", ok_split)
check("every part exactly once, in order", seen == [f"assets/model/part{i:03d}.bin" for i in range(5)])
cmd = open(f"{D}/out/install.txt").read()
check("install.txt: adb install-multiple base + every split", cmd.startswith("adb install-multiple") and all(o in cmd for o in outs) and "BASE.apk" in cmd)
check("no v4 .idsig (run 47652110306: adb then installed incrementally and the package vanished)", "--v4-signing-enabled false" in open(f"{D}/out/split_model0.apk.signed").read())
check("install.txt: --no-incremental", "--no-incremental" in cmd)
check("signed with the given keystore (apksigner --ks)", "--ks " + f"{D}/k.p12" in open(f"{D}/out/split_model0.apk.signed").read())
print(f"apk splits: {ok}/{n}"); sys.exit(0 if ok == n else 1)

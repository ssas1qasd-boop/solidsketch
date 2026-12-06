#!/usr/bin/env python3
"""Owner decision 2026-12-06 (PIPELINE 40b9be1a): model in split APKs instead of one Zip64 APK.
Why: Android's v2/v3 verifier refuses Zip64 APKs (emulator API 36, run 47650469461: INSTALL_PARSE_FAILED_NO_CERTIFICATES:
"Failed to collect certificates ... Attempt to get length of null array"), whoever signs them.
This builds model split APKs for an existing base APK: the parts are grouped in order (a part is never cut) into splits of
at most --max-bytes (default 3.5 GiB, so no split needs Zip64), each split = a manifest (same package and versionCode as the
base, split="model<i>", no code) made by aapt2 + the parts as stored, 4-aligned entries under assets/model/ (apk_zip64.py,
which stays plain zip under 4 GiB), signed with apksigner and the same key as the base. A plain (non-feature) split's
assets join the base's AssetManager, so the app reads assets/model/... as before. Install:
  adb install-multiple --no-incremental BASE.apk split_model0.apk split_model1.apk ...   (written to <out>/install.txt)
Usage: apk_splits.py --package P --version-code N --android-jar android.jar --build-tools DIR --ks KS --ks-pass PW --alias A
       [--key-pass PW] [--max-bytes N] [--prefix assets/model/] --out DIR part...
Test: tools/train/tests/test_apk_splits.py; emulator check: plan=zip64-probe (install-multiple + read the last part)."""
import os, subprocess, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import apk_zip64

LIMIT = 3584 * 1024 * 1024


def group(sized, limit):
    """[(name, size)] -> [[name...]] in order, each group's total <= limit; None if one part alone is too big."""
    out, cur, tot = [], [], 0
    for name, size in sized:
        if size > limit: return None
        if cur and tot + size > limit: out.append(cur); cur, tot = [], 0
        cur.append(name); tot += size
    if cur: out.append(cur)
    return out


def manifest(package, split, version_code):
    return (f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}" split="{split}"'
            f' android:versionCode="{version_code}">\n  <application android:hasCode="false"/>\n</manifest>\n')


def main(argv):
    def opt(name, default=None):
        return argv[argv.index(name) + 1] if name in argv else default
    names = {"--package", "--version-code", "--android-jar", "--build-tools", "--ks", "--ks-pass", "--alias", "--key-pass",
             "--max-bytes", "--prefix", "--out"}
    parts, i = [], 0
    while i < len(argv):
        if argv[i] in names: i += 2
        else: parts.append(argv[i]); i += 1
    out = opt("--out"); bt = opt("--build-tools"); limit = int(opt("--max-bytes", LIMIT)); prefix = opt("--prefix", "assets/model/")
    os.makedirs(out, exist_ok=True)
    groups = group([(p, os.path.getsize(p)) for p in parts], limit)
    if not groups: print("PROBLEM: no parts, or a part is bigger than --max-bytes"); return 1
    kp = opt("--key-pass") or opt("--ks-pass"); made = []
    for k, g in enumerate(groups):
        name = f"model{k}"; tmp = os.path.join(out, f".{name}")
        open(tmp + ".xml", "w").write(manifest(opt("--package"), name, opt("--version-code")))
        subprocess.run([os.path.join(bt, "aapt2"), "link", "-o", tmp + ".base.apk", "-I", opt("--android-jar"), "--manifest", tmp + ".xml"], check=True)
        if apk_zip64.main([tmp + ".base.apk", tmp + ".unsigned.apk"] + g + ["--prefix", prefix]) != 0: print("PROBLEM: adding the parts"); return 1
        with open(tmp + ".unsigned.apk", "rb") as f:
            f.seek(max(0, os.path.getsize(tmp + ".unsigned.apk") - 4096)); tail = f.read(4096)  # small
        if b"PK\x06\x07" in tail: print(f"PROBLEM: split {name} needs Zip64"); return 1
        dst = os.path.join(out, f"split_{name}.apk")
        subprocess.run([os.path.join(bt, "apksigner"), "sign", "--ks", opt("--ks"), "--ks-key-alias", opt("--alias"), "--ks-pass", f"pass:{opt('--ks-pass')}",
                        "--key-pass", f"pass:{kp}", "--v4-signing-enabled", "false", "--in", tmp + ".unsigned.apk", "--out", dst], check=True)
        for x in (".xml", ".base.apk", ".unsigned.apk"): os.remove(tmp + x)
        made.append(dst); print(f"{os.path.basename(dst)}: {len(g)} parts, {os.path.getsize(dst)} bytes")
    open(os.path.join(out, "install.txt"), "w").write("adb install-multiple --no-incremental BASE.apk " + " ".join(os.path.basename(m) for m in made) + "\n")
    return 0


if __name__ == "__main__":
    a = sys.argv[1:]
    if "--out" not in a: print(__doc__); sys.exit(2)
    sys.exit(main(a))

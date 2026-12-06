#!/usr/bin/env python3
"""apk-model.yml (owner 2026-12-06 13:10 Cairo, the big APK): run 47643328387 failed in :app:compressDebugAssets with
"Java heap space" (1 GiB parts, default heap, parallel workers). The workflow must pack parts of at most 256 MiB, give
Gradle a 6 GB+ heap and at most 2 workers, keep apksigner verify, the score asset check and the emulator step.
Run: python3 tools/train/tests/test_apk_model_wf.py"""
import os, re, sys
import yaml
p = os.path.join(os.path.dirname(__file__), "..", "..", "..", ".github", "workflows", "apk-model.yml")
s = open(p).read(); y = yaml.safe_load(s)
steps = y["jobs"]["apk"]["steps"]
run = "\n".join(st.get("run", "") for st in steps)
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond)
    if not cond: print("FAIL:", name)
m = re.search(r"pack_model\.sh --any \"\$M\" (\d+)", run)
check("parts of at most 256 MiB", m and int(m.group(1)) <= 268435456)
m = re.search(r"assembleDebug[^\n]*-Dorg\.gradle\.jvmargs=-Xmx(\d+)g", run)
check("gradle heap >= 6 GB", m and int(m.group(1)) >= 6)
m = re.search(r"assembleDebug[^\n]*--max-workers[= ](\d+)", run)
check("at most 2 workers", m and int(m.group(1)) <= 2)
check("apksigner verify", "apksigner\" verify" in run)
check("score asset checked", "score asset True" in run)
check("writable dirs only (/mnt is root's: try 2 47643902282 'mkdir: Permission denied')",
      not re.search(r"(?<!sudo )mkdir -p /mnt/(?!m\b)", run) and "/mnt/ev" not in run)
check("parts packed outside the assets (AGP 8.7.3 packager has no Zip64: run 47644652632)", "PACK_OUT=/mnt/m/model" in run)
check("model split APKs (Zip64 APK refused by Android: run 47650469461)", "apk_splits.py" in run)
check("re-signed with the newest build-tools apksigner", "apksigner\" sign" in run and "sort -V | tail -1" in run)
check("sign before verify", run.find("apksigner\" sign") < run.find("apksigner\" verify"))
check("debug keystore made with keytool when missing (5b try 1 47648448132: 'no debug keystore')",
      "keytool -genkeypair" in run and run.find("keytool -genkeypair") < run.find("apksigner\" sign") and "androiddebugkey" in run)
for abi in ("arm64-v8a", "x86_64"):
    b = [i for i, st in enumerate(steps) if f"build_occt.sh {abi}" in str(st.get("run", ""))]
    sv = [i for i, st in enumerate(steps) if "cache/save" in str(st.get("uses", "")) and abi in str(st.get("with", {}).get("path", ""))]
    check(f"OpenCASCADE {abi} saved to the cache right after its build", b and sv and sv[0] == b[0] + 1)
check("emulator step", any("android-emulator-runner" in str(st.get("uses", "")) for st in steps))
print(f"apk-model workflow: {ok}/{n}"); sys.exit(0 if ok == n else 1)

#!/usr/bin/env python3
"""Owner 2026-12-06 11:40 Cairo: the phone (NPU) builds must be compiled with QAIRT 2.52, the version the app ships
(libQnnHtp 2.52.0, com.qualcomm.qti:qnn-runtime:2.52.0). Reads the QAIRT version of the installed
ai-edge-litert-sdk-qualcomm (sdk.yaml, else the build id inside libQnnHtp.so) and refuses any other version.
sdk-qualcomm 2.3.0 = QAIRT 2.50.0.260828; 2.4.0 / 2.4.1 = QAIRT 2.52.0.261104 (their setup.py QAIRT_URL).
Usage: python3 tools/train/export/qairt.py [--sdk DIR] [--want 2.52]   (exit 1 + PROBLEM on a mismatch)"""
import os, re, sys

WANT = os.environ.get("SS_QAIRT_WANT", "2.52")
_V = re.compile(rb"v?(2\.\d+\.\d+\.\d{6})")


def sdk_dir():
    try:
        import ai_edge_litert_sdk_qualcomm as q
        p = q.get_sdk_path(); return str(p) if p else None
    except Exception:
        return None


def version(sdk):
    if not sdk or not os.path.isdir(sdk): return None
    y = os.path.join(sdk, "sdk.yaml")
    if os.path.exists(y):
        m = re.search(r"^\s*version:\s*['\"]?([0-9][0-9.]*)", open(y, encoding="utf-8", errors="replace").read(), re.M)
        if m: return m.group(1)
    for lib in ("x86_64-linux-clang", "aarch64-ubuntu-gcc9.4", "aarch64-oe-linux-gcc11.2"):
        f = os.path.join(sdk, "lib", lib, "libQnnHtp.so")
        if os.path.exists(f):
            m = _V.search(open(f, "rb").read())
            if m: return m.group(1).decode()
    return None


def check(sdk=None, want=WANT):
    sdk = sdk or sdk_dir(); v = version(sdk)
    if v is None: return 1, f"PROBLEM: could not read the QAIRT version of the Qualcomm SDK ({sdk}); want {want}"
    if v.split(".")[:2] != want.split(".")[:2]:
        return 1, f"PROBLEM: compile QAIRT {v} != {want} (the app ships QAIRT {want}; pin ai-edge-litert-sdk-qualcomm 2.4.1)"
    return 0, f"QAIRT {v} (want {want}) in {sdk}"


if __name__ == "__main__":
    a = sys.argv[1:]; sdk = a[a.index("--sdk") + 1] if "--sdk" in a else None
    want = a[a.index("--want") + 1] if "--want" in a else WANT
    rc, msg = check(sdk, want); print(msg); sys.exit(rc)

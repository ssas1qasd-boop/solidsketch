#!/usr/bin/env python3
"""qairt.py (owner 2026-12-06 11:40 Cairo): the phone builds must be compiled with QAIRT 2.52, the version the app ships
(libQnnHtp 2.52.0). Fake SDK folders. Run: python3 tools/train/tests/test_qairt.py"""
import os, subprocess, sys, tempfile
TR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
sys.path.insert(0, os.path.join(TR, "export"))
import qairt as Q
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok   " if cond else "FAIL ") + name)
d = tempfile.mkdtemp()
def sdk(name, yaml=None, lib=None):
    p = os.path.join(d, name); os.makedirs(os.path.join(p, "lib", "x86_64-linux-clang"), exist_ok=True)
    if yaml is not None: open(os.path.join(p, "sdk.yaml"), "w").write(yaml)
    if lib is not None: open(os.path.join(p, "lib", "x86_64-linux-clang", "libQnnHtp.so"), "wb").write(lib)
    return p
s252 = sdk("a", "name: qairt\nversion: 2.52.0.261104\n")
s250 = sdk("b", "version: 2.50.0.260828\n")
slib = sdk("c", None, b"\x00\x01QNN v2.52.0.261104 build\x00")
snone = sdk("d")
check("sdk.yaml 2.52.0.261104 -> 2.52.0.261104", Q.version(s252) == "2.52.0.261104")
check("sdk.yaml 2.50 -> 2.50.0.260828", Q.version(s250) == "2.50.0.260828")
check("no sdk.yaml: read from libQnnHtp.so", Q.version(slib) == "2.52.0.261104")
check("nothing to read: None", Q.version(snone) is None)
check("missing folder: None", Q.version(os.path.join(d, "nope")) is None)
check("2.52 passes", Q.check(s252, "2.52")[0] == 0)
r = Q.check(s250, "2.52")
check("2.50 fails with PROBLEM naming both versions", r[0] == 1 and "PROBLEM" in r[1] and "2.50" in r[1] and "2.52" in r[1])
check("unknown version fails", Q.check(snone, "2.52")[0] == 1)
check("2.520 is not 2.52", Q.check(sdk("e", "version: 2.520.0.1\n"), "2.52")[0] == 1)
p = subprocess.run([sys.executable, "-I", os.path.join(TR, "export", "qairt.py"), "--sdk", s250], capture_output=True, text=True)
check("CLI: 2.50 -> exit 1", p.returncode == 1 and "PROBLEM" in p.stdout)
p = subprocess.run([sys.executable, "-I", os.path.join(TR, "export", "qairt.py"), "--sdk", s252], capture_output=True, text=True)
check("CLI: 2.52 -> exit 0, prints the version", p.returncode == 0 and "2.52.0.261104" in p.stdout)
wf = open(os.path.join(TR, "..", "..", ".github", "workflows", "train.yml"), encoding="utf-8").read()
check("train.yml pins sdk-qualcomm 2.4.1 (= QAIRT 2.52.0.261104)", "ai-edge-litert-sdk-qualcomm==2.4.1" in wf)
check("train.yml runs the QAIRT check before the export", "export/qairt.py" in wf and wf.index("export/qairt.py") < wf.index("SS_DROP_BASE=1 bash tools/train/export.sh"))
src = open(os.path.join(TR, "export", "npu.py"), encoding="utf-8").read()
check("npu.py writes qairt into the .npu.json", '"qairt"' in src)
check("npu.py checks the version before calibrating", "qairt.check" in src and src.index("qairt.check") < src.index("calibrate("))
print(f"qairt: {ok}/{n}"); sys.exit(0 if ok == n else 1)

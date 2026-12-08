#!/usr/bin/env python3
"""pull.sh must also pull the stage 3 GRPO kernels (solidsketch-lora-g-smoke, solidsketch-lora-g): status, live log,
train.log, curve.json, progress.json, eval.json. Fake kaggle CLI + stub module, nothing online.
Run: python3 tools/train/tests/test_pull_grpo.py"""
import os, shutil, stat, subprocess, sys, tempfile
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok   " if cond else "FAIL ") + name)
d = tempfile.mkdtemp(); w = os.path.join(d, "repo"); os.makedirs(os.path.join(w, "tools"))
shutil.copytree(os.path.join(ROOT, "tools", "train"), os.path.join(w, "tools", "train"))
b = os.path.join(d, "bin"); os.makedirs(os.path.join(b, "kaggle", "api"))
for p in ("kaggle/__init__.py", "kaggle/api/__init__.py"): open(os.path.join(b, p), "w").close()
open(os.path.join(b, "kaggle", "api", "kaggle_api_extended.py"), "w").write(
    "class KaggleApi:\n    config_values={'username':'u'}\n    def authenticate(self): pass\n")
open(os.path.join(b, "kaggle_cli"), "w").write("""#!/usr/bin/env bash
if [ "$2" = status ]; then k=${3#u/}; case "$k" in solidsketch-lora-g-smoke) s=${SMOKE_ST:-ERROR};; *) s=QUEUED;; esac
  echo "$3 has status \\"KernelWorkerStatus.$s\\""; exit 0; fi
if [ "$2" = output ]; then o=$5; k=${3#u/}; if [ -n "$ONLY_LOG" ]; then echo '{}' > $o/versions.json; echo '[{"data":"SMOKE_DONE_LINE stage3 smoke finished"}]' > $o/$k.log; exit 0; fi; echo step 40/40 > $o/train.log; echo '{"step":40}' > $o/progress.json
  echo '[{"step":20,"reward":0.5}]' > $o/curve.json; echo '{}' > $o/eval.json
  k=${3#u/}; echo '[{"data":"[   0.4 min] device map: SAY_LINE\\nx\\nKeyError: EARLY_CAUSE\\n"},{"data":"'"$(printf 'y%.0s' $(seq 7000))"'"},{"data":"Traceback: ValueError GRPO_BOOM"}]' > $o/$k.log; exit 0; fi
""")
cli = os.path.join(d, "cli"); os.makedirs(cli); shutil.move(os.path.join(b, "kaggle_cli"), os.path.join(cli, "kaggle"))
os.chmod(os.path.join(cli, "kaggle"), 0o755)
env = dict(os.environ, PATH=cli + os.pathsep + os.environ["PATH"], PYTHONPATH=b)
p = subprocess.run(["bash", "tools/train/pull.sh"], cwd=w, env=env, capture_output=True, text=True, timeout=120)
st = open(os.path.join(w, "status.txt")).read() if os.path.exists(os.path.join(w, "status.txt")) else ""
check("status of solidsketch-lora-g-smoke asked", "solidsketch-lora-g-smoke has status" in st)
check("status of solidsketch-lora-g asked", "u/solidsketch-lora-g has status" in st)
check("train log of the smoke copied", os.path.exists(os.path.join(w, "train-log-solidsketch-lora-g-smoke.txt")))
check("curve.json of the smoke copied", os.path.exists(os.path.join(w, "curve-solidsketch-lora-g-smoke.txt")))
check("progress of the smoke copied", os.path.exists(os.path.join(w, "progress-solidsketch-lora-g-smoke.txt")))
check("queued full kernel not pulled", not os.path.exists(os.path.join(w, "kaggle-out", "solidsketch-lora-g")))
check("failed kernel: log tail printed in the run log", "GRPO_BOOM" in p.stdout)
check("failed kernel: early error line printed too", "KeyError: EARLY_CAUSE" in p.stdout)
check("failed kernel: its say() progress lines printed (prompt stats, memory)", "SAY_LINE" in p.stdout)
# a COMPLETE GRPO kernel: the artifact is not always reachable, so its result goes into the run log too
w2 = os.path.join(d, "repo2"); shutil.copytree(w, w2, ignore=shutil.ignore_patterns("kaggle-out", "*.txt"))
p2 = subprocess.run(["bash", "tools/train/pull.sh"], cwd=w2, env=dict(env, SMOKE_ST="COMPLETE"), capture_output=True, text=True, timeout=120)
check("complete GRPO kernel: train.log tail printed in the run log", "step 40/40" in p2.stdout)
w3 = os.path.join(d, "repo3"); shutil.copytree(w, w3, ignore=shutil.ignore_patterns("kaggle-out", "*.txt"))
p3 = subprocess.run(["bash", "tools/train/pull.sh"], cwd=w3, env=dict(env, SMOKE_ST="COMPLETE", ONLY_LOG="1"), capture_output=True, text=True, timeout=120)
check("complete GRPO kernel without train.log: kernel log tail printed", "SMOKE_DONE_LINE" in p3.stdout)
print(f"pull_grpo: {ok}/{n}"); sys.exit(0 if ok == n else 1)

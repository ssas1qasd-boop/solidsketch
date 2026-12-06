#!/usr/bin/env python3
"""Review item #5 (owner-approved 2026-12-06): Zero-to-CAD scored on its own. 100 Zero-to-CAD turns (dev rows 150-249 of
the frozen dev set: never in a training file, reserved samples, never z2c-exam, not the 150 factory held-out) are frozen in
the manifest as z2c_eval (indices, row hashes, sig). tools/train/z2c_eval.py loads them in the kernels (block copied into
kernel/train.py and kernel/grpo.py) and their score is its own column beside the 150 factory turns in eval.json and in
compare.py. No GPU, no network. Run: python3 tools/train/tests/test_z2c_eval.py"""
import json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "evalsets"))
import frozen, z2c_eval
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
# a fake frozen dev set: 150 factory rows, then 150 Zero-to-CAD rows
def row(i, dom):
    s = f"plate/{i:03d}" if dom == "factory" else f"z2c/u{i:04d}"
    return {"messages": [{"role": "system", "content": "SYS"}, {"role": "user", "content": f"q {i}"}, {"role": "assistant", "content": f'{{"a":{i}}}'}],
            "kind": "right", "sample": s, "domain": dom, "set": "dev"}
dev = [row(i, "factory") for i in range(150)] + [row(i, "z2c") for i in range(150, 300)]
os.makedirs(f"{D}/ds/solidsketch-evalsets"); open(f"{D}/ds/solidsketch-evalsets/dev.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in dev))
hashes = [frozen.row_hash(r) for r in dev]
man = {"sets": {"dev": {"n": 300, "row_hashes": hashes, "by_domain": {"factory": 150, "z2c": 150}}}}
json.dump(man, open(f"{D}/man.json", "w"))
# the manifest entry, from the dev row hashes alone (the rows stay on Kaggle)
add = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "z2c_manifest.py"), f"{D}/man.json"], capture_output=True, text=True)
m = json.load(open(f"{D}/man.json")); z = m.get("z2c_eval", {})
check("z2c_manifest.py adds z2c_eval: dev rows 150-249, 100 hashes, sig", add.returncode == 0 and z.get("n") == 100
      and z.get("indices") == list(range(150, 250)) and z.get("row_hashes") == hashes[150:250] and z.get("sig") == z2c_eval.sig(hashes[150:250]))
check("z2c_manifest.py is idempotent", subprocess.run([sys.executable, os.path.join(TR, "evalsets", "z2c_manifest.py"), f"{D}/man.json"]).returncode == 0
      and json.load(open(f"{D}/man.json"))["z2c_eval"] == z)
check("frozen.z2c_eval reads it", frozen.z2c_eval(f"{D}/man.json") == z)
# the kernel side
rows, info = z2c_eval.load(f"{D}/ds", "solidsketch-evalsets", 100)
check("load: the 100 Zero-to-CAD rows in order, sig = the manifest's", len(rows) == 100 and all(r["domain"] == "z2c" for r in rows)
      and rows[0]["sample"] == "z2c/u0150" and info["sig"] == z["sig"] and info["n"] == 100)
rows8, info8 = z2c_eval.load(f"{D}/ds", "solidsketch-evalsets", 8)
check("smoke: the first 8", len(rows8) == 8 and rows8[-1]["sample"] == "z2c/u0157")
r0, i0 = z2c_eval.load(f"{D}/none", "solidsketch-evalsets", 100)
check("no dataset attached: no rows, a reason (the run goes on)", r0 == [] and "not attached" in i0["note"])
check("rows are full turns in the app format", [x["role"] for x in rows[0]["messages"]] == ["system", "user", "assistant"])
# the block is copied byte for byte into both kernels
for k in ("train.py", "grpo.py"):
    check(f"kernel/{k} carries the Z2C_EVAL block unchanged", z2c_eval.block(os.path.join(TR, "kernel", k)) == z2c_eval.block(os.path.join(TR, "z2c_eval.py")))
src_t = open(os.path.join(TR, "kernel", "train.py")).read(); src_g = open(os.path.join(TR, "kernel", "grpo.py")).read()
check("train.py scores base and trained on the Zero-to-CAD 100, own key in eval.json", 'Z2C_DS = "solidsketch-evalsets"' in src_t
      and 'res["z2c"]' in src_t and 'score(ev_z, "base z2c")' in src_t and 'score(ev_z, "trained z2c")' in src_t)
check("grpo.py scores start and after on the Zero-to-CAD 100, own key in eval.json", 'Z2C_DS = "solidsketch-evalsets"' in src_g
      and 'score(ev_z, "start z2c")' in src_g and 'score(ev_z, "after GRPO z2c")' in src_g and '"z2c": z2c' in src_g)
for f in ("push.sh", "stage3.sh"):
    check(f"{f} attaches solidsketch-evalsets", "solidsketch-evalsets" in open(os.path.join(TR, f)).read())
# compare.py: its own column
def ev(ok150, okz):
    rr = lambda k, n: [{"kind": "right", "got": "1", "want": "1" if i < k else "2"} for i in range(n)]
    return {"base": {"exact": 50, "n": 150, "by_kind": {"right": [50, 150]}, "rows": rr(50, 150)},
            "trained": {"exact": ok150, "n": 150, "by_kind": {"right": [ok150, 150]}, "rows": rr(ok150, 150)},
            "z2c": {"n": 100, "sig": z["sig"], "base": {"exact": 10, "n": 100}, "trained": {"exact": okz, "n": 100}}}
json.dump(ev(120, 40), open(f"{D}/e1.json", "w")); json.dump(ev(127, 55), open(f"{D}/e2.json", "w"))
r = subprocess.run([sys.executable, os.path.join(TR, "compare.py"), f"{D}/e1.json", f"{D}/e2.json"], capture_output=True, text=True,
                   env=dict(os.environ, SS_NAMES="stage 1,stage 2", SS_FROZEN_MANIFEST=f"{D}/man.json"))
line = next((l for l in r.stdout.splitlines() if l.startswith("| Zero-to-CAD 100")), "")
check("compare.py: a Zero-to-CAD 100 row (base, stage 1, stage 2)", "10/100" in line and "40/100" in line and "55/100" in line)
check("compare.py: the factory row is named 'factory 150'", any(l.startswith("| factory 150 |") for l in r.stdout.splitlines()))
bad = ev(1, 2); bad["z2c"]["sig"] = "x" * 64; json.dump(bad, open(f"{D}/e3.json", "w"))
r = subprocess.run([sys.executable, os.path.join(TR, "compare.py"), f"{D}/e3.json"], capture_output=True, text=True,
                   env=dict(os.environ, SS_FROZEN_MANIFEST=f"{D}/man.json"))
check("compare.py: other Zero-to-CAD turns than the frozen 100 -> marked, not compared", "other turns" in r.stdout)
old = ev(1, 2); del old["z2c"]; json.dump(old, open(f"{D}/e4.json", "w"))
r = subprocess.run([sys.executable, os.path.join(TR, "compare.py"), f"{D}/e1.json", f"{D}/e4.json"], capture_output=True, text=True)
check("compare.py: an older eval.json without z2c shows '-'", r.returncode == 0 and "| Zero-to-CAD 100" in r.stdout)
print(f"z2c eval: {ok}/{n}"); sys.exit(0 if ok == n else 1)

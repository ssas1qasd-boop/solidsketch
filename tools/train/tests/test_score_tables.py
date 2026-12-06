#!/usr/bin/env python3
"""Review 2026-12-06 eval item f: tables.py (per-kind tables, Wilson intervals, answers of another set refused),
score.py's row sharding (no GPU: helpers taken out with ast) and score_sets.sh (fake Kaggle CLI: a stage only when its
adapter datasets exist, the stage list and SCORE_TEST embedded, waits while a GPU kernel of ours runs).
Run: python3 tools/train/tests/test_score_tables.py"""
import ast, json, os, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, ".."); ROOT = os.path.abspath(os.path.join(TR, "..", ".."))
sys.path.insert(0, os.path.join(TR, "evalsets"))
import tables, frozen
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp(); S = f"{D}/sets"; A = f"{D}/answers"; os.makedirs(S); os.makedirs(A)
def row(i, kind, sample):
    r = {"messages": [{"role": "user", "content": f"q{i}"}, {"role": "assistant", "content": f'{{"a":{i}}}'}], "kind": kind, "sample": sample}
    return dict(r, domain=frozen.domain(r))
dev = [row(i, "right", f"plate/{i:03d}") for i in range(40)] + [row(40 + i, "task", f"z2c/u{i}") for i in range(20)]
test = [row(100 + i, "fix:target world", f"plate/{230 + i}") for i in range(10)]
for name, rs in (("dev", dev), ("test", test)): open(f"{S}/{name}.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in rs))
sha = {k: frozen.file_sha(f"{S}/{k}.jsonl") for k in ("dev", "test")}
def answers(rs, right): return [r["messages"][1]["content"] if i < right else "x" for i, r in enumerate(rs)]
json.dump({"dev": answers(dev, 0), "sha256": sha}, open(f"{A}/base.json", "w"))
json.dump({"dev": answers(dev, 50), "test": answers(test, 7), "sha256": sha}, open(f"{A}/stage1.json", "w"))
out = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "tables.py"), S, A, "base", "stage1", "stage2", "--json", f"{D}/t.json"],
                     capture_output=True, text=True)
t = json.load(open(f"{D}/t.json"))
check("tables run", out.returncode == 0 and "| part | base | stage1 | stage2 |" in out.stdout)
check("dev all: base 0/60, stage1 50/60", t["dev"]["base"]["all"] == [0, 60] and t["dev"]["stage1"]["all"] == [50, 60])
check("dev by domain and kind group", t["dev"]["stage1"]["factory"] == [40, 40] and t["dev"]["stage1"]["z2c"] == [10, 20]
      and t["dev"]["stage1"]["z2c task call"] == [10, 20])
check("each new mistake kind its own row", t["test"]["stage1"]["fix:target world"] == [7, 10])
dev2 = [dict(r, leak=["x:sample"]) if i < 4 else r for i, r in enumerate(dev)]
t2 = {}
for r, a in zip(dev2, answers(dev2, 50)):
    for k in tables.keys(dict(r, set="dev")): t2[k] = t2.get(k, 0) + 1
check("held-out turns found in training get their own row", t2.get("factory, found in training") == 4 and t2.get("factory, never in training") == 36)
check("a stage with no answers = '-'", t["dev"]["stage2"] is None and "| - |" in out.stdout)
check("test table marked final report only", "final report only" in out.stdout)
lo, hi = tables.wilson(50, 60); check("Wilson 95 % for 50/60 about 72-91 %", 0.71 < lo < 0.73 and 0.90 < hi < 0.92)
json.dump({"dev": answers(dev, 5)[:30], "sha256": sha}, open(f"{A}/stage2.json", "w"))
bad = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "tables.py"), S, A, "stage2"], capture_output=True, text=True)
check("answers of another set refused", bad.returncode != 0 and "PROBLEM" in (bad.stdout + bad.stderr))
# score.py helpers
src = open(os.path.join(TR, "kernel", "score.py"), encoding="utf-8").read(); ns = {}
for node in ast.parse(src).body:
    if isinstance(node, ast.FunctionDef) and node.name in ("shards", "unshard"): exec(compile(ast.Module([node], []), "score.py", "exec"), ns)
parts = ns["shards"](list(range(7)), 2)
check("score.py: answers of 2 ranks back in row order", ns["unshard"](parts, [[f"a{i}" for i in parts[0]], [f"a{i}" for i in parts[1]]], 7) == [f"a{i}" for i in range(7)])
check("score.py answers with the eval's 256 tokens", "EVAL_MAX_NEW = 256" in src and "max_new_tokens=EVAL_MAX_NEW" in src)
# score_sets.sh with a fake Kaggle CLI
B = f"{D}/bin"; os.makedirs(B)
open(f"{B}/kaggle", "w").write('''#!/usr/bin/env bash
case "$1 $2" in
  "kernels status") grep -qx "$3" "$FAKE/running" 2>/dev/null && echo 'has status "KernelWorkerStatus.RUNNING"' || echo 'has status "KernelWorkerStatus.COMPLETE"';;
  "datasets status") grep -qx "$3" "$FAKE/have" && echo ready || exit 1;;
  "kernels push") echo pushed > "$FAKE/pushed";;
esac
'''); os.chmod(f"{B}/kaggle", 0o755)
open(f"{D}/have", "w").write("u/solidsketch-evalsets\nu/solidsketch-lora-f-final\nu/solidsketch-lora-z-final\n")
env = dict(os.environ, PATH=f"{B}:" + os.environ["PATH"], FAKE=D, SCORE_TEST="1")
r = subprocess.run(["bash", os.path.join(TR, "score_sets.sh"), "u"], env=env, capture_output=True, text=True, cwd=ROOT)
K = os.path.join(ROOT, "build/kaggle/kernel-solidsketch-score-sets")
k = open(f"{K}/score.py").read() if os.path.isfile(f"{K}/score.py") else ""
meta = json.load(open(f"{K}/kernel-metadata.json")) if os.path.isfile(f"{K}/kernel-metadata.json") else {}
check("stages with datasets only (stage 3 skipped: no lora-g-final)", 'STAGES = {"base": [], "stage1": ["solidsketch-lora-f-final"], "stage2": ["solidsketch-lora-z-final"]}' in k
      and "skip stage3" in r.stdout)
check("SCORE_TEST embedded", "\nSCORE_TEST = True" in k)
check("datasets attached once each", sorted(meta.get("dataset_sources", [])) == ["u/solidsketch-evalsets", "u/solidsketch-lora-f-final", "u/solidsketch-lora-z-final"])
check("pushed", os.path.isfile(f"{D}/pushed"))
os.remove(f"{D}/pushed"); open(f"{D}/running", "w").write("u/solidsketch-lora-z\n")
r = subprocess.run(["bash", os.path.join(TR, "score_sets.sh"), "u"], env=env, capture_output=True, text=True, cwd=ROOT)
check("waits while stage 2 runs (one GPU kernel at a time)", "waits" in r.stdout and not os.path.isfile(f"{D}/pushed"))
subprocess.run(["rm", "-rf", K])
print(f"score tables: {ok}/{n}"); sys.exit(0 if ok == n else 1)

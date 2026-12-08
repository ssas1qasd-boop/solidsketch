#!/usr/bin/env python3
"""Review 2026-12-08 proposal 3: one fixed prompt set (Zero-to-CAD 100 + the clean held-out turns) that the NPU build
(on the phone) and the checkpoint both answer, and the conversion of the phone's answers for npu_vs_cpu.py.
Run: python3 tools/train/tests/test_npu_prompts.py"""
import json, os, sys, tempfile, hashlib
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
sys.path.insert(0, os.path.join(TR, "export")); sys.path.insert(0, TR)
import npu_prompts as m, npu_vs_cpu
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)

d = tempfile.mkdtemp()
SYS = "You are the SolidSketch assistant.\n"
def row(i, dom): return {"kind": "right", "domain": dom, "set": "dev", "sample": f"s{i}",
    "messages": [{"role": "system", "content": SYS}, {"role": "user", "content": f"q{i}"}, {"role": "assistant", "content": f'{{"a":{i}}}'}]}
dev = [row(i, "factory") for i in range(150)] + [row(150 + i, "z2c") for i in range(120)]
dp = os.path.join(d, "dev.jsonl"); open(dp, "w").write("".join(json.dumps(r) + "\n" for r in dev))
leaked = {3, 17}; clean = [i for i in range(150) if i not in leaked]
man = {"held_out_leak": [{"i": i, "kind": "right"} for i in leaked], "held_out_clean": {"indices": clean},
       "z2c_eval": {"n": 100, "indices": list(range(150, 250))}}
mp = os.path.join(d, "manifest.json"); json.dump(man, open(mp, "w"))
out = os.path.join(d, "set")
check("make exits 0", m.main(["make", dp, mp, out]) == 0)
ev = [json.loads(l) for l in open(os.path.join(out, "npu_eval.jsonl"))]
pr = [json.loads(l) for l in open(os.path.join(out, "npu_prompts.jsonl"))]
meta = json.load(open(os.path.join(out, "npu_set.json")))
check("set = clean held-out + Zero-to-CAD 100, leaked turns excluded", len(ev) == 148 + 100 and all(r["sample"] not in ("s3", "s17") for r in ev))
check("prompt file has no answers (the phone never sees them)", all("want" not in p and all(x["role"] != "assistant" for x in p["messages"]) for p in pr))
check("ids are unique and in eval order", [p["id"] for p in pr] == [f"{i:03d}" for i in range(len(ev))])
check("meta has n, sha256 of the prompt file, and the set names", meta["n"] == 248 and meta["sha256"] == hashlib.sha256(open(os.path.join(out, "npu_prompts.jsonl"), "rb").read()).hexdigest() and meta["clean"] == 148 and meta["z2c"] == 100)
check("make is repeatable (same bytes)", (m.main(["make", dp, mp, out + "2"]), json.load(open(out + "2/npu_set.json"))["sha256"])[1] == meta["sha256"])
check("a manifest without clean indices is refused (exit 1)", m.main(["make", dp, os.path.join(d, "none.json"), out + "3"]) == 1)

want = [r["messages"][-1]["content"] for r in ev]
phone = [{"id": p["id"], "got": ("bad" if i < 10 else want[i])} for i, p in enumerate(pr)]
pp = os.path.join(d, "phone.json"); json.dump({"sha256": meta["sha256"], "answers": phone}, open(pp, "w"))
rows_p = os.path.join(d, "npu.json")
check("collect writes rows in eval order", m.main(["collect", out, pp, rows_p]) == 0 and [r["got"] for r in json.load(open(rows_p))["rows"]][:2] == ["bad", "bad"])
cpu = os.path.join(d, "cpu.json"); json.dump({"rows": [{"got": w, "want": w} for w in want]}, open(cpu, "w"))
res = os.path.join(d, "res.json")
rc = npu_vs_cpu.main([os.path.join(out, "npu_eval.jsonl"), cpu, rows_p, res])
check("npu_vs_cpu takes the collected file as it is: 10 lost -> stop (exit 5)", rc == 5 and json.load(open(res))["lost"] == list(range(10)))
json.dump({"sha256": "0" * 64, "answers": phone}, open(pp, "w"))
check("collect refuses answers made for another prompt set", m.main(["collect", out, pp, rows_p]) == 1)
json.dump({"sha256": meta["sha256"], "answers": phone[:-1]}, open(pp, "w"))
check("collect refuses a missing answer", m.main(["collect", out, pp, rows_p]) == 1)
print(f"npu prompts: {ok}/{n}"); sys.exit(0 if ok == n else 1)

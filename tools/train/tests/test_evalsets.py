#!/usr/bin/env python3
"""Review 2026-12-06 eval items a-d: build.py makes dev (150 held-out + Zero-to-CAD never trained) and test (factory
samples from 230, Zero-to-CAD never trained, 10 turns per new mistake kind) disjoint from each other, from training and
from the chat test; refuses a leak; is deterministic; and the frozen manifest makes mix.py, stage2_mix.py, leak_gate.py,
calib.py and spot_pick.py refuse its samples. No GPU, no network. Run: python3 tools/train/tests/test_evalsets.py"""
import json, os, random, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, ".."); ROOT = os.path.join(TR, "..", "..")
sys.path.insert(0, os.path.join(TR, "evalsets"))
import build, frozen
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
NEW = frozen.NEW_KINDS
def turn(sample, kind, i): return {"sample": sample, "split": "train", "kind": kind, "sys": "s1", "prompt": f"{sample} {kind} {i}", "answer": f'{{"a":"{sample}-{i}"}}'}
def write_turns(d, ts):
    os.makedirs(d, exist_ok=True); json.dump({"s1": "SYSTEM"}, open(f"{d}/systems.json", "w"))
    open(f"{d}/turns.jsonl", "w").write("".join(json.dumps(t) + "\n" for t in ts))
def msgs(t): return {"messages": [{"role": "user", "content": "SYSTEM\n\n" + t["prompt"]}, {"role": "assistant", "content": t["answer"]}], "kind": t["kind"], "sample": t["sample"]}
fams = ["plate", "flange"]
fac = []
for f in fams:
    for k in range(260):
        s = f"{f}/{k:03d}"
        fac += [turn(s, "right", i) for i in range(3)] + [turn(s, "task", 0), turn(s, "fix:repeat", 0)]
        if k >= 230: fac += [turn(s, kk, 0) for kk in NEW if "revolve" not in kk]
z2c = []
for k in range(1600):
    s = f"z2c/u{k:04d}"
    z2c += [turn(s, "right", i) for i in range(3)] + [turn(s, "task", 0), turn(s, "fix:repeat", 0)]
    if k % 4 == 0: z2c += [turn(s, kk, 0) for kk in NEW if "revolve" in kk]
write_turns(f"{D}/fac", fac); write_turns(f"{D}/z2c", z2c)
dev_samples = [f"{f}/{k:03d}" for f in fams for k in range(10, 200, 4)]   # round-2-like held-out picks
v1_eval = [msgs(t) for t in fac if t["sample"] in dev_samples]
open(f"{D}/v1_eval.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in v1_eval))
trained = [msgs(t) for t in fac if int(t["sample"][-3:]) < 200 and t["sample"] not in dev_samples] + \
          [msgs(t) for t in z2c if int(t["sample"][-4:]) < 200]
open(f"{D}/train.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in trained))
chat = [f"{f}-{k}" for f in fams for k in range(200, 230)]; open(f"{D}/chat.txt", "w").write("\n".join(chat) + "\n")
args = ["--v1-eval", f"{D}/v1_eval.jsonl", "--turns", f"{D}/fac", f"{D}/z2c", "--trained", f"{D}/train.jsonl", "--chat", f"{D}/chat.txt"]
out = f"{D}/sets"; rc = build.main([out] + args)
m = json.load(open(f"{out}/manifest.json"))
dev = [json.loads(l) for l in open(f"{out}/dev.jsonl")]; test = [json.loads(l) for l in open(f"{out}/test.jsonl")]
sid = frozen.sid
check("builds with no problem", rc == 0 and m["problems"] == [])
check("dev = 150 held-out (train.py's pick) + 150 Zero-to-CAD", len(dev) == 300 and m["sets"]["dev"]["by_domain"] == {"factory": 150, "z2c": 150})
ev = list(v1_eval); random.Random(1).shuffle(ev)
check("dev's first 150 are train.py's 150 in order", [r["messages"][0]["content"] for r in dev[:150]] == [r["messages"][0]["content"] for r in ev[:150]])
check("test = 80 factory + 70 Zero-to-CAD + 10 per new kind", len(test) == 200 and m["sets"]["test"]["by_domain"].get("factory") == 80
      and m["sets"]["test"]["by_domain"].get("z2c") == 70 and all(m["sets"]["test"]["by_domain"].get(k) == 10 for k in NEW))
ds, ts = {sid(r["sample"]) for r in dev}, {sid(r["sample"]) for r in test}
tr = {sid(r["sample"]) for r in trained}
check("dev, test and chat test share no sample", not (ds & ts) and not (ds & set(chat)) and not (ts & set(chat)))
check("test and dev's Zero-to-CAD never trained", not (ts & tr) and not ({s for s in ds if s.startswith("z2c")} & tr))
check("Zero-to-CAD dev/test samples are all reserved ones", all(frozen.reserved(s) for s in (ds | ts) if s.startswith("z2c")))
check("reserved: factory 230+, a quarter of Zero-to-CAD", frozen.reserved("plate/230") and not frozen.reserved("plate/229")
      and 0.2 < sum(frozen.reserved(f"z2c/u{k:04d}") for k in range(1600)) / 1600 < 0.3)
check("test factory samples are from 230 on", all(int(s.rsplit("-", 1)[1]) >= 230 for s in ts if not s.startswith("z2c")))
check("at most 2 turns per sample per part", max(__import__("collections").Counter(sid(r["sample"]) for r in test if r["domain"] in ("factory", "z2c")).values()) <= 2)
check("manifest: ids + hashes, no prompt text", "SYSTEM" not in json.dumps(m) and len(m["sets"]["test"]["row_hashes"]) == 200
      and m["sets"]["test"]["sha256"] == frozen.file_sha(f"{out}/test.jsonl"))
build.main([f"{D}/sets2"] + args)
check("manifest: z2c_eval = dev rows 150-249, all Zero-to-CAD, never trained", m.get("z2c_eval", {}).get("indices") == list(range(150, 250))
      and all(dev[i]["domain"] == "z2c" and sid(dev[i]["sample"]) not in tr for i in range(150, 250))
      and m["z2c_eval"]["row_hashes"] == [frozen.row_hash(dev[i]) for i in range(150, 250)])
check("deterministic: same inputs, same files", frozen.file_sha(f"{D}/sets2/test.jsonl") == m["sets"]["test"]["sha256"]
      and frozen.file_sha(f"{D}/sets2/dev.jsonl") == m["sets"]["dev"]["sha256"])
# a held-out turn in a training file = PROBLEM
leaky = trained + [v1_eval[0]]; open(f"{D}/leak.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in leaky))
a2 = list(args); a2[a2.index(f"{D}/train.jsonl")] = f"{D}/leak.jsonl"
rc3 = build.main([f"{D}/sets3"] + a2); lk = json.load(open(f"{D}/sets3/manifest.json"))["held_out_leak"]
d3 = [json.loads(l) for l in open(f"{D}/sets3/dev.jsonl")]
check("a held-out turn in training: kept, marked, a warning", rc3 == 0 and len(lk) == 1 and lk[0]["found"][0].endswith(":sample")
      and sum(1 for r in d3 if r.get("leak")) == 1 and len(d3) == 300)
m3 = json.load(open(f"{D}/sets3/manifest.json"))
check("manifest: held_out_clean = the 149 never in training", m3.get("held_out_clean", {}).get("n") == 149
      and lk[0]["i"] not in m3["held_out_clean"]["indices"] and len(m3["held_out_clean"]["row_hashes"]) == 149
      and frozen.held_out_clean(f"{D}/sets3/manifest.json") == m3["held_out_clean"]["indices"])
# evalsets.sh scans every training file ever uploaded with the new manifest: the documented held-out leaks must not stop
# it (try 2 would fail there after 2-4 h), but any other frozen row still must
man3 = f"{D}/sets3/manifest.json"
check("held_out_leak rows carry their prompt hash", all(len(x.get("prompt_hash", "")) == 64 for x in lk))
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "leak_gate.py"), f"{D}/leak.jsonl", "--manifest", man3], capture_output=True, text=True)
check("leak_gate.py: a documented held-out leak still stops a NEW training file", r.returncode == 1)
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "leak_gate.py"), f"{D}/leak.jsonl", "--manifest", man3, "--known-leaks"], capture_output=True, text=True)
check("leak_gate.py --known-leaks: the documented held-out leak passes, reported", r.returncode == 0 and "known held-out leak" in r.stdout)
t3 = [json.loads(l) for l in open(f"{D}/sets3/test.jsonl")]
open(f"{D}/leak2.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in leaky + t3[:2]))
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "leak_gate.py"), f"{D}/leak2.jsonl", "--manifest", man3, "--known-leaks"], capture_output=True, text=True)
check("leak_gate.py --known-leaks: a test row still stops it", r.returncode == 1 and "2 frozen" in r.stdout)
check("evalsets.sh runs the gate with --known-leaks", "--known-leaks" in open(os.path.join(TR, "evalsets.sh")).read())
check("evalsets.sh prints the manifest (gzip+base64) in the log, for agents that cannot download artifacts",
      "MANIFEST-B64-BEGIN" in open(os.path.join(TR, "evalsets.sh")).read())
check("--strict-held: PROBLEM, exit 1", build.main([f"{D}/sets3b"] + a2 + ["--strict-held"]) == 1)
# chat test overlapping test: PROBLEM
open(f"{D}/chat2.txt", "w").write("\n".join(chat + ["plate-231", "plate-232", "plate-233", "plate-234"]) + "\n")
a3 = list(args); a3[a3.index(f"{D}/chat.txt")] = f"{D}/chat2.txt"
build.main([f"{D}/sets4"] + a3); m4 = json.load(open(f"{D}/sets4/manifest.json"))
check("chat samples are never put in test", not ({"plate-231", "plate-232", "plate-233", "plate-234"} & set(m4["sets"]["test"]["samples"])))

# the freeze: every gate refuses the frozen samples
man = f"{out}/manifest.json"; fz = frozen.Frozen(man)
check("Frozen refuses a test sample and a dev prompt", fz.why(test[0]) and fz.why({"messages": dev[200]["messages"]}) and not fz.why(trained[0]))
check("Frozen with no manifest refuses nothing", frozen.Frozen(f"{D}/none.json").why(test[0]) is None)
env = dict(os.environ, SS_FROZEN_MANIFEST=man)
open(f"{D}/bad_train.jsonl", "w").write("".join(json.dumps(r) + "\n" for r in trained[:50] + test[:3]))
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "leak_gate.py"), f"{D}/bad_train.jsonl", "--manifest", man], capture_output=True, text=True)
check("leak_gate.py stops a training file with test rows", r.returncode == 1 and "3 frozen" in r.stdout)
r = subprocess.run([sys.executable, os.path.join(TR, "evalsets", "leak_gate.py"), f"{D}/train.jsonl", "--manifest", man], capture_output=True, text=True)
check("leak_gate.py passes a clean training file", r.returncode == 0)
# mix.py: a factory rebuilt with 260 samples gives test samples as "train" turns: they are left out
os.makedirs(f"{D}/mixin", exist_ok=True); write_turns(f"{D}/mixin", fac)
subprocess.run([sys.executable, os.path.join(TR, "mix.py"), f"{D}/mixin", f"{D}/mixout"], env=env, capture_output=True, text=True)
mixed = [json.loads(l) for l in open(f"{D}/mixout/train.jsonl")]
check("mix.py leaves frozen dev/test samples out of training", mixed and not any(fz.why(r) for r in mixed))
# stage2_mix.py
os.makedirs(f"{D}/s2", exist_ok=True)
open(f"{D}/s2/train.jsonl", "w").write(
    "".join(json.dumps(r) + "\n" for r in [msgs(t) for t in z2c] + test[:20]))
r = subprocess.run([sys.executable, os.path.join(TR, "stage2_mix.py"), f"{D}/s2", f"{D}/bad_train.jsonl", f"{D}/s2out", "300", "0.25", "20"], env=env, capture_output=True, text=True)
s2 = [json.loads(l) for l in open(f"{D}/s2out/train.jsonl")] if r.returncode == 0 or os.path.exists(f"{D}/s2out/train.jsonl") else []
check("stage2_mix.py leaves frozen rows out (Zero-to-CAD and replay)", s2 and not any(fz.why(x) for x in s2))
# calib.py: the calibration gate refuses a frozen row
sys.path.insert(0, os.path.join(TR, "npu")); import calib
ctx = calib.Forbidden([f"{D}/v1_eval.jsonl"], os.path.join(ROOT, "tests/ai/spot/chat.txt"), os.path.join(ROOT, "tests/ai/spot/files"),
                      os.path.join(ROOT, "app/src/debug/assets/ai/skills"), man)
check("calib.py refuses a frozen test row", (ctx.why(test[-1]) or "").startswith("frozen test"))
print(f"eval sets: {ok}/{n}"); sys.exit(0 if ok == n else 1)

#!/usr/bin/env python3
"""Review 2026-12-08, proposal 3: one FIXED prompt set the NPU build (on the phone) and the checkpoint both answer, so
npu_vs_cpu.py can say how much a16w8 + the AOT compile cost. No GPU, no phone needed to build it.
The set = the clean held-out turns (never in a training file) + the Zero-to-CAD 100 (frozen manifest), taken from dev.jsonl.
  make <dev.jsonl> <manifest.json> <out_dir>
      writes npu_eval.jsonl (full rows, the eval file for npu_vs_cpu.py), npu_prompts.jsonl (id + the messages before the
      answer, NO answers: this is what goes to the phone) and npu_set.json (n, clean, z2c, sha256 of npu_prompts.jsonl).
  collect <out_dir> <phone_answers.json> <npu.json>
      phone_answers.json = {"sha256": <npu_set.json's>, "answers": [{"id": "000", "got": "..."}, ...]}; refused when the sha
      differs (other prompts) or an id is missing. Writes {"rows": [{"got", "want"}]} in eval order = npu_vs_cpu.py's input.
Then: npu_vs_cpu.py <out_dir>/npu_eval.jsonl <cpu answers|.litertlm> <npu.json> <result.json>   (exit 5 = the NPU loses too much)"""
import hashlib, json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE); sys.path.insert(0, os.path.join(HERE, "..")); sys.path.insert(0, os.path.join(HERE, "..", "evalsets"))
from app_format import to_app, prompt_messages, answer_text


def make(dev_path, man_path, out):
    if not os.path.isfile(man_path): print(f"PROBLEM: no manifest {man_path}"); return 1
    man = json.load(open(man_path, encoding="utf-8"))
    clean = sorted((man.get("held_out_clean") or {}).get("indices") or [])
    z = (man.get("z2c_eval") or {}).get("indices") or []
    if not clean or not z: print("PROBLEM: the manifest has no held_out_clean indices or no z2c_eval indices (plan=train-evalsets)"); return 1
    dev = [to_app(json.loads(l)) for l in open(dev_path, encoding="utf-8") if l.strip()]
    if max(clean + z) >= len(dev): print(f"PROBLEM: dev.jsonl has {len(dev)} rows, the manifest points past it"); return 1
    ev = [dev[i] for i in clean + z]
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "npu_eval.jsonl"), "w", encoding="utf-8") as f: f.writelines(json.dumps(r, ensure_ascii=False) + "\n" for r in ev)
    pr = os.path.join(out, "npu_prompts.jsonl")
    with open(pr, "w", encoding="utf-8") as f:
        f.writelines(json.dumps({"id": f"{i:03d}", "messages": prompt_messages(r)}, ensure_ascii=False) + "\n" for i, r in enumerate(ev))
    meta = {"n": len(ev), "clean": len(clean), "z2c": len(z), "sha256": hashlib.sha256(open(pr, "rb").read()).hexdigest()}
    json.dump(meta, open(os.path.join(out, "npu_set.json"), "w"), indent=1)
    print(f"npu set: {meta['n']} prompts ({meta['clean']} clean held-out + {meta['z2c']} Zero-to-CAD), sha {meta['sha256'][:12]}"); return 0


def collect(out, phone_path, dest):
    meta = json.load(open(os.path.join(out, "npu_set.json"), encoding="utf-8"))
    ph = json.load(open(phone_path, encoding="utf-8"))
    if ph.get("sha256") != meta["sha256"]: print("PROBLEM: the answers were made for another prompt set (sha256 differs)"); return 1
    got = {a["id"]: a["got"] for a in ph.get("answers", [])}
    ev = [json.loads(l) for l in open(os.path.join(out, "npu_eval.jsonl"), encoding="utf-8") if l.strip()]
    miss = [f"{i:03d}" for i in range(len(ev)) if f"{i:03d}" not in got]
    if miss: print(f"PROBLEM: {len(miss)} answers missing (first: {miss[:5]})"); return 1
    json.dump({"rows": [{"got": got[f"{i:03d}"], "want": answer_text(r)} for i, r in enumerate(ev)]}, open(dest, "w", encoding="utf-8"), ensure_ascii=False)
    print(f"collected {len(ev)} answers -> {dest}"); return 0


def main(argv):
    if len(argv) == 4 and argv[0] == "make": return make(*argv[1:])
    if len(argv) == 4 and argv[0] == "collect": return collect(*argv[1:])
    print(__doc__); return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

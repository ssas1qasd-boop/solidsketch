#!/usr/bin/env python3
"""Phase 10: the training mix from AiMistakeFactoryTest's turns (build/ai_train/turns.jsonl + systems.json).
Right-first turns (map lines and task calls) are all kept; mistake -> fix turns (real + synthetic) are about 25 % of the mix (plan item 12: 20-30 %),
balanced across the mistake kinds. Eval = the spot chat samples (split "eval"), never trained on.
Writes <out>/train.jsonl and <out>/eval.jsonl as {"messages":[system, user, assistant]} (owner 2026-12-06 06:21: the
system prompt in its own system turn, as AiService.kt sends systemInstruction; tools/train/app_format.py) and <out>/mix.md.
Usage: python3 tools/train/mix.py build/ai_train [out_dir] [--fix 0.25] [--seed 1]"""
import json, os, random, sys
from collections import Counter, defaultdict
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "evalsets"))
from frozen import Frozen


def main(argv):
    src = argv[0]; out = argv[1] if len(argv) > 1 and not argv[1].startswith("--") else os.path.join(src, "mix")
    share = float(argv[argv.index("--fix") + 1]) if "--fix" in argv else 0.25
    seed = int(argv[argv.index("--seed") + 1]) if "--seed" in argv else 1
    systems = json.load(open(os.path.join(src, "systems.json"), encoding="utf-8"))
    right, fixes, ev = [], defaultdict(list), []
    fz = Frozen(os.environ.get("SS_FROZEN_MANIFEST") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "evalsets", "manifest.json"))
    frozen = 0   # review 2026-12-06: the frozen dev/test samples (evalsets/manifest.json) never become training turns
    for line in open(os.path.join(src, "turns.jsonl"), encoding="utf-8"):
        t = json.loads(line)
        if t["split"] != "eval" and fz.why({"sample": t["sample"], "prompt": systems[t["sys"]] + "\n\n" + t["prompt"]}):
            frozen += 1; continue
        if t["split"] == "eval": ev.append(t)
        elif t["kind"] in ("right", "task", "howto"): right.append(t)
        else: fixes[t["kind"]].append(t)
    rnd = random.Random(seed)
    want = int(len(right) * share / (1 - share))
    kinds = sorted(fixes); per = want // max(1, len(kinds)); picked = []
    # balanced: the same number per kind; a kind with fewer gives its rest to the others
    left = want
    for i, k in enumerate(sorted(kinds, key=lambda k: len(fixes[k]))):
        n = min(len(fixes[k]), left // (len(kinds) - i)); picked += rnd.sample(fixes[k], n); left -= n
    train = right + picked; rnd.shuffle(train)
    os.makedirs(out, exist_ok=True)

    def ex(t):
        return {"messages": [{"role": "system", "content": systems[t["sys"]]}, {"role": "user", "content": t["prompt"]},
                             {"role": "assistant", "content": t["answer"]}], "kind": t["kind"], "sample": t["sample"]}
    for name, rows in (("train", train), ("eval", ev)):
        with open(os.path.join(out, name + ".jsonl"), "w", encoding="utf-8") as w:
            for t in rows: w.write(json.dumps(ex(t), ensure_ascii=False) + "\n")
    c = Counter(t["kind"] for t in picked)
    longest = max(len(systems[t["sys"]]) + len(t["prompt"]) + len(t["answer"]) for t in train + ev)
    with open(os.path.join(out, "mix.md"), "w", encoding="utf-8") as w:
        nk = Counter(t["kind"] for t in right)
        w.write(f"| Part | Examples |\n|---|---|\n| map line right first time | {nk['right']} |\n| task call (its own fresh context) | {nk['task']} |\n"
                f"| user guide question (how do I ...) | {nk['howto']} |\n")
        for k in sorted(c): w.write(f"| {k} | {c[k]} |\n")
        w.write(f"| mistake -> fix total | {len(picked)} ({100 * len(picked) / max(1, len(train)):.1f} %) |\n")
        w.write(f"| train | {len(train)} |\n| eval (spot chat samples, never trained) | {len(ev)} |\n")
        w.write(f"\nLongest example: {longest} characters (about {longest * 2 // 5} tokens).\n")
        w.write(f"\n{fz.note()}; {frozen} turns of them left out of training.\n")
    print(open(os.path.join(out, "mix.md")).read())


if __name__ == "__main__":
    main(sys.argv[1:])

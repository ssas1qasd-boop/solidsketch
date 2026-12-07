#!/usr/bin/env python3
"""Owner 2026-12-07 ~16:30 UTC: the ~300 hard prompts of stage 3 FULL, checked on the CI runner (CPU) before the kernel
is pushed. Same pool as tools/train/kernel/grpo.py (train split of solidsketch-ai-train-z2c + -v2, no howto, parseable
answer, held-out prompts removed), same pick (tools/train/grpo/hard.py) with the real Gemma 4 tokenizer.
Writes <out>/kind_fail.json (stage 2's failure rate per kind, from its eval.json), <out>/hard.jsonl, <out>/hard.md
(composition, answer token lengths of the pool and of the pick vs MAX_NEW). Exit 1 if fewer than n rows.
Usage: stage3_hard.py <datasets dir> <stage 2 eval.json> <tokenizer dir> <out dir> [n]"""
import glob, json, os, sys
T = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [T, os.path.join(T, "grpo")]
from app_format import to_app, full_prompt, answer_text
from rewards import parse
import hard
sys.path.insert(0, os.path.join(T, "evalsets")); from frozen import Frozen
PREFIX_CAP = {"fix": 0.6}   # run 47867585743: without it all 300 were fixes (stage 2's failures are mostly fixes)


def rows(root, slug, name):
    f = sorted(p for p in glob.glob(f"{root}/**/{name}.jsonl", recursive=True) if f"/{slug}/" in p)
    if not f: raise SystemExit(f"PROBLEM: {slug} has no {name}.jsonl under {root}")
    return [to_app(json.loads(l)) for l in open(f[0], encoding="utf-8") if l.strip()]


def main(root, evj, tokdir, out, n=300):
    from transformers import AutoTokenizer
    tok = AutoTokenizer.from_pretrained(tokdir); ntok = lambda t: len(tok(t, add_special_tokens=False).input_ids)
    os.makedirs(out, exist_ok=True)
    e = json.load(open(evj, encoding="utf-8")); ev_rows = (e.get("trained") or e).get("rows") or []
    kf = hard.kind_fail(ev_rows); json.dump(kf, open(f"{out}/kind_fail.json", "w"), indent=1, sort_keys=True)
    held = {full_prompt(r) for r in rows(root, "solidsketch-ai-train", "eval")}   # every eval row (the kernel samples 150)
    pool = [r for slug in ("solidsketch-ai-train-z2c", "solidsketch-ai-train-v2") for r in rows(root, slug, "train")
            if r["kind"] != "howto" and full_prompt(r) not in held and parse(answer_text(r)) is not None]
    fz = Frozen(); nf = len(pool); pool = [r for r in pool if not fz.why(r)]   # run 47867585743: 4 frozen dev rows in the pick
    print(f"frozen rows left out of the pool: {nf - len(pool)}")
    p = hard.pick(pool, n, kf, ntok, prefix_cap=PREFIX_CAP)
    json.dump(sorted(hard.row_id(full_prompt(r), answer_text(r)) for r in p), open(f"{out}/hard_ids.json", "w"), indent=0)
    with open(f"{out}/hard.jsonl", "w", encoding="utf-8") as f:
        for r in p: f.write(json.dumps(r, ensure_ascii=False) + "\n")
    sp, sk = hard.stats(pool, ntok), hard.stats(p, ntok)
    over = lambda m: sum(ntok(answer_text(r)) > m for r in pool)
    md = [f"# Stage 3 hard prompts ({len(p)} of {len(pool)} pool rows)", "",
          f"stage 2 eval rows used for kind_fail: {len(ev_rows)} ({sum(not hard._same(r['got'], r['want']) for r in ev_rows)} wrong)",
          f"pool answers over 120 / 128 / 256 tokens: {over(120)} / {over(128)} / {over(256)} of {len(pool)}", "",
          "| | pool | picked |", "|---|---|---|"]
    for k in ("n", "arabic", "multi_call", "fix", "p50_answer_tokens", "p95_answer_tokens", "max_answer_tokens"): md.append(f"| {k} | {sp[k]} | {sk[k]} |")
    md += ["", "pool by kind (top 25): " + ", ".join(f"{k} {v}" for k, v in list(sp["by_kind"].items())[:25])]
    md += ["", "picked by kind: " + ", ".join(f"{k} {v} (stage 2 fail {hard.fail_of(k, kf):.2f})" for k, v in sk["by_kind"].items())]
    open(f"{out}/hard.md", "w").write("\n".join(md) + "\n"); print("\n".join(md))
    print("kind_fail.json:", json.dumps(kf, sort_keys=True))
    print("hard_ids.json:", json.dumps(sorted(hard.row_id(full_prompt(r), answer_text(r)) for r in p)))
    return 0 if len(p) == n else 1


if __name__ == "__main__":
    a = sys.argv[1:]; sys.exit(main(*a[:4], *([int(a[4])] if len(a) > 4 else [])))

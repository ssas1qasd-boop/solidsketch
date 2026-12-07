#!/usr/bin/env python3
"""Owner no-leak rule (agent 1, 2026-12-07): the frozen rows found in stage 3's training pool (run 47871830064: 8).
For each: sample id, kind, frozen set (dev/test, why), whether the manifest already lists it as a known held-out leak,
which training files hold it (exact: sample id or prompt hash; near-dup: user-text 5-gram Jaccard >= 0.8), and whether
the stage 3 smoke's 24 prompts (grpo.py as of 248b7479, Random(1)) contained it or a near-dup.
Usage: stage3_leak8.py <datasets dir>"""
import glob, json, os, random, re, sys
T = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [T, os.path.join(T, "grpo"), os.path.join(T, "evalsets")]
from app_format import to_app, full_prompt, answer_text
from rewards import parse
from frozen import Frozen, sid


def rows(root, slug, name):
    f = sorted(p for p in glob.glob(f"{root}/**/{name}.jsonl", recursive=True) if f"/{slug}/" in p)
    return [to_app(json.loads(l)) for l in open(f[0], encoding="utf-8") if l.strip()] if f else []


def user(r): return "\n\n".join(m.get("content", "") for m in r["messages"] if m.get("role") == "user")
def sh(t): w = re.findall(r"\w+", t.lower()); return {" ".join(w[i:i + 5]) for i in range(max(1, len(w) - 4))}
def jac(a, b): return len(a & b) / max(1, len(a | b))


def main(root):
    fz = Frozen(); files = {s: rows(root, s, "train") for s in ("solidsketch-ai-train", "solidsketch-ai-train-v2", "solidsketch-ai-train-z2c")}
    ev = rows(root, "solidsketch-ai-train", "eval")
    # the smoke's 24 prompts, exactly as grpo.py 248b7479 picked them
    rnd = random.Random(1); e2 = list(ev); rnd.shuffle(e2); held = {full_prompt(r) for r in e2[:16]}
    pool = [r for s in ("solidsketch-ai-train-z2c", "solidsketch-ai-train-v2") for r in files[s]
            if r["kind"] != "howto" and full_prompt(r) not in held and parse(answer_text(r)) is not None]
    rnd.shuffle(pool)
    fix = [r for r in pool if r["kind"].startswith("fix:")]; other = [r for r in pool if not r["kind"].startswith("fix:")]
    smoke = fix[:9]; smoke += other[:24 - len(smoke)]
    print(f"smoke prompts rebuilt: {len(smoke)} (fixes {sum(r['kind'].startswith('fix:') for r in smoke)})")
    print(f"smoke prompts that are frozen: {sum(bool(fz.why(r)) for r in smoke)}")
    held_all = {full_prompt(r) for r in ev}
    bad = {}
    for s in ("solidsketch-ai-train-z2c", "solidsketch-ai-train-v2"):
        for r in files[s]:
            if r["kind"] != "howto" and full_prompt(r) not in held_all and parse(answer_text(r)) is not None and fz.why(r):
                bad.setdefault(full_prompt(r), r)
    print(f"frozen rows in the stage 3 pool: {len(bad)}")
    sm_sh = [sh(user(r)) for r in smoke]
    fsh = {s: [sh(user(x)) for x in rs] for s, rs in files.items()} if bad else {}
    for r in bad.values():
        u = sh(user(r)); where = []
        for s, rs in files.items():
            ex = sum(1 for x in rs if full_prompt(x) == full_prompt(r) or (sid(x.get("sample")) and sid(x.get("sample")) == sid(r.get("sample"))))
            nd = sum(1 for x in fsh[s] if jac(x, u) >= 0.8)
            where.append(f"{s}: exact {ex}, near-dup {nd}")
        print(json.dumps({"sample": r.get("sample"), "kind": r["kind"], "why": fz.why(r), "known_heldout_leak": fz.known_leak(r),
                          "in_smoke": any(full_prompt(x) == full_prompt(r) for x in smoke),
                          "smoke_neardup": max([jac(u, s) for s in sm_sh] or [0]) >= 0.8, "files": where}, ensure_ascii=False))


if __name__ == "__main__":
    main(sys.argv[1])

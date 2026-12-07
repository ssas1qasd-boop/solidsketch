"""Owner 2026-12-07 ~16:30 UTC: stage 3 FULL trains on ~300 HARD prompts, where stage 2 fails (the smoke 47854609287 had
frac_reward_zero_std 1: all 4 answers of every prompt got the same reward, so GRPO learned nothing). No GPU is spent on
finding them; the cheapest reliable signals:
  1. stage 2's own failure rate per kind on its 150 held-out eval turns (eval.json "trained" rows of kernel lora-z,
     tools/train/grpo/kind_fail.json, made by tools/train/stage3_hard.sh), smoothed (f+1)/(n+2), full kind else prefix;
  2. typed multi-step requests (more than one call in the right answer);
  3. Arabic prompts; 4. mistake -> fix turns.
Rows whose right answer is longer than max_tok tokens are left out (MAX_NEW 128: a cut answer can never match).
A cap per kind keeps variety. Training rows only: the pool is the kernel's (train split, held-out turns removed), and
tools/train/stage3_hard.sh runs the frozen-set leak gate on the picked rows. The kernel gets this file embedded."""
import json, random, re

_AR = re.compile(r"[؀-ۿ]")


def user(r):
    return "\n\n".join(m.get("content", "") for m in r["messages"] if m.get("role") == "user")


def answer(r):
    return next((m.get("content", "") for m in r["messages"] if m.get("role") == "assistant"), "")


def arabic(t): return bool(_AR.search(t or ""))


def n_calls(a):
    try: o = json.loads(a)
    except Exception: return 1
    if isinstance(o, list): return max(1, len(o))
    if isinstance(o, dict):
        for k in ("steps", "calls", "tasks"):
            if isinstance(o.get(k), list): return max(1, len(o[k]))
    return 1


def _same(g, w):
    try: return json.loads(g) == json.loads(w)
    except Exception: return (g or "").strip() == (w or "").strip()


def kind_fail(rows):
    """{kind or prefix: smoothed failure rate} from eval rows {kind, got, want}."""
    c = {}
    for r in rows:
        bad = not _same(r.get("got", ""), r.get("want", ""))
        for k in {r["kind"], r["kind"].split(":")[0]}:
            f, t = c.get(k, (0, 0)); c[k] = (f + bad, t + 1)
    return {k: (f + 1) / (t + 2) for k, (f, t) in c.items()}


def fail_of(kind, kf, prior=0.5):
    return kf.get(kind, kf.get(kind.split(":")[0], prior))


def score(r, kf):
    a = answer(r)
    # a long right answer has many leaves: partial-match rewards then differ between the 4 samples (std > 0)
    return (fail_of(r["kind"], kf) + 0.3 * arabic(user(r)) + 0.3 * (n_calls(a) > 1) + 0.2 * r["kind"].startswith("fix:")
            + 0.3 * min(1.0, len(a) / 330))


def pick(pool, n, kf, ntok, max_tok=120, cap=0.15, seed=3, prefix_cap=None, cap_broad=0.25):
    """The n hardest rows (score, ties broken by a fixed shuffle), answers <= max_tok tokens, at most cap * n per kind
    and prefix_cap[prefix] * n per kind prefix (run 47867585743: stage 2 fails mostly fixes; without it all 300 were
    fixes), one row per prompt text. A broad kind without a sub-kind ("task", "right": thousands of rows each) may take
    cap_broad * n (run 47869860087: with 0.15 for every kind only 270 of 300 fitted)."""
    rows = list(pool); random.Random(seed).shuffle(rows)
    rows.sort(key=lambda r: -score(r, kf))
    out, per, seen, lim, pc = [], {}, set(), max(1, int(cap * n)), prefix_cap or {}
    for r in rows:
        u = user(r); px = r["kind"].split(":")[0]
        klim = lim if ":" in r["kind"] else max(lim, int(cap_broad * n))
        if u in seen or per.get(r["kind"], 0) >= klim or ntok(answer(r)) > max_tok: continue
        if px in pc and per.get(px + ":*", 0) >= int(pc[px] * n): continue
        out.append(r); seen.add(u); per[r["kind"]] = per.get(r["kind"], 0) + 1; per[px + ":*"] = per.get(px + ":*", 0) + 1
        if len(out) == n: break
    return out


def stats(rows, ntok):
    ts = sorted(ntok(answer(r)) for r in rows) or [0]
    q = lambda p: ts[min(len(ts) - 1, int(p * len(ts)))]
    by = {}
    for r in rows: by[r["kind"]] = by.get(r["kind"], 0) + 1
    return {"n": len(rows), "arabic": sum(arabic(user(r)) for r in rows), "multi_call": sum(n_calls(answer(r)) > 1 for r in rows),
            "fix": sum(r["kind"].startswith("fix:") for r in rows), "p50_answer_tokens": q(0.5), "p95_answer_tokens": q(0.95),
            "max_answer_tokens": ts[-1], "by_kind": dict(sorted(by.items(), key=lambda x: -x[1]))}


def row_id(full_prompt_text, answer_text):
    """The id the kernel matches the picked rows by (tools/train/grpo/hard_ids.json)."""
    import hashlib
    return hashlib.sha256((full_prompt_text + "\x00" + answer_text).encode("utf-8")).hexdigest()

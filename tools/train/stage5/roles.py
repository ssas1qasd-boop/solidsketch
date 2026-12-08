#!/usr/bin/env python3
"""Stage 5, LoRA per role (owner decision 2026-12-07, two tracks): Gemma 3 1B + one adapter per role, and Gemma 4 E2B (the
coordinator's own base) + one adapter per role. The stage 5 mix rows (already through the leak gate) are split by role:
  worker = team_worker + team_skill + the earlier stages' one-tool "task" rows
  retry  = team_retry + team_nudge (a reviewer's reason or "nothing is built yet" -> the corrected calls)
  judge  = team_judge ({"ok":...} with numbers)
  plan   = team_plan (the step plan JSON)
Each role gets <role>_train.jsonl and <role>_eval.jsonl (5 % of its samples, at least 1), in the base's chat format:
Gemma 3 (system folded into the first user turn, gemma3_format.py) or Gemma 4 (the app's own system turn).
Usage: roles.py <clean_team.jsonl>,<mix train.jsonl>[,<stage 4 train.jsonl>:skill] <out dir> gemma3-1b|gemma4-e2b (owner/agent 1 2026-12-07: full clean pools)"""
import json, os, random, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gemma3_format import to_gemma3
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from app_format import to_app

ROLES = ("worker", "retry", "judge", "plan")
BASES = {"gemma3-1b": "/kaggle/input/gemma-3/transformers/gemma-3-1b-it/1",
         "gemma4-e2b": "/kaggle/input/gemma-4/transformers/gemma-4-e2b-it/1"}


def with_weights(r):
    """Owner 2026-12-09: skill_calls rows (stage 4 mix, skill_rows.py) carry no weights: a call / no-call row learns its answer,
    a continue row learns the load_skill call AND the answer after the skill text."""
    if r.get("src") != "skill_calls" or "weights" in r: return r
    return dict(r, weights=[0, 0, 1, 0, 1] if r.get("kind") == "skill:continue" else [0, 0, 1])


def role_of(r):
    if r.get("src") == "skill_calls" and str(r.get("kind", "")).startswith("skill:"): return "worker"   # call / continue / nocall; judge and plan never call a skill
    s = r.get("source", "")
    if s in ("team_worker", "team_skill"): return "worker"
    if s in ("team_retry", "team_nudge"): return "retry"
    if s == "team_judge": return "judge"
    if s == "team_plan": return "plan"
    a = next((m["content"] for m in r.get("messages", []) if m["role"] == "assistant"), "")
    if r.get("kind") == "task" and a.startswith('{"tool"'): return "worker"
    return None


def fmt(r, base):
    return to_gemma3(r) if base == "gemma3-1b" else (to_app(r) if "messages" in r else r)


ONE_STEP_PLANS = 200   # spot check 2026-12-07: 624 of 884 plans only repeat the request as one step; keep a share


def is_one_step_plan(r):
    a = next((m["content"] for m in r.get("messages", []) if m["role"] == "assistant"), "")
    try: return len(json.loads(a).get("steps", [])) == 1
    except Exception: return False


def split(rows, out, base, seed=5):
    os.makedirs(out, exist_ok=True); rnd = random.Random(seed); rep = {}
    by = {k: [] for k in ROLES}; seen = set()
    for r in rows:
        r = with_weights(r); k = role_of(r)
        key = json.dumps(r.get("messages"), ensure_ascii=False, sort_keys=True)
        if not k or key in seen: continue   # exact duplicates once (the full pools and the mix overlap)
        seen.add(key); by[k].append(r)
    one = [r for r in by["plan"] if is_one_step_plan(r)]
    if len(one) > ONE_STEP_PLANS:
        drop = {id(r) for r in rnd.sample(one, len(one) - ONE_STEP_PLANS)}
        by["plan"] = [r for r in by["plan"] if id(r) not in drop]
    for k, rs in by.items():
        samples = sorted({str(r.get("sample")) for r in rs})
        ev = set(rnd.sample(samples, max(1, len(samples) // 20))) if samples else set()
        tr = [r for r in rs if str(r.get("sample")) not in ev]; es = [r for r in rs if str(r.get("sample")) in ev]
        for name, part in (("train", tr), ("eval", es)):
            with open(os.path.join(out, f"{k}_{name}.jsonl"), "w", encoding="utf-8") as w:
                for r in part: w.write(json.dumps(fmt(r, base), ensure_ascii=False) + "\n")
        rep[k] = {"train": len(tr), "eval": len(es)}
    return rep


def kernel_env(base, role):
    """The worker kernel's settings for one adapter (kernel_worker.py reads them)."""
    return {"S5_BASE": BASES[base], "S5_ROLE": role, "S5_RANK": "16", "S5_EPOCHS": "2", "S5_LR": "1e-4",
            "S5_SPLIT_GPUS": "1" if base == "gemma4-e2b" else "0"}   # E2B: split over the 2 T4s as stage 3 option (a)


def main(argv):
    """roles.py <rows.jsonl>[,<more.jsonl>...] <out dir> <base>: the full clean team pools + the mix (for its task rows)."""
    rows = []
    for p in argv[0].split(","):   # "file:skill" = only the skill_calls rows of that file (the stage 4 mix: its other rows are not role rows)
        only = p.endswith(":skill"); p = p[:-6] if only else p
        rows += [r for r in (json.loads(l) for l in open(p, encoding="utf-8") if l.strip()) if not only or r.get("src") == "skill_calls"]
    rep = split(rows, argv[1], argv[2])
    print(json.dumps(rep)); return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

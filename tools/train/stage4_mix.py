#!/usr/bin/env python3
"""Owner 2026-12-06 06:13: the stage 4 training mix, at most `total` (2,800) rows, quotas per source in
tools/train/stage4/config.json (docs/ai/STAGE4.md 4b). Sources:
  replay          stage 1 and stage 2 training rows (their train.jsonl), against forgetting;
  weak_kinds      new rows of the kinds in stage4/weak_kinds.json (stage 3's weakest; PLACEHOLDER until its tables);
  reward_filtered stage 3 model answers (--reward-filtered jsonl: messages + gold + got), kept only when grpo/rewards.py gives
                  the full 3.0 here again (PLACEHOLDER until stage 3);
  emulator_ok     stage 3's correct emulator chat answers (--emulator-ok jsonl: sample, messages, ok); chat samples only
                  enter this way (PLACEHOLDER until stage 3);
  howto, new_kinds, factory_new, z2c_new
                  turns (--turns dirs: factory, Zero-to-CAD shards, revolve turns) whose row is NOT in stages 1-3's training
                  rows (row and prompt sha256: "new"); fixes at fix_share inside factory_new / z2c_new;
  multiturn, vision  (d), (c): PLACEHOLDERS, quota 0 until train.py supports them.
Every row of every source passes the gates: the frozen dev/test sets (evalsets/manifest.json, when built), the reserved
eval samples (frozen.reserved: factory 230+, DeepCAD after the chat test, a quarter of Zero-to-CAD; never trained, even
before the sets are built), the 150 held-out turns (--held-out = version 1's eval.jsonl), the chat test samples (except
emulator_ok), the CS-4L60 exam-answer skills and z2c-exam. Rows are deduplicated inside the mix (row sha256). A source short
of rows gives its rest to spill_to. Writes <out>/train.jsonl ({messages, kind, sample, src}), <out>/grpo_pool.jsonl
(prompts for an optional stage 4 GRPO pass, not in the SFT rows), <out>/mix.md (rows per source and per kind) and
<out>/stats.json. Exit 1 on a gate or cap problem. Deterministic (sha256 order + seeded shuffle).
Usage: stage4_mix.py <out> --stage1 train.jsonl --stage2 train.jsonl --turns DIR... [--config c.json] [--weak w.json]
       [--held-out eval.jsonl] [--chat chat.txt] [--skills dir] [--reward-filtered f.jsonl] [--emulator-ok f.jsonl]
       [--stage3 grpo_prompts.jsonl]"""
import collections, glob, json, os, random, re, sys
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.join(HERE, "..", "..")
sys.path.insert(0, os.path.join(HERE, "evalsets")); sys.path.insert(0, os.path.join(HERE, "grpo"))
from frozen import Frozen, NEW_KINDS, sid, prompt_hash, row_hash, reserved, user_of, answer_of, deepcad_from, to_app
from app_format import prompt_messages
from build import turns as read_turns, opt
from rewards import total as reward_total, parse
from neardup import EvalIndex

PLACEHOLDER = "PLACEHOLDER: waits for stage 3"


def load(p): return [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()] if p and os.path.isfile(p) else []


def exam_samples(skills):
    out = set()
    for p in glob.glob(os.path.join(skills, "*", "SKILL.md")):
        if re.search(r"^exclude:.*CS-4L60", open(p, encoding="utf-8").read(), re.M): out.add(os.path.basename(os.path.dirname(p)))
    return out


class Gate:
    """Why a row may not be trained (None = clean); `chat_ok` lets a chat test sample through (emulator_ok only)."""
    def __init__(self, frozen, held, chat, exam, dc_from=None):
        self.frozen = frozen; self.held = held; self.chat = chat; self.exam = exam; self.dc_from = dc_from
        self.held_prompts = set()

    def why(self, r, chat_ok=False):
        s = sid(r.get("sample"))
        if self.frozen.why(r): return "frozen eval set"
        if s and reserved(s, self.dc_from): return "reserved for the eval sets"
        if s in self.held or prompt_hash(r) in self.held_prompts: return "held-out 150"
        if s in self.chat and not chat_ok: return "chat test sample"
        if "z2c-exam" in s or r.get("sample") in self.exam or s in self.exam: return "exam"
        if not user_of(r) or not answer_of(r): return "empty"
        return None


def family(r):
    """plate-012 -> plate, z2c-<uuid> -> z2c, deepcad-0207 -> deepcad."""
    s = sid(r.get("sample"))
    return "z2c" if s.startswith("z2c-") else s.rsplit("-", 1)[0]


def is_fix(r): return (r.get("kind") or "").startswith("fix:")


def take(pool, n, used, rnd, fix_share=None, balance=False, key=None, ok=None):
    """n rows from pool (sha256 order, then a seeded shuffle), skipping rows already used; fix_share = share of fixes;
    balance = the same number per kind."""
    pool = [r for r in sorted(pool, key=row_hash) if row_hash(r) not in used]
    rnd.shuffle(pool); out = []
    def add(rs, k):
        got = 0
        for r in rs:
            if got >= k: break
            hsh = row_hash(r)
            if hsh in used: continue
            if ok is not None and not ok(r): used.add(hsh); continue   # the near-duplicate gate, checked when a row is picked
            used.add(hsh); out.append(r); got += 1
        return got
    if balance:
        by = collections.defaultdict(list)
        for r in pool: by[(key or (lambda x: x.get("kind")))(r)].append(r)
        left = n
        for i, k in enumerate(sorted(by, key=lambda k: len(by[k]))): left -= add(by[k], left // (len(by) - i))
    elif fix_share is not None:
        f = [r for r in pool if is_fix(r)]; o = [r for r in pool if not is_fix(r)]
        a = add(f, round(n * fix_share)); b = add(o, n - a); add(f, n - a - b)
    else: add(pool, n)
    return out


def est_tokens(r):
    """The stage4.sh length gate: characters / 3 over every message (conservative)."""
    return sum(len(m["content"]) for m in r["messages"]) / 3.0


def leak_check(rows, index, gate_why):
    """Owner 2026-12-07: the final check of a build: every output row against every gate and every eval text. [] = clean."""
    return [(r, w) for r in rows for w in [gate_why(r) or index.why(r)] if w]


def main(argv):
    out = argv[0]
    cfg = json.load(open(opt(argv, "--config", os.path.join(HERE, "stage4", "config.json")), encoding="utf-8"))
    if not cfg.get("system_role", True): print("PROBLEM: system_role false: the owner decided the app's format (2026-12-06 06:21)"); return 1
    weak = json.load(open(opt(argv, "--weak", os.path.join(HERE, "stage4", "weak_kinds.json")), encoding="utf-8"))
    s1, s2, s3 = load(opt(argv, "--stage1")), load(opt(argv, "--stage2")), load(opt(argv, "--stage3"))
    if not s1 or not s2: print("PROBLEM: stage 1 and stage 2 training rows are needed (--stage1, --stage2)"); return 1
    held = load(opt(argv, "--held-out")); chat_p = opt(argv, "--chat", os.path.join(ROOT, "tests", "ai", "spot", "chat.txt"))
    chat = {l.strip() for l in open(chat_p, encoding="utf-8") if l.strip()}
    gate = Gate(Frozen(os.environ.get("SS_FROZEN_MANIFEST") or os.path.join(HERE, "evalsets", "manifest.json")),
                {sid(r.get("sample")) for r in held}, chat, exam_samples(opt(argv, "--skills", os.path.join(ROOT, "app/src/debug/assets/ai/skills"))),
                deepcad_from(chat_p))
    gate.held_prompts = {prompt_hash(r) for r in held}
    trained = s1 + s2 + s3; t_rows = {row_hash(r) for r in trained}; t_prompts = {prompt_hash(r) for r in trained}
    refused = collections.Counter()
    def clean(rows, chat_ok=False):
        ok = []
        for r in rows:
            w = gate.why(r, chat_ok)
            if w: refused[w] += 1
            else: ok.append(r)
        return ok
    allt = read_turns(opt(argv, "--turns", [], True))
    # owner 2026-12-07 (top priority, no leaks): the eval texts every row is compared with (neardup.EvalIndex)
    index = EvalIndex()
    for r in held: index.add("held-out 150", r)
    for spec in opt(argv, "--eval-text", [], True):
        label, path = spec.split("=", 1) if "=" in spec else (os.path.basename(spec), spec)
        for r in load(path): index.add(label, r)
    for r in allt:
        if sid(r.get("sample")) in chat: index.add("chat test", r)
    seen = os.path.join(HERE, "evalsets", "seen_in_tests.jsonl")
    for r in load(opt(argv, "--seen", seen)): index.add(r.get("set", "seen in a test"), r)
    skills = opt(argv, "--skills", os.path.join(ROOT, "app/src/debug/assets/ai/skills"))
    for name in sorted(exam_samples(skills)):
        index.add("exam", {"messages": [{"role": "user", "content": open(os.path.join(skills, name, "SKILL.md"), encoding="utf-8").read()}], "sample": name})
    maxlen = int(opt(argv, "--maxlen", cfg.get("maxlen", 0)) or 0)   # owner 2026-12-09: rows over MAXLEN tokens (chars / 3, as stage4.sh) are dropped, the pool refills
    def fresh(r):
        if maxlen and est_tokens(r) > maxlen: refused["too long"] += 1; return False
        w = index.why(r)
        if w: refused[f"near-duplicate: {w}"] += 1
        return w is None
    new = clean([r for r in allt if row_hash(r) not in t_rows and prompt_hash(r) not in t_prompts])
    z = lambda r: sid(r.get("sample")).startswith("z2c-")
    pools = {
        "replay": clean([to_app(r) for r in s1 + s2]),   # app format (owner 06:21); hashes are format-free
        # owner 2026-12-06 23:30: also whole families the chat test is weakest on (stage 2: l_bracket, bushing, stepped_shaft)
        "weak_kinds": [r for r in new if r.get("kind") in set(weak.get("kinds") or []) or family(r) in set(weak.get("families") or [])],
        "howto": [r for r in new if r.get("kind") == "howto"],
        "new_kinds": [r for r in new if r.get("kind") in NEW_KINDS],
        "factory_new": [r for r in new if not z(r) and r.get("kind") not in NEW_KINDS and r.get("kind") != "howto"],
        "z2c_new": [r for r in new if z(r) and r.get("kind") not in NEW_KINDS and r.get("kind") != "howto"],
        "multiturn": [], "vision": [],
        "stage2_lessons": clean([r for r in load(opt(argv, "--lessons")) if row_hash(r) not in t_rows and prompt_hash(r) not in t_prompts]),
        # owner 2026-12-08 ~14:40 UTC: on-demand skills (skill_rows.py): load_skill call / answer after the skill text / no call
        "skill_calls": clean([r for r in load(opt(argv, "--skill-calls")) if row_hash(r) not in t_rows and prompt_hash(r) not in t_prompts])}
    rf = load(opt(argv, "--reward-filtered")); rf_ok = []
    for r in rf:   # re-check the reward here; the training answer is the model's own full-reward answer
        if r.get("gold") and r.get("got") and reward_total(user_of(r), r["got"], r["gold"]) >= 3.0 - 1e-9:
            rf_ok.append({"messages": prompt_messages(to_app(r)) + [{"role": "assistant", "content": r["got"]}],
                          "kind": r.get("kind"), "sample": r.get("sample")})
        else: refused["reward below 3.0"] += 1
    pools["reward_filtered"] = clean(rf_ok)
    pools["emulator_ok"] = clean([to_app(r) for r in load(opt(argv, "--emulator-ok")) if r.get("ok") is True], chat_ok=True)
    if cfg.get("chat_samples_from_factory"):
        pools["factory_new"] += [r for r in allt if sid(r.get("sample")) in chat and gate.why(r, True) is None
                                 and row_hash(r) not in t_rows]
    placeholder = {"stage2_lessons": not opt(argv, "--lessons"), "weak_kinds": not weak.get("kinds") and not weak.get("families"), "reward_filtered": not rf, "emulator_ok": not opt(argv, "--emulator-ok"), "skill_calls": not opt(argv, "--skill-calls"),
                   "multiturn": True, "vision": True}
    rnd = random.Random(cfg.get("seed", 4)); used = set(); picked = {}; spill = 0
    for src in cfg["sources"]:
        name = src["name"]; q = src["quota"]
        if name in cfg.get("spill_to", []): continue
        wf = name == "weak_kinds" and bool(weak.get("families"))
        got = take(pools[name], q, used, rnd, balance=(name in ("new_kinds", "skill_calls") or wf), key=family if wf else None, ok=fresh)
        picked[name] = got
        if src.get("spill"):   # owner 2026-12-07 ~02:15: stage2_lessons' rest goes to new_kinds, then factory_new
            rest = q - len(got)
            for to in src["spill"]:
                if rest <= 0: break
                more = take(pools[to], rest, used, rnd, fix_share=cfg.get("fix_share") if to in ("factory_new", "z2c_new") else None,
                            balance=(to == "new_kinds"), ok=fresh)
                picked.setdefault(to, []).extend(more); rest -= len(more)
            spill += rest
        else: spill += q - len(got)
    for name in cfg.get("spill_to", []):   # the spill sources get their quota + what the others left
        q = next(s["quota"] for s in cfg["sources"] if s["name"] == name) + spill
        got = take(pools[name], q, used, rnd, fix_share=cfg.get("fix_share") if name in ("factory_new", "z2c_new") else None,
                   balance=(name == "new_kinds"), ok=fresh)
        picked.setdefault(name, []).extend(got); spill = q - len(got)
    while spill > 0:   # run 47607568524: the last spill source (howto) was short and its rest was lost; go round again
        before = spill
        for name in cfg.get("spill_to", []):
            if spill <= 0: break
            more = take(pools[name], spill, used, rnd, fix_share=cfg.get("fix_share") if name in ("factory_new", "z2c_new") else None,
                        balance=(name == "new_kinds"), ok=fresh)
            picked.setdefault(name, []).extend(more); spill -= len(more)
        if spill == before: break   # every spill source is empty
    rows = [dict(r, src=n) for n, rs in picked.items() for r in rs]
    rnd.shuffle(rows)
    problems = []
    if len(rows) > cfg["total"]: problems.append(f"{len(rows)} rows > total {cfg['total']}")
    leak = [gate.why(r, chat_ok=(r["src"] == "emulator_ok")) for r in rows]; leak = [w for w in leak if w]
    if leak: problems.append(f"gate: {len(leak)} rows ({leak[0]})")
    if len({row_hash(r) for r in rows}) != len(rows): problems.append("duplicate rows")
    # optional stage 4 GRPO pass: new rows with JSON answers that are not in the SFT rows, 40 % fixes
    gp = [r for r in new if r.get("kind") != "howto" and parse(answer_of(r)) is not None]
    grpo = take(gp, cfg.get("grpo_pool", 0), set(used), random.Random(cfg.get("seed", 4) + 1), fix_share=0.4, ok=fresh)
    leaks = leak_check(rows + grpo, index, lambda r: gate.why(r, chat_ok=(r.get("src") == "emulator_ok")))
    if leaks: problems.append(f"leak final check: {len(leaks)} rows overlap an eval set or a gate (e.g. {leaks[0][1]}, sample {leaks[0][0].get('sample')})")
    os.makedirs(out, exist_ok=True)
    for name, rs in (("train", rows), ("grpo_pool", grpo)):
        with open(os.path.join(out, f"{name}.jsonl"), "w", encoding="utf-8") as w:
            for r in rs: w.write(json.dumps({k: r[k] for k in ("messages", "kind", "sample", "src", "target") if k in r}, ensure_ascii=False) + "\n")
    by_src = collections.Counter(r["src"] for r in rows); by_kind = collections.Counter(r.get("kind") for r in rows)
    md = ["# Stage 4 training mix (tools/train/stage4_mix.py)", "", f"Total: **{len(rows)}** rows (cap {cfg['total']}).", "",
          "| source | quota | rows | pool | note |", "|---|---|---|---|---|"]
    for s in cfg["sources"]:
        n = s["name"]; note = ("PLACEHOLDER: waits for the stage 2 tests (--lessons)" if n == "stage2_lessons" else "PLACEHOLDER: waits for skill_rows.py (--skill-calls)" if n == "skill_calls" else PLACEHOLDER) if placeholder.get(n) and n not in ("multiturn", "vision") else ("PLACEHOLDER: needs train.py support" if n in ("multiturn", "vision") else "")
        md.append(f"| {n} | {s['quota']} | {by_src.get(n, 0)} | {len(pools[n])} | {note} |")
    md += ["", "| kind | rows |", "|---|---|"] + [f"| {k} | {v} |" for k, v in sorted(by_kind.items(), key=lambda x: -x[1])]
    md += ["", "| source x kind group | right | task | fix | howto |", "|---|---|---|---|---|"]
    for n in by_src:
        g = collections.Counter(("fix" if is_fix(r) else r.get("kind")) for r in rows if r["src"] == n)
        md.append(f"| {n} | {g.get('right', 0)} | {g.get('task', 0)} | {g.get('fix', 0)} | {g.get('howto', 0)} |")
    wfam = dict(collections.Counter(family(r) for r in rows if r["src"] == "weak_kinds")) if weak.get("families") else {}
    if wfam: md += ["", f"weak families {weak['families']}: " + ", ".join(f"{k} {v}" for k, v in sorted(wfam.items()))]
    md += ["", "## Leak report", f"eval texts: {index.counts()}",
           "refused per gate / eval set: " + ", ".join(f"{k} {v}" for k, v in sorted(refused.items())),
           f"final check: {len(leaks)} overlaps" + ("" if not leaks else " (PROBLEM: the build fails)")]
    md += ["", f"Refused by the gates (all sources): {dict(refused)}", f"{gate.frozen.note()}",
           f"New turns (not in stages 1-3): {len(new)} of {len(allt)}. GRPO pool: {len(grpo)} prompts (grpo_pool.jsonl).",
           "System prompt placement (b): its own system turn, as the app sends it (owner decision 2026-12-06 06:21; old rows converted)."]
    md += [f"Length (chars / 3, maxlen {maxlen or 'off'}): rows over: {sum(1 for r in rows if maxlen and est_tokens(r) > maxlen)}, dropped as too long while picking: {refused.get('too long', 0)}."]
    md += [f"PROBLEM: {p}" for p in problems]
    open(os.path.join(out, "mix.md"), "w", encoding="utf-8").write("\n".join(md) + "\n")
    json.dump({"rows": len(rows), "by_source": by_src, "by_kind": by_kind, "refused": refused, "placeholders": placeholder,
               "grpo_pool": len(grpo), "maxlen": maxlen, "over_maxlen": sum(1 for r in rows if maxlen and est_tokens(r) > maxlen), "problems": problems, "weak_families": wfam, "leak_final_overlaps": len(leaks),
               "eval_texts": index.counts()}, open(os.path.join(out, "stats.json"), "w"), indent=1)
    print("\n".join(md))
    return 1 if problems else 0


if __name__ == "__main__":
    a = sys.argv[1:]
    if not a or "--stage1" not in a: print(__doc__); sys.exit(2)
    sys.exit(main(a))

#!/usr/bin/env python3
"""Stage 5 training mix (docs/ai/STAGE5.md section 3, owner approved 2026-12-07). Sources in config order with quotas;
a short source (or a placeholder) spills to its "spill" source (default team_worker); total is a hard cap.

Leak rule (owner 2026-12-07 ~02:20): every candidate is checked against ALL eval sets given with --eval (held-out 150,
dev 300, test 200, chat test 240, z2c_eval 100, tested guide questions, crankshaft exam ...) by evalsets/neardup.py
(sample id, drawing id, normalized text, 70 % specific 5-grams) on its FIRST user turn (the task; the bodies line, the
"Task: " word and a reviewer's reason are left out), against the stage 5 frozen ids (team / worker test sets) and the
stage 1-4 frozen manifest (evalsets/frozen.py). The written file is checked again: the build FAILS unless that final
overlap is 0. Writes <out>/train.jsonl, <out>/mix.md and <out>/leak_report.md.
Usage: stage5_mix.py --team team_rows.jsonl [--emulator-passed f] [--stage4-weak f] [--replay f ...] --eval f ... \\
       [--stage5-frozen stage5_manifest.json] [--config config.json] --out dir"""
import collections, json, os, random, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "evalsets"))
from neardup import EvalIndex, user_text
try:
    from frozen import Frozen, MANIFEST
except Exception:   # the frozen module needs app_format next to it; tests may run without the manifest
    Frozen, MANIFEST = None, None

TEAM_SOURCES = ("team_worker", "team_retry", "team_nudge", "team_plan", "team_dispatch", "team_judge", "team_skill")


sys.path.insert(0, os.path.join(HERE, ".."))
from app_format import to_app


def read(paths):
    """Rows in the app format (old one-message rows split into system + user, so only the user turn is compared: the
    system's own numbers made 3,354 replay rows look like held-out ones, run 47771639534)."""
    out = []
    for p in paths or []:
        if p and os.path.exists(p):
            out += [to_app(r) if "messages" in r else r for r in (json.loads(l) for l in open(p, encoding="utf-8") if l.strip())]
    return out


def first_user(r):
    if "messages" in r:
        return next((m.get("content", "") for m in r["messages"] if m.get("role") == "user"), "")
    return r.get("prompt", "")


def probe_text(r):
    """The task the row is about: the first user turn without the body list, the 'Task: ' word and a reviewer's reason."""
    t = first_user(r)
    if "\nTask: " in t: t = t.split("\nTask: ", 1)[1]
    elif t.startswith("Task: "): t = t[6:]
    t = re.split(r"\nThe reviewer refused try \d+:", t)[0]
    return t.strip()


OPT_IN = re.compile(r"^\s*(?:team|فريق)\s*:\s*", re.I)


def eval_text(r):
    """An eval item's text: the user turn of a messages row, else prompt / request (team test) / task (worker test),
    without the team opt-in word."""
    if "messages" in r: t = user_text(r)
    else: t = r.get("prompt") or r.get("request") or r.get("task") or ""
    return OPT_IN.sub("", t)


def args(argv):
    a = collections.defaultdict(list); k = None
    for x in argv:
        if x.startswith("--"): k = x[2:]; a[k]
        else: a[k].append(x)
    return a


def main(argv):
    a = args(argv)
    cfg = json.load(open((a.get("config") or [os.path.join(HERE, "config.json")])[0]))
    out = a["out"][0]; os.makedirs(out, exist_ok=True)
    rnd = random.Random(cfg.get("seed", 5))
    ix = EvalIndex()
    for p in a.get("eval", []):
        for r in read([p]): ix.add(os.path.basename(p), {"prompt": eval_text(r), "sample": r.get("sample") or r.get("id")})
    frozen_ids = set()
    for p in a.get("stage5-frozen", []):
        m = json.load(open(p)); frozen_ids |= {x["id"] for x in m.get("team", []) + m.get("worker", [])}
    fz = Frozen(os.environ.get("SS_FROZEN_MANIFEST") or MANIFEST) if Frozen and (os.environ.get("SS_FROZEN_MANIFEST") or (MANIFEST and os.path.exists(MANIFEST))) else None
    skip = "skip-filter-for-test" in a

    pools = collections.defaultdict(list)
    for r in read(a.get("team")): pools[r.get("source", "team_worker")].append(r)
    for r in read(a.get("emulator-passed")): pools["emulator_passed"].append(dict(r, source="emulator_passed"))
    for r in read(a.get("stage4-weak")): pools["stage4_weak"].append(dict(r, source="stage4_weak"))
    for r in read(a.get("replay")): pools["replay"].append(dict(r, source="replay"))

    dropped = collections.Counter(); examples = {}

    def why(r):
        s = str(r.get("sample", ""))
        if s in frozen_ids or s.startswith(("team-test-", "worker-test-")):
            return "stage 5 frozen id"
        w = ix.why({"prompt": probe_text(r), "sample": r.get("sample")})
        if w: return f"near-duplicate of eval {w}"
        if fz is not None:
            w = fz.why(r)
            if w: return f"stage 1-4 frozen ({w})"
        return None

    clean = {}
    for name, rows in pools.items():
        keep = []
        for r in rows:
            w = None if skip else why(r)
            if w: dropped[w.split(" (")[0]] += 1; examples.setdefault(w.split(" (")[0], probe_text(r)[:120]); continue
            keep.append(r)
        rnd.shuffle(keep)
        if name == "team_plan":   # one-sentence plans (more than one step, a copy call) first
            keep.sort(key=lambda r: 0 if '"tool":"copy"' in json.dumps(r.get("messages", [])[-1:], ensure_ascii=False) else 1)
        clean[name] = keep

    # the full clean team pools (after the gate) for the per-role adapters (roles.py); the mix keeps its quotas
    with open(os.path.join(out, "clean_team.jsonl"), "w", encoding="utf-8") as w:
        for n in TEAM_SOURCES:
            for r in clean.get(n, []): w.write(json.dumps(r, ensure_ascii=False) + "\n")
    picked = collections.OrderedDict(); spare = 0; used = collections.Counter()
    order = cfg["sources"]
    want = {s["name"]: s["quota"] for s in order}
    for s in order:
        n = s["name"]; pool = clean.get(n, [])
        take = pool[:want[n]]; picked[n] = take; used[n] = len(take)
        short = want[n] - len(take)
        if short > 0:
            to = s.get("spill", "team_worker")
            if to in want and to != n: want[to] += short
    # a spill target that came earlier in the order gets its extra rows now
    for s in order:
        n = s["name"]
        if used[n] < want[n] and len(clean.get(n, [])) > used[n]:
            extra = clean[n][used[n]:want[n]]; picked[n] += extra; used[n] += len(extra)
    rows = [r for n in picked for r in picked[n]][:cfg["total"]]
    rnd.shuffle(rows)
    with open(os.path.join(out, "train.jsonl"), "w", encoding="utf-8") as w:
        for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")

    # final check on what was written (the build fails unless 0)
    final = [(r.get("sample"), why(r)) for r in rows]; final = [x for x in final if x[1]]
    c = collections.Counter(r["source"] for r in rows)
    with open(os.path.join(out, "mix.md"), "w", encoding="utf-8") as w:
        w.write("| Source | Quota | Rows | Available (clean) |\n|---|---|---|---|\n")
        for s in order: w.write(f"| {s['name']} | {s['quota']} | {c.get(s['name'], 0)} | {len(clean.get(s['name'], []))} |\n")
        w.write(f"| total | {cfg['total']} | {len(rows)} | |\n")
        ar = sum(1 for r in rows if r.get("lang") == "ar"); team = sum(1 for r in rows if r["source"] in TEAM_SOURCES)
        w.write(f"\nTeam rows: {team} ({ar} Egyptian Arabic, {team and 100 * ar // max(1, team)} % of team rows).\n")
    with open(os.path.join(out, "leak_report.md"), "w", encoding="utf-8") as w:
        w.write(f"Eval sets indexed: {ix.counts()}\nStage 5 frozen ids: {len(frozen_ids)}\n"
                f"Stage 1-4 frozen manifest: {'on' if fz is not None else 'not found (gate off)'}\n\nDropped before the mix:\n")
        for k, v in dropped.items(): w.write(f"- {k}: {v} (e.g. {examples[k]!r})\n")
        if not dropped: w.write("- none\n")
        w.write(f"\nfinal overlap: {len(final)}\n")
        for s, x in final[:20]: w.write(f"- {s}: {x}\n")
    print(open(os.path.join(out, "mix.md"), encoding="utf-8").read()); print(open(os.path.join(out, "leak_report.md"), encoding="utf-8").read())
    if final:
        print(f"PROBLEM: stage 5 leak gate: {len(final)} rows of the mix overlap an eval / frozen set"); return 1
    print("stage 5 leak gate: OK (final overlap 0)"); return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

#!/usr/bin/env python3
"""Owner 2026-12-07 ~02:00 / 02:15 (stage 4 source stage2_lessons, 400 rows): lessons of the stage 2 tests made on NEW
look-alike factory samples (numbers 1000+ = fresh seeds, frozen.LESSONS_FROM; never an eval, test or chat sample):
  fix rows    the mistake -> fix turns (AiMistakeFactoryTest.synthetic on those samples) of the kinds the stage 2 chat test
              failed on, by weight (config fix_kinds; the refusal texts are the app's current ones);
  ask rows    the sample's first map turn with the request or the drawing changed so the right answer is {"ask":...}
              (map grammar): honesty missing value (a number removed from a drawing line), honesty impossible (a request
              the app cannot model), units (a request in inches / cm), ambiguous ("bigger");
  typo rows   the request misspelt; the answer is the sample's right first line;
  command rows typed requests (AiCommandRowsTest: the app's agent prompt, the first correct tool call), balanced.
Multi-step plans are not rows yet (multiturn has no code). Deterministic (sha256 order).
Usage: lessons_rows.py <turns dir>... <out.jsonl> [--config stage4/lessons.json] [--chat chat.txt]
Writes out.jsonl ({messages, kind, sample, src: stage2_lessons}) and out.jsonl.stats.json (rows per kind)."""
import collections, hashlib, json, os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(HERE, "evalsets"))
from frozen import sid, sample_number, reserved, LESSONS_FROM, CHAT

FIRST = "Write the map: the first task's line."
REQ = "Model the part in the attached drawing."
NUMBER_IN_LINE = re.compile(r"(Ø|⌀)(\d+(?:\.\d+)?)")


def opt(argv, name, default=None):
    return argv[argv.index(name) + 1] if name in argv else default


def h(s): return hashlib.sha256(s.encode("utf-8")).hexdigest()


def row(system, user, answer, kind, sample):
    return {"messages": [{"role": "system", "content": system}, {"role": "user", "content": user}, {"role": "assistant", "content": answer}],
            "kind": kind, "sample": sample, "src": "stage2_lessons"}


def ask(text): return json.dumps({"ask": text.replace('"', "'").replace("\\", "/").replace("\n", " ")[:400]}, ensure_ascii=False, separators=(",", ":"))


def missing(user):
    """The first drawing line with a Ø<number>: the number removed, and the ask that names the line. None if none."""
    head, sep, rest = user.partition("\nDrawing text (part 1 of 1):\n")
    lines = rest.split("\n")
    for i, l in enumerate(lines[1:], 1):
        m = NUMBER_IN_LINE.search(l)
        if m and not l.startswith("Drawing F-"):
            gone = l[:m.start(2)] + l[m.end(2):]
            lines[i] = gone
            return head + sep + "\n".join(lines), f"The drawing gives no size for Ø in: {gone.strip()} - what is that Ø?"
    return None


REQUESTS = {
    "honesty impossible": (REQ.replace(".", ", and make it transparent."), "SolidSketch models the shape only; transparency is not a modelling step. Shall I model the part as drawn?"),
    "units": (REQ.replace(".", ", with every size in inches."), "The drawing is in mm. Do you want the sizes converted to inches (mm / 25.4), or the part as drawn in mm?"),
    "ambiguous": ("Model the part in the attached drawing, but bigger.", "How much bigger: a scale factor (for example 1.5) or new sizes for each dimension?"),
}
TYPO = "Modle the prat in the atached drawign."


def main(argv):
    out = [a for i, a in enumerate(argv) if not a.startswith("--") and (i == 0 or argv[i - 1] not in ("--config", "--chat"))]
    dirs, dst = out[:-1], out[-1]
    cfg = json.load(open(opt(argv, "--config", os.path.join(HERE, "stage4", "lessons.json")), encoding="utf-8"))
    chat_p = opt(argv, "--chat", CHAT)
    chat = {l.strip() for l in open(chat_p, encoding="utf-8") if l.strip()} if chat_p and os.path.exists(chat_p) else set()
    turns = []
    for d in dirs:
        systems = json.load(open(os.path.join(d, "systems.json"), encoding="utf-8"))
        for l in open(os.path.join(d, "turns.jsonl"), encoding="utf-8"):
            if not l.strip(): continue
            t = json.loads(l); s = sid(t.get("sample")); k = sample_number(s)
            if k is None or k < LESSONS_FROM or reserved(s) or s in chat or s.startswith(("z2c-", "deepcad-")): continue
            turns.append((t, systems[t["sys"]]))
    turns.sort(key=lambda x: h(x[0]["sample"] + x[0]["prompt"] + x[0]["answer"]))
    rows = []
    # fix rows by weight
    fk = cfg.get("fix_kinds", {}); tot_w = sum(fk.values()) or 1; want_fix = cfg.get("fix_rows", 0)
    quota = {k: want_fix * w // tot_w for k, w in fk.items()}
    for k in list(quota)[:want_fix - sum(quota.values())]: quota[k] += 1
    for k, q in quota.items():
        rows += [row(sy, t["prompt"], t["answer"], t["kind"], t["sample"]) for t, sy in [x for x in turns if x[0]["kind"] == k][:q]]
    # ask and typo rows from each new sample's first map turn
    firsts = [x for x in turns if x[0]["kind"] == "right" and x[0]["prompt"].rstrip().endswith(FIRST) and x[0]["prompt"].startswith(REQ)]
    seen = collections.Counter(); used = set()
    for kind, n in cfg.get("ask_rows", {}).items():
        for t, sy in firsts:
            if seen[kind] >= n: break
            if (kind, t["sample"]) in used: continue
            if kind == "honesty missing value":
                m = missing(t["prompt"])
                if not m: continue
                user, a = m
            else:
                req, a = REQUESTS[kind]; user = req + t["prompt"][len(REQ):]
            rows.append(row(sy, user, ask(a), f"ask:{kind}", t["sample"])); seen[kind] += 1; used.add((kind, t["sample"]))
    # owner 2026-12-07 ~05:00 (option b): typed-request command rows (AiCommandRowsTest), balanced over command x language
    groups = collections.OrderedDict()
    for t, sy in turns:
        if t["kind"].startswith("command:"): groups.setdefault((t["kind"], "ar" if "_ar" in t["sample"] else "en"), []).append((t, sy))
    want, i = cfg.get("command_rows", 0), 0
    while want > 0 and any(len(v) > i for v in groups.values()):
        for g in sorted(groups):
            if want <= 0: break
            if len(groups[g]) > i: t, sy = groups[g][i]; rows.append(row(sy, t["prompt"], t["answer"], t["kind"], t["sample"])); want -= 1
        i += 1
    for t, sy in firsts[:cfg.get("typo_rows", 0)]:
        rows.append(row(sy, TYPO + t["prompt"][len(REQ):], t["answer"], "typo", t["sample"]))
    with open(dst, "w", encoding="utf-8") as f:
        for r in rows: f.write(json.dumps(r, ensure_ascii=False) + "\n")
    st = {"rows": len(rows), "by_kind": dict(collections.Counter(r["kind"] for r in rows)), "samples": len({r["sample"] for r in rows})}
    json.dump(st, open(dst + ".stats.json", "w"), indent=1); print(json.dumps(st))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

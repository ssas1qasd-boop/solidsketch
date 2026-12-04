#!/usr/bin/env python3
"""Plan item 12 (owner 2026-12-04): log every refusal rule of the task map with how often it fires, and turn each firing
into a "mistake -> fix" training example (the refused answer, the check message, the next answer that was accepted).

Usage: python3 scripts/map_rules.py logs/ai_loop_turns.jsonl [more.jsonl ...] [--since EPOCH] [--out DIR]
Writes DIR/map-rules.md (counts per rule) and DIR/mistake_fix.jsonl (default DIR: build/map-rules)."""
import json, os, re, sys
from collections import Counter, OrderedDict

# rule id -> pattern of the map's reply (AiMap.kt); first match wins
RULES = OrderedDict([
    ("no-json", r"^Map error: write one line of JSON"),
    ("calc-drawing-number", r"is on the drawing already: write it as it is|is known already \(on the drawing"),
    ("calc-bare-number", r"calc of a single number adds nothing"),
    ("map-empty", r"the map has no task yet"),
    ("unused-diameter", r"the drawing has .* that no task uses"),
    ("missing-feature-tool", r"the drawing says .*: add its \w+ task"),
    ("body-count", r"the map leaves \d+ bodies"),
    ("no-group-needed", r"the drawing repeats no set of parts"),
    ("invented-feature", r"the drawing names no "),
    ("empty-group", r"has no part yet"),
    ("same-part", r"this is the same (part|feature) as"),
    ("frame-parent", r"frame \"in\":\"[^\"]*\" is not a part"),
    ("frame-bad", r"Map error: frame:"),
    ("after-unknown", r"\"after\":\"[^\"]*\" is not an earlier task"),
    ("row-off-list", r"is not on the parts list"),
    ("task-id-as-part", r"is a task id; name the part by its id"),
    ("unknown-part", r"is not a part of this map"),
    ("group-as-body", r"is a group \(no body\)"),
    ("join-own-feature", r"changed \w+'s body itself and made no new body"),
    ("multi-join", r"\"with\" names ONE body"),
    ("round-as-box", r"a round part is a cylinder|round part .*: write it with createCylinder"),
    ("through-hole-depth", r"a through hole has depth 0"),
    ("delete-the-part", r"deleting it removes the part"),
    ("not-on-drawing", r"(is|are) not on the drawing: copy the drawing's number"),
    ("repeat-bad", r"\"repeat\":"),
    ("line-no-key", r"the line has no \""),
    ("line-key-type", r"\" must be a "),
    ("tool-value", r"the \w+ call: |is out of range: give|must be a number|\" is missing|must be bigger than"),
    ("old-id-taken", r"is already used by T"),
    ("old-with-needs-id", r"\"with\" must name an earlier task's body"),
    ("tool-invalid", r"^Map error: "),
    ("calc-error", r"^Tool error: calc"),
])


def rule_of(msg):
    for k, p in RULES.items():
        if re.search(p, msg):
            return k
    return "other"


def refused(msg):
    msg = msg.replace("You wrote that same line already; it was answered: write the NEXT line (a new task, or {\"map_done\":true}).\n", "")
    return msg.startswith("Map error") or msg.startswith("Not added") or msg.startswith("Tool error")


ID = re.compile(r"^[A-Z]{1,6}\d{1,3}$")
NUM = re.compile(r"-?\d+(?:\.\d+)?")


def parse(answer):
    try: return json.loads(answer[answer.index("{"):answer.rindex("}") + 1])
    except (ValueError, TypeError): return None


def target(o):
    """The part a map line acts on (body/target, a copied "T1 BU1" read as BU1), its tool and its numbers."""
    c = (o or {}).get("call") or {}
    on = ""
    for k in ("body", "target"):
        if k in c:
            ids = [w for w in re.split(r"[\s\[\]()]+", str(c[k])) if ID.match(w)]
            on = ids[-1] if ids else str(c[k]); break
    nums = {round(float(v), 3) for k, v in c.items() if isinstance(v, (int, float)) and k != "tool"}
    return c.get("tool"), on, nums


def same_feature(bad, good):
    """Plan item 12: the accepted line acts on the same part and feature as the refused one: same tool, same part it
    acts on, and (for a new part) a shared size number (the same Ø / F line)."""
    tb, ob, nb = target(parse(bad)); tg, og, ng = target(parse(good))
    # a new part may change its tool (round-as-box: createBox -> createCylinder); a feature keeps its tool
    if tb is None or tg is None or ob != og or (tb != tg and (ob or not (tb.startswith("create") and tg.startswith("create")))): return False
    sizes = lambda n: {v for v in n if v not in (0.0, 1.0, 2.0, 30.0, 45.0, 90.0, 180.0, 270.0, 360.0)}
    return bool(sizes(nb) & sizes(ng)) or (not sizes(nb) and not sizes(ng))


CALC_RESULT = re.compile(r"^Result: [-\d. +*/()^a-z×]+ = ")


def task_passed(turns):
    """A task conversation passed the code check: a changing call got a tool Result (not a calc result)."""
    return any((d.get("sent") or "").startswith("Result:") and not CALC_RESULT.match(d.get("sent") or "") for d in turns)


def main(argv):
    files, since, out, synth = [], 0.0, "build/map-rules", None
    i = 0
    while i < len(argv):
        if argv[i] == "--since": since = float(argv[i + 1]); i += 2
        elif argv[i] == "--synthetic": synth = argv[i + 1]; i += 2
        elif argv[i] == "--out": out = argv[i + 1]; i += 2
        else: files.append(argv[i]); i += 1
    recs = []
    for f in files:
        for line in open(f, encoding="utf-8"):
            try: d = json.loads(line)
            except ValueError: continue
            if d.get("t", 0) >= since and d.get("id"): recs.append(d)
    recs.sort(key=lambda d: d["t"])
    # runs: each "open" of a map conversation starts one; its tasks are the "<prefix>-T..." turns until the next open
    runs = []
    for d in recs:
        cid = d["id"]
        if cid.endswith("-map"):
            if "open" in d or not runs or runs[-1]["id"] != cid: runs.append({"id": cid, "map": [], "tasks": {}})
            runs[-1]["map"].append(d)
        else:
            pre, _, tid = cid.rpartition("-")
            for r in reversed(runs):
                if r["id"] == pre + "-map":
                    r["tasks"].setdefault(tid, []).append(d); break
    counts, kept, dropped, examples = Counter(), Counter(), Counter(), []
    for run in runs:
        turns = [d for d in run["map"] if "open" not in d]
        # turn k: "sent" is the reply to answer k-1, "answer" is answer k
        for k in range(1, len(turns)):
            msg = turns[k].get("sent") or ""
            if not refused(msg): continue
            r = rule_of(msg); counts[r] += 1
            bad = turns[k - 1].get("answer") or ""
            fix, why = None, "no accepted line on the same part and feature"
            for j in range(k, len(turns)):
                nxt = turns[j + 1].get("sent") if j + 1 < len(turns) else None
                if nxt is None or not nxt.startswith("Added"): continue
                if not same_feature(bad, turns[j].get("answer") or ""): continue
                m = re.match(r"Added (T[\d.]+) ", nxt)
                if m and task_passed(run["tasks"].get(m.group(1), [])): fix = turns[j].get("answer"); why = ""
                else: why = "the accepted task did not pass the code check"
                break
            e = {"conv": run["id"], "rule": r, "mistake": bad, "check": msg.split("\nParts:")[0], "fix": fix}
            if fix: kept[r] += 1; examples.append(e)
            else: dropped[r] += 1
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "mistake_fix.jsonl"), "w", encoding="utf-8") as w:
        for e in examples: w.write(json.dumps(e, ensure_ascii=False) + "\n")
    with open(os.path.join(out, "map-rules.md"), "w", encoding="utf-8") as w:
        w.write("| Rule | Fired | Kept (mistake -> fix) | Dropped |\n|---|---|---|---|\n")
        for r, n in counts.most_common(): w.write(f"| {r} | {n} | {kept[r]} | {dropped[r]} |\n")
        w.write(f"\n{len(runs)} map runs, {sum(counts.values())} refusals, {sum(kept.values())} kept, {sum(dropped.values())} dropped.\n")
    if synth:
        # synthetic mistake -> fix (AiMistakeFactoryTest): examples per rule the code gave and per injected mistake
        per_rule, per_kind = Counter(), Counter()
        for line in open(synth, encoding="utf-8"):
            e = json.loads(line); per_rule[rule_of(e["check"])] += 1; per_kind[e["kind"]] += 1
        with open(os.path.join(out, "map-rules.md"), "a", encoding="utf-8") as w:
            w.write("\n## Synthetic mistake -> fix (factory maps, one injected mistake each)\n\n| Rule (the code's refusal) | Examples |\n|---|---|\n")
            for r, n in per_rule.most_common(): w.write(f"| {r} | {n} |\n")
            w.write("\n| Injected mistake | Examples |\n|---|---|\n")
            for k, n in per_kind.most_common(): w.write(f"| {k} | {n} |\n")
            w.write(f"\n{sum(per_rule.values())} synthetic examples.\n")
    print(open(os.path.join(out, "map-rules.md")).read())


if __name__ == "__main__":
    main(sys.argv[1:])

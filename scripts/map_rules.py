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
    ("calc-drawing-number", r"is on the drawing already: write it as it is"),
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
    ("tool-invalid", r"^Map error: "),
    ("calc-error", r"^Tool error: calc"),
])


def rule_of(msg):
    for k, p in RULES.items():
        if re.search(p, msg):
            return k
    return "other"


def refused(msg):
    return msg.startswith("Map error") or msg.startswith("Not added") or msg.startswith("Tool error")


def main(argv):
    files, since, out = [], 0.0, "build/map-rules"
    i = 0
    while i < len(argv):
        if argv[i] == "--since": since = float(argv[i + 1]); i += 2
        elif argv[i] == "--out": out = argv[i + 1]; i += 2
        else: files.append(argv[i]); i += 1
    convs = {}
    for f in files:
        for line in open(f, encoding="utf-8"):
            try: d = json.loads(line)
            except ValueError: continue
            cid = d.get("id", "")
            if not cid.endswith("-map") or d.get("t", 0) < since: continue
            convs.setdefault(cid, []).append(d)
    counts, examples = Counter(), []
    for cid, turns in convs.items():
        # turn k: "sent" is the reply to answer k-1, "answer" is answer k
        for k in range(1, len(turns)):
            msg = turns[k].get("sent") or ""
            if not refused(msg): continue
            r = rule_of(msg); counts[r] += 1
            bad = turns[k - 1].get("answer") or ""
            fix = None
            for j in range(k, len(turns)):
                nxt = turns[j + 1].get("sent") if j + 1 < len(turns) else None
                if nxt is not None and nxt.startswith("Added"):
                    fix = turns[j].get("answer"); break
            examples.append({"conv": cid, "rule": r, "mistake": bad, "check": msg.split("\nParts:")[0], "fix": fix})
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "mistake_fix.jsonl"), "w", encoding="utf-8") as w:
        for e in examples: w.write(json.dumps(e, ensure_ascii=False) + "\n")
    with open(os.path.join(out, "map-rules.md"), "w", encoding="utf-8") as w:
        w.write("| Rule | Fired | With a fix |\n|---|---|---|\n")
        fixed = Counter(e["rule"] for e in examples if e["fix"])
        for r, n in counts.most_common(): w.write(f"| {r} | {n} | {fixed[r]} |\n")
        w.write(f"\n{len(convs)} map conversations, {sum(counts.values())} refusals, {sum(fixed.values())} mistake -> fix examples.\n")
    print(open(os.path.join(out, "map-rules.md")).read())


if __name__ == "__main__":
    main(sys.argv[1:])

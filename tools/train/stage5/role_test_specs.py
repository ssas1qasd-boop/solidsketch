#!/usr/bin/env python3
"""Owner 2026-12-15 15:57: test the 4 stage 5 role LoRAs (worker, retry, judge, plan) on the QDC phone with 1000 questions.
Specs for the questions, TEST split only (specs.py TEST_GRID sizes: never in training, the stage 5 mix gate refused them),
with their own seed, so they differ from the frozen 120 / 200. AiTeamRowsTest.fullBuild records each spec's model
conversations exactly as the app sends them; role_test_questions.py turns them into one question per model turn.
Usage: role_test_specs.py <out.jsonl>"""
import json, os, random, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from specs import team_spec

PLAN = [("part", 120), ("then", 80), ("planner", 220), ("retry", 160), ("nudge", 120), ("judge", 200), ("skill", 40)]


def specs(seed=7701):
    rnd = random.Random(seed); out = []; seen = set()
    for kind, n in PLAN:
        i = 0; tries = 0
        while i < n and tries < n * 20:
            tries += 1
            k = "part" if kind in ("nudge", "judge") else kind
            sp = team_spec(rnd, "test", k, "en" if i % 2 == 0 else "ar", i)
            if (kind, sp["request"]) in seen: continue
            seen.add((kind, sp["request"]))
            sp["kind"] = kind; sp["id"] = "role" + sp["id"].replace(f"-{k}-", f"-{kind}-", 1); out.append(sp); i += 1
    return out


if __name__ == "__main__":
    rows = specs()
    with open(sys.argv[1], "w", encoding="utf-8") as w:
        for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")
    from collections import Counter
    print(len(rows), "role test specs", dict(Counter(r["kind"] for r in rows)))

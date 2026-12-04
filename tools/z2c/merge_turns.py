#!/usr/bin/env python3
"""Adds Zero-to-CAD turn shards (dirs with turns.jsonl + systems.json, from the z2c-turns CI artifacts) to the factory
turns in <out> (build/ai_train) before tools/train/mix.py. Systems are stored once by hash; a hash that already holds a
different system is a PROBLEM (the turns would point at the wrong prompt). Exam samples (z2c-exam) never get in.
Usage: python3 tools/z2c/merge_turns.py <out> <shard dir>..."""
import json, os, sys


def merge(out, dirs):
    sys_path = os.path.join(out, "systems.json")
    systems = json.load(open(sys_path, encoding="utf-8"))
    added = skipped = 0
    with open(os.path.join(out, "turns.jsonl"), "a", encoding="utf-8") as w:
        for d in dirs:
            t, s = os.path.join(d, "turns.jsonl"), os.path.join(d, "systems.json")
            if not (os.path.isfile(t) and os.path.isfile(s)):
                skipped += 1; continue
            for h, v in json.load(open(s, encoding="utf-8")).items():
                if systems.setdefault(h, v) != v:
                    raise SystemExit(f"PROBLEM: system hash {h} holds two different prompts")
            for line in open(t, encoding="utf-8"):
                if not line.strip(): continue
                if "z2c-exam" in json.loads(line).get("sample", ""):
                    raise SystemExit("PROBLEM: exam gate: a z2c-exam sample is in the turns")
                w.write(line if line.endswith("\n") else line + "\n"); added += 1
    json.dump(systems, open(sys_path, "w", encoding="utf-8"))
    return added, skipped


if __name__ == "__main__":
    a, s = merge(sys.argv[1], sys.argv[2:])
    print(f"z2c turns added: {a} (shards without turns: {s})")

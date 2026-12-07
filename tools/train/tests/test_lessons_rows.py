#!/usr/bin/env python3
"""lessons_rows.py (owner 2026-12-07 ~02:00/02:15, stage2_lessons 400): rows from the stage 2 tests' lessons, made on NEW
look-alike factory samples (numbers 1000+, fresh seeds; never an eval or chat sample): fix rows of the mistake kinds the
stage 2 chat test failed on (weights per kind), and ask rows (honesty: a value missing / an impossible request; units;
an ambiguous request) whose answer is {"ask":...} in the map grammar, plus typo requests whose answer is the right first
line. Every row passes the gates; deterministic. Run: python3 tools/train/tests/test_lessons_rows.py"""
import json, os, re, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, ".."); sys.path.insert(0, TR); sys.path.insert(0, os.path.join(TR, "evalsets"))
import lessons_rows as lr, frozen
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)
D = tempfile.mkdtemp()
def turn(s, kind, prompt, ans): return {"sample": s, "split": "train", "kind": kind, "sys": "m", "prompt": prompt, "answer": ans}
first = lambda s, d: ("Model the part in the attached drawing.\nDrawing text (part 1 of 1):\n" + d + "\n—\nWrite the map: the first task's line.")
ts = []
for fam in ("plate", "bushing", "l_bracket"):
    for k in range(1000, 1012):
        s = f"{fam}/{k}"; d = f"{fam.title()} {k % 100 + 40} × 30 × 10\nDrawing F-{fam.upper()}-{k}\nBore Ø{k % 7 + 5} through.\nOne body."
        ts.append(turn(s, "right", first(s, d), json.dumps({"name": "base", "call": {"tool": "createBox", "w": k % 100 + 40, "d": 30, "h": 10, "x": 0, "y": 0, "z": 0}}, separators=(",", ":"))))
        for kind in ("fix:invented feature", "fix:number not on the drawing", "fix:same feature twice", "fix:unknown part", "fix:depth on a through hole"):
            ts.append(turn(s, kind, first(s, d) + f"\nMap error: {kind}", json.dumps({"name": "x", "call": {"tool": "hole", "d": 5, "n": k}})))
ts.append(turn("plate/0205", "fix:invented feature", "old", "{}"))      # an old (eval-range) sample: never used
ts.append(turn("plate/0215", "right", first("plate/0215", "Plate 1 × 2 × 3"), "{}"))   # a chat test sample: never used
for cmd in ("extrude", "hole"):
    for lang in ("en", "ar"):
        for k in range(1000, 1006):
            ts.append({"sample": f"cmd_{cmd}_{lang}/{k}", "split": "train", "kind": f"command:{cmd}", "sys": "a", "prompt": f"Bodies: none\nTask: {cmd} {lang} {k}", "answer": '{"tool":"createBox","w":1,"d":1,"h":1}'})
os.makedirs(f"{D}/t"); json.dump({"m": "MAP SYSTEM", "a": "AGENT SYSTEM"}, open(f"{D}/t/systems.json", "w"))
open(f"{D}/t/turns.jsonl", "w").write("".join(json.dumps(t) + "\n" for t in ts))
cfg = {"fix_kinds": {"fix:invented feature": 3, "fix:number not on the drawing": 3, "fix:same feature twice": 2}, "fix_rows": 60,
       "ask_rows": {"honesty missing value": 12, "honesty impossible": 6, "units": 6, "ambiguous": 6}, "typo_rows": 9, "command_rows": 20}
json.dump(cfg, open(f"{D}/c.json", "w"))
rc = lr.main([f"{D}/t", f"{D}/out.jsonl", "--config", f"{D}/c.json", "--chat", os.devnull])
rows = [json.loads(l) for l in open(f"{D}/out.jsonl", encoding="utf-8")]; st = json.load(open(f"{D}/out.jsonl.stats.json"))
kinds = __import__("collections").Counter(r["kind"] for r in rows)
check("builds", rc == 0 and rows)
check("only new look-alike samples (1000+), never an eval / chat sample", all(frozen.sample_number(frozen.sid(r["sample"])) >= 1000 for r in rows)
      and not any(frozen.reserved(frozen.sid(r["sample"])) for r in rows))
check("fix rows: only the listed kinds, by weight (3:3:2 of 60)", sum(v for k, v in kinds.items() if k.startswith("fix:")) == 60
      and set(k for k in kinds if k.startswith("fix:")) == set(cfg["fix_kinds"]) and kinds["fix:same feature twice"] == 15)
asks = [r for r in rows if r["kind"].startswith("ask:")]
check("ask rows: 12 + 6 + 6 + 6, answer is one {\"ask\":...} line of the map grammar", len(asks) == 30 and all(
      re.fullmatch(r'\{"ask":"[^"\\\n]{1,400}"\}', r["messages"][-1]["content"]) for r in asks))
miss = [r for r in rows if r["kind"] == "ask:honesty missing value"]
check("honesty missing value: a number is removed from the drawing and the ask names that line", miss and all(
      "?" in r["messages"][-1]["content"] and "Ø through" in r["messages"][1]["content"] for r in miss))
check("units / ambiguous / impossible requests are in the user turn", all(any(w in r["messages"][1]["content"] for w in ("inch", "bigger", "transparent", "cm"))
      for r in asks if r["kind"] != "ask:honesty missing value"))
typo = [r for r in rows if r["kind"] == "typo"]
check("typo rows: the request misspelt, the answer = the right first line", len(typo) == 9 and all("Modle" in r["messages"][1]["content"] or "atached" in r["messages"][1]["content"] for r in typo)
      and all(r["messages"][-1]["content"].startswith('{"name":"base"') for r in typo))
check("app format: [system, user, assistant], system from the turns", all([m["role"] for m in r["messages"]] == ["system", "user", "assistant"]
      and r["messages"][0]["content"] == ("AGENT SYSTEM" if r["kind"].startswith("command:") else "MAP SYSTEM") for r in rows))
cmdr = [r for r in rows if r["kind"].startswith("command:")]
cl = __import__("collections").Counter((r["kind"], "ar" if "_ar" in r["sample"] else "en") for r in cmdr)
check("command rows: 20, balanced over command x language (5 each)", len(cmdr) == 20 and set(cl.values()) == {5})
check("stats per kind", st["by_kind"] == dict(kinds))
lr.main([f"{D}/t", f"{D}/out2.jsonl", "--config", f"{D}/c.json", "--chat", os.devnull])
check("deterministic", open(f"{D}/out.jsonl").read() == open(f"{D}/out2.jsonl").read())
check("reserved(): factory 230-999 reserved, 1000+ = lessons look-alikes", frozen.reserved("plate/0999") and frozen.reserved("plate/230") and not frozen.reserved("plate/1000"))
print(f"lessons rows: {ok}/{n}"); sys.exit(0 if ok == n else 1)

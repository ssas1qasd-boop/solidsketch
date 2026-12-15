#!/usr/bin/env python3
"""Stage 5 role-LoRA test on Qualcomm (owner 2026-12-15 15:57: 1000 questions, like the 1000 of the main model).
rows.jsonl (AiTeamRowsTest.fullBuild on role_test_specs.py, TEST split only) -> one question per learned model turn
(weight 1): the prompt is the conversation up to that turn in the app's gemma4 text, the gold is that turn.
Role of a row as the LoRAs were trained (roles.py role_of): worker = team_worker + team_skill, retry = team_retry + team_nudge,
judge = team_judge, plan = team_plan. 250 per role (en/ar balanced, distinct prompts), 10 batches of 100 = 25 per role.
Usage: role_test_questions.py <rows.jsonl> <out dir>  -> out/bNN.jsonl {id, role, prompt} + out/expect.json"""
import json, os, random, sys

ROLE = {"team_worker": "worker", "team_skill": "worker", "team_retry": "retry", "team_nudge": "retry",
        "team_judge": "judge", "team_plan": "plan"}
PER_ROLE, BATCHES = 250, 10


def text(msgs):
    """The app's gemma4 prompt (AiLlama): every message as <|turn>{role}\\n{trim}<turn|>\\n, then <|turn>model\\n."""
    t = "".join("<|turn>" + ("model" if m["role"] == "assistant" else m["role"]) + "\n" + m["content"].strip() + "<turn|>\n"
                for m in msgs)
    return t + "<|turn>model\n"


def questions(rows):
    out = {k: [] for k in set(ROLE.values())}; seen = set()
    for r in rows:
        role = ROLE.get(r.get("source"))
        if not role: continue
        ms, w = r["messages"], r["weights"]
        for i, m in enumerate(ms):
            if m["role"] != "assistant" or not w[i]: continue
            p = text(ms[:i])
            if p in seen: continue
            seen.add(p)
            last_user = next(x["content"] for x in reversed(ms[:i]) if x["role"] == "user")
            out[role].append({"role": role, "prompt": p, "gold": m["content"], "lang": r.get("lang", ""),
                              "source": r["source"], "sample": r.get("sample", ""), "turn": i, "ask": last_user})
    return out


def main(argv):
    rows = [json.loads(l) for l in open(argv[0], encoding="utf-8") if l.strip()]
    os.makedirs(argv[1], exist_ok=True); rnd = random.Random(7702); by = questions(rows); pick = {}
    for role, qs in sorted(by.items()):
        en = [q for q in qs if q["lang"] != "ar"]; ar = [q for q in qs if q["lang"] == "ar"]
        rnd.shuffle(en); rnd.shuffle(ar); half = PER_ROLE // 2
        a = ar[:max(half, PER_ROLE - len(en))]; e = en[:PER_ROLE - len(a)]
        sel = e + a; rnd.shuffle(sel); pick[role] = sel
        print(role, "turns", len(qs), "en", len(en), "ar", len(ar), "picked", len(sel))
    expect = {}; per = PER_ROLE // BATCHES
    for b in range(BATCHES):
        with open(os.path.join(argv[1], f"b{b + 1:02d}.jsonl"), "w", encoding="utf-8") as f:
            for role in ("worker", "retry", "judge", "plan"):
                for j, q in enumerate(pick.get(role, [])[b * per:(b + 1) * per]):
                    i = f"{role[0]}{b + 1:02d}{j + 1:02d}"
                    f.write(json.dumps({"id": i, "role": role, "prompt": q["prompt"]}, ensure_ascii=False) + "\n")
                    expect[i] = {k: q[k] for k in ("role", "gold", "lang", "source", "sample", "turn", "ask")}
    json.dump(expect, open(os.path.join(argv[1], "expect.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=0)
    print("questions", len(expect)); return 0 if len(expect) == PER_ROLE * 4 else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

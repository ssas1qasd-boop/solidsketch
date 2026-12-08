#!/usr/bin/env python3
"""Owner 2026-12-09: the load_skill eval set and its scoring (never trained: request seeds 9000+ / 14000+, training uses 3000-8099).
  eval:call        worker system + index, typed request -> {"load_skill": <right recipe>}
  eval:nocall      commands the base prompt covers (list / delete / move / sphere / box, English and Arabic) -> a tool call, NO load_skill
  eval:continue    the prompt up to "Result: <skill text>" -> the recipe's first tool call
  eval:json_judge  judge system + index, request, load_skill call, Result -> the judge's own JSON ({"ok":...})
  eval:json_plan   liaison system + index, request, call, Result -> the plan's own JSON ({"steps":[...]}); the liaison system here is a
                   short stand-in for the app's (role eval files hold the real ones)
Rows: {id, kind, messages (the prompt), want}; answers: {id: text} (tools/train/export/npu_prompts.py collect writes that shape).
Metrics: call_rate (skill prompts answered with a load_skill of a listed skill), exact_skill_rate (the right one), nocall_rate,
continue_tool_rate (the answer is a tool call of the wanted tool), json_return_rate (judge + plan: parses, has the role's key).
Usage: skill_eval.py make <skills dir> <command turns dir> <out.jsonl> [--call 100 --nocall 60 --continue 60 --judge 40 --plan 40]
       skill_eval.py score <eval.jsonl> <answers.json>"""
import json, os, random, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import skill_rows as SR

JUDGE = 'You check one CAD step of SolidSketch. Answer with ONE line: {"ok":true} or {"ok":false,"why":"<short reason>"}.'
LIAISON = ("You are the liaison of an AI team in SolidSketch (CAD). Split the user's request into steps done one after the other. "
           'Answer with ONE line of JSON: {"steps":[{"title":"<short>","do":"<what to do>"}]}.')


def nocall(k, lang):
    r = random.Random(f"skill_eval/nocall/{lang}/{k}"); d = r.randint(10, 90); w, h = r.randint(20, 120), r.randint(5, 40); j = r.randint(1, 4)
    ar = lang == "ar"
    opts = [("اعرض الأجسام." if ar else "List the bodies.", {"tool": "listBodies"}),
            (f"امسح Box {j}." if ar else f"Delete Box {j}.", {"tool": "delete", "body": f"Box {j}"}),
            (f"حرك Box 1 {d} مم على X." if ar else f"Move Box 1 by {d} mm along X.", {"tool": "move", "body": "Box 1", "dx": d, "dy": 0, "dz": 0}),
            (f"اعمل كرة قطرها {d}." if ar else f"Make a sphere of diameter {d}.", {"tool": "createSphere", "d": d, "x": 0, "y": 0, "z": 0}),
            (f"اعمل صندوق {w} في {d} في {h}." if ar else f"Make a box {w} x {d} x {h} mm.", {"tool": "createBox", "w": w, "d": d, "h": h, "x": 0, "y": 0, "z": 0})]
    t, g = opts[k % len(opts)]
    return t, SR.compact(g)


def make(skills_dir, cmd_dirs, n):
    skills = SR.load_skills(skills_dir); idx = SR.index_line(skills); tpl = SR.templates(cmd_dirs)
    def system(text, lang): return tpl[lang][0] + "Do only this task: " + text + "\n" + tpl[lang][1] + idx
    def user(t): return "Bodies: none\nTask: " + t
    fam = lambda i: SR.FAMILIES[i % len(SR.FAMILIES)]; lang = lambda i: "ar" if (i // len(SR.FAMILIES)) % 2 else "en"
    rows = []
    for i in range(n.get("call", 0)):
        f, l = fam(i), lang(i); t, _ = SR.request(f, l, 9000 + i)
        rows.append({"id": f"call-{i:03d}", "kind": "eval:call", "messages": [{"role": "system", "content": system(t, l)}, {"role": "user", "content": user(t)}], "want": SR.compact({"load_skill": SR.SKILL_OF[f]})})
    for i in range(n.get("continue", 0)):
        f, l = fam(i), lang(i); t, g = SR.request(f, l, 14000 + i); sk = SR.SKILL_OF[f]
        rows.append({"id": f"cont-{i:03d}", "kind": "eval:continue", "messages": [{"role": "system", "content": system(t, l)}, {"role": "user", "content": user(t)},
                     {"role": "assistant", "content": SR.compact({"load_skill": sk})}, {"role": "user", "content": "Result: " + SR.load_text(skills, sk)}], "want": g})
    for i in range(n.get("nocall", 0)):
        l = "ar" if i % 2 else "en"; t, g = nocall(i // 2, l)
        rows.append({"id": f"nocall-{i:03d}", "kind": "eval:nocall", "messages": [{"role": "system", "content": system(t, l)}, {"role": "user", "content": user(t)}], "want": g})
    for kind, role, sysm, want in (("judge", "judge", JUDGE, '{"ok":true}'), ("plan", "plan", LIAISON, '{"steps":[{"title":"a","do":"b"}]}')):
        for i in range(n.get(role, 0)):
            f, l = fam(i), lang(i); t, _ = SR.request(f, l, 19000 + i); sk = SR.SKILL_OF[f]
            u = f"Step: {t}\nBodies before: none\nBodies after: \"Cylinder 1\": 120.0 x 120.0 x 16.0 mm" if role == "judge" else t
            rows.append({"id": f"{role}-{i:03d}", "kind": f"eval:json_{role}", "messages": [{"role": "system", "content": sysm + idx}, {"role": "user", "content": u},
                         {"role": "assistant", "content": SR.compact({"load_skill": sk})}, {"role": "user", "content": "Result: " + SR.load_text(skills, sk)}], "want": want})
    return rows


def parse(text):
    try:
        t = (text or "").strip(); a, b = t.find("{"), t.rfind("}")
        o = json.loads(t[a:b + 1]) if a >= 0 and b > a else None
        return o if isinstance(o, dict) else None
    except Exception: return None


def score(rows, got):
    names = {s["name"] for s in SR.listed(SR.load_skills(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app/src/debug/assets/ai/skills")))}
    cnt = {k: [0, 0] for k in ("call", "exact", "nocall", "cont", "json")}
    for r in rows:
        g = got.get(r["id"], ""); o = parse(g); k = r["kind"]
        if k == "eval:call":
            cnt["call"][1] += 1; cnt["exact"][1] += 1
            ls = (o or {}).get("load_skill")
            cnt["call"][0] += isinstance(ls, str) and (ls in names or ls.lower() in SR.WORDS)
            cnt["exact"][0] += ls == json.loads(r["want"])["load_skill"]
        elif k == "eval:nocall":
            cnt["nocall"][1] += 1; cnt["nocall"][0] += bool(o) and "load_skill" not in o and any(x in o for x in ("tool", "answer", "cannot"))
        elif k == "eval:continue":
            cnt["cont"][1] += 1; cnt["cont"][0] += bool(o) and o.get("tool") == json.loads(r["want"])["tool"]
        else:
            cnt["json"][1] += 1; cnt["json"][0] += bool(o) and "load_skill" not in o and (("ok" in o) if k.endswith("judge") else isinstance(o.get("steps"), list))
    rate = lambda k: (cnt[k][0] / cnt[k][1]) if cnt[k][1] else None
    return {"call_rate": rate("call"), "exact_skill_rate": rate("exact"), "nocall_rate": rate("nocall"), "continue_tool_rate": rate("cont"), "json_return_rate": rate("json"),
            "n": {k: v[1] for k, v in cnt.items()}}


def main(argv):
    if argv and argv[0] == "make":
        opts = {}; pos = []; i = 1
        while i < len(argv):
            if argv[i].startswith("--"): opts[argv[i][2:]] = int(argv[i + 1]); i += 2
            else: pos.append(argv[i]); i += 1
        n = {"call": opts.get("call", 100), "nocall": opts.get("nocall", 60), "continue": opts.get("continue", 60), "judge": opts.get("judge", 40), "plan": opts.get("plan", 40)}
        rows = make(pos[0], [pos[1]], n)
        with open(pos[2], "w", encoding="utf-8") as f:
            for r in rows: f.write(json.dumps(r, ensure_ascii=False) + "\n")
        print(json.dumps({"rows": len(rows), "n": n})); return 0
    if argv and argv[0] == "score":
        rows = [json.loads(l) for l in open(argv[1], encoding="utf-8") if l.strip()]; got = json.load(open(argv[2], encoding="utf-8"))
        m = score(rows, got); print(json.dumps(m, indent=1)); return 0
    print(__doc__); return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

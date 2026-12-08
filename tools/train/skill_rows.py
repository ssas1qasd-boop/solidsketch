#!/usr/bin/env python3
"""Owner 2026-12-08 ~14:40 UTC (stage 4 source skill_calls): rows for on-demand skills. Agent 4's build (branch stage5-genie8k)
no longer puts the skills in the system prompt: the system ends with the names-only index line (AiAgent.skillIndex), the
model asks {"load_skill":"<name or words>"} (AiAgent.Call.LoadSkill) and the app answers "Result: <skill text>"
(AiSkills.load: "# Skill: <name>\\n<body>\\n(reference files: ...)", at most 6,000 characters). Three kinds of rows:
  skill:call      system + typed request -> {"load_skill":"recipe-<family>"} (flange also by words); trains the first assistant message
  skill:continue  system, request, that call, "Result: <skill text>" -> the first correct tool call; "target": "last"
                  (app_format: the last assistant message is trained, everything before it is the prompt)
  skill:nocall    a command whose tool is in the base prompt (AiCommandRowsTest turns: extrude, copy, loft, fillet, hole, pattern,
                  revolve, sweep; English / Egyptian Arabic) -> its tool call, NO load_skill: the model must not call on nothing.
Systems are the app's agent prompt of the request (taken from the command turns' systems.json, their old skills block cut
off) + the index line. Exam skills (exclude: CS-4L60) and guide-* are never in the index or in a row. Sample ids skill_<family>_<lang>/<k>, k >= 3000
(never a factory, chat or reserved id). Deterministic.
Usage: skill_rows.py <skills dir> <command turns dir>... <out.jsonl> [--call 100 --continue 100 --nocall 100 --skip 8]"""
import collections, json, os, random, re, sys

FAMILIES = ("flange", "plate", "bushing", "stepped_shaft", "l_bracket")
SKILL_OF = {"flange": "recipe-flange", "plate": "recipe-plate", "bushing": "recipe-bushing", "stepped_shaft": "recipe-stepped-shaft", "l_bracket": "recipe-l-bracket"}
WORDS = {"flange": "recipe-flange"}   # words -> the skill the Kotlin test proves they load   # AiOnDemandSkillsTest.wordsFindTheBestSkill...: "flange" loads recipe-flange; other words may hit a guide-* section, so exact names only
K0 = 3000
INDEX_HEAD = 'Skills (load one when needed): {"load_skill":"<name>"}. Names: '   # AiAgent.skillIndex at stage5-genie8k 0ba3904 (agent 4, "FOR AGENT 3")
ARABIC = re.compile("[؀-ۿ]")


def parse(text):
    """AiSkills.parse: ('---\\nkey: value\\n---\\nbody') -> (header dict, body trimmed)."""
    t = text.replace("\r\n", "\n")
    if not t.startswith("---\n"): return {}, t.strip()
    end = t.find("\n---", 4)
    if end < 0: return {}, t.strip()
    head = {}
    for line in t[4:end].split("\n"):
        i = line.find(":")
        if i > 0: head[line[:i].strip()] = line[i + 1:].strip()
    nl = t.find("\n", end + 1)
    return head, t[(len(t) if nl < 0 else nl + 1):].strip()


def load_skills(root):
    out = []
    for d in sorted(os.listdir(root)):
        p = os.path.join(root, d, "SKILL.md")
        if not os.path.isfile(p): continue
        h, body = parse(open(p, encoding="utf-8").read())
        if "name" not in h or "description" not in h: continue
        rd = os.path.join(root, d, "reference")
        refs = sorted(os.listdir(rd)) if os.path.isdir(rd) else []
        out.append({"name": h["name"], "exam": "CS-4L60" in h.get("exclude", ""), "body": body, "refs": refs})
    return out


def listed(skills): return [s for s in skills if not s["name"].startswith("guide-") and not s["exam"]]


def index_line(skills):
    """AiAgent.skillIndex: names only, no guide-* and no exam-answer skill."""
    names = [s["name"] for s in listed(skills)]
    return INDEX_HEAD + ", ".join(names) + ".\n" if names else ""


def load_text(skills, name_or_words):
    """AiSkills.load for an exact name (or the words in WORDS, which the Kotlin test proves); KeyError otherwise."""
    w = name_or_words.strip(); w = WORDS.get(w.lower(), w)
    s = next((s for s in listed(skills) if s["name"].lower() == w.lower()), None)
    if s is None: raise KeyError(name_or_words)
    t = "# Skill: " + s["name"] + "\n" + s["body"] + "\n"
    if s["refs"]: t += "(reference files: " + ", ".join("reference/" + r for r in s["refs"]) + '; ask one section with {"read_skill":"' + s["name"] + '","section":"<heading>"})\n'
    return t[:6000]


def f(v): return str(int(v)) if float(v) == int(v) else str(v)


def request(family, lang, k):
    """(typed request, gold first tool call) of one sample; fresh numbers from its seed."""
    r = random.Random(f"skill_calls/{family}/{lang}/{k}")
    ar = lang == "ar"
    if family == "flange":
        D = r.choice(range(80, 181, 10)); T = r.randint(10, 24); Hd = r.choice(range(30, 80, 2)); Hh = r.randint(20, 50); B = r.choice(range(16, 40, 2)); n = r.randint(3, 8); h = r.randint(6, 14); P = D - r.choice(range(24, 40, 2))
        t = (f"اعمل فلانشة: قرص قطره {D} وسمكه {T} مم، وفوقه هب قطره {Hd} وارتفاعه {Hh}، وخرم في النص قطره {B}، و{n} خروم قطر {h} على دايرة قطرها {P}." if ar else
             f"Model a flange: disc Ø{D} x {T} mm, hub Ø{Hd} x {Hh} mm on top, bore Ø{B} through, {n} holes Ø{h} on a PCD of {P}.")
        g = {"tool": "createCylinder", "d": D, "h": T, "x": 0, "y": 0, "z": 0}
    elif family == "plate":
        L = r.randint(60, 200); W = r.randint(40, 120); T = r.randint(4, 20); n = r.randint(2, 6); h = r.randint(5, 14)
        t = (f"اعمل لوح {L} في {W} وسمكه {T} مم في نص الأصل، وفيه {n} خروم نافذة قطر {h}." if ar else
             f"Make a plate {L} x {W} x {T} mm centred on the origin with {n} through holes of Ø{h}.")
        g = {"tool": "createBox", "w": L, "d": W, "h": T, "x": 0, "y": 0, "z": 0}
    elif family == "bushing":
        O = r.choice(range(30, 91, 2)); Ln = r.randint(20, 80); B = O - r.choice(range(10, 22, 2)); C = B + r.choice(range(4, 12, 2)); cd = r.randint(3, 10)
        t = (f"اعمل بوشة: القطر الخارجي {O} والطول {Ln} مم، والخرم قطره {B} وفيه counterbore قطره {C} وعمقه {cd}." if ar else
             f"Model a bushing: outer Ø{O}, length {Ln} mm, bore Ø{B} with a counterbore Ø{C} x {cd} deep.")
        g = {"tool": "createCylinder", "d": O, "h": Ln, "x": 0, "y": 0, "z": 0}
    elif family == "stepped_shaft":
        d1 = r.choice(range(30, 61, 2)); d2 = d1 - r.choice(range(4, 10, 2)); d3 = d2 - r.choice(range(4, 10, 2)); l1, l2, l3 = (r.randint(20, 60) for _ in range(3))
        t = (f"اعمل عمود مدرّج على Z وفيه keyway: الدرجة 1 قطر {d1} وطول {l1}، الدرجة 2 قطر {d2} وطول {l2}، الدرجة 3 قطر {d3} وطول {l3}." if ar else
             f"Stepped shaft along Z with a keyway: step 1 Ø{d1} x {l1}, step 2 Ø{d2} x {l2}, step 3 Ø{d3} x {l3}.")
        g = {"tool": "createCylinder", "d": d1, "h": l1, "x": 0, "y": 0, "z": 0}
    else:
        L = r.randint(60, 140); hw = r.randint(15, 50); tt = r.randint(4, 12); H = r.randint(30, 90)
        t = (f"اعمل L-bracket: القاعدة من x 0 لـ {L}، ومن y -{hw} لـ {hw}، وسمكها {tt}؛ والواقف سمكه {tt} وارتفاعه {H} عند طرف x = 0." if ar else
             f"Make an L-bracket: base x 0 to {L}, y -{hw} to {hw}, {tt} thick; upright {tt} thick and {H} high at the x = 0 end.")
        g = {"tool": "createBlock", "x0": 0, "x1": L, "y0": -hw, "y1": hw, "z0": 0, "z1": tt}
    return t, json.dumps(g, ensure_ascii=False, separators=(",", ":"))


def compact(o): return json.dumps(o, ensure_ascii=False, separators=(",", ":"))


def templates(dirs):
    """Per language: (prefix up to 'Do only this task: ', the lines after the task text, the old skills block cut off) from the command turns."""
    out = {}
    for d in dirs:
        systems = json.load(open(os.path.join(d, "systems.json"), encoding="utf-8"))
        for l in open(os.path.join(d, "turns.jsonl"), encoding="utf-8"):
            if not l.strip(): continue
            t = json.loads(l); lang = "ar" if ARABIC.search(t["prompt"]) else "en"
            if lang in out: continue
            sy = systems[t["sys"]].split("\n# Skill: ")[0]; text = t["prompt"].split("Task: ", 1)[1]
            pre, rest = sy.split("Do only this task: ", 1)
            if not rest.startswith(text + "\n"): continue
            out[lang] = (pre, rest[len(text) + 1:])
    return out


def build(skills_dir, cmd_dirs, n):
    skills = load_skills(skills_dir); idx = index_line(skills); tpl = templates(cmd_dirs)
    if set(tpl) != {"en", "ar"}: raise SystemExit("PROBLEM: the command turns need an English and an Arabic system")
    def system(text, lang): return tpl[lang][0] + "Do only this task: " + text + "\n" + tpl[lang][1] + idx
    def user(text): return "Bodies: none\nTask: " + text
    rows = []
    for kind, base in (("call", 0), ("continue", 5000)):
        for i in range(n.get(kind, 0)):
            fam = FAMILIES[i % len(FAMILIES)]; lang = "ar" if (i // len(FAMILIES)) % 2 else "en"; k = n.get("k0", K0) + base + i
            text, gold = request(fam, lang, k)
            name = fam.replace("_", " ") if fam in ("flange",) and (i // (2 * len(FAMILIES))) % 3 == 2 else SKILL_OF[fam]
            call = compact({"load_skill": name})
            ms = [{"role": "system", "content": system(text, lang)}, {"role": "user", "content": user(text)}, {"role": "assistant", "content": call}]
            r = {"kind": "skill:" + kind, "sample": f"skill_{fam}_{lang}/{k}", "src": "skill_calls"}
            if kind == "continue": ms += [{"role": "user", "content": "Result: " + load_text(skills, name)}, {"role": "assistant", "content": gold}]; r["target"] = "last"
            rows.append(dict(r, messages=ms))
    # no-call rows: command turns (their tool is in the base prompt), English / Arabic alternately, per command
    groups = collections.OrderedDict()
    for d in cmd_dirs:
        systems = json.load(open(os.path.join(d, "systems.json"), encoding="utf-8"))
        for l in open(os.path.join(d, "turns.jsonl"), encoding="utf-8"):
            if not l.strip(): continue
            t = json.loads(l); groups.setdefault((t["kind"], "ar" if ARABIC.search(t["prompt"]) else "en"), []).append((t, systems[t["sys"]]))
    want, i = n.get("nocall", 0), n.get("skip", 0)   # skip: the first turns per command are stage2_lessons' command rows
    while want > 0 and any(len(v) > i for v in groups.values()):
        for g in sorted(groups):
            if want <= 0: break
            if len(groups[g]) > i:
                t, sy = groups[g][i]; want -= 1
                rows.append({"kind": "skill:nocall", "sample": "skill_" + t["sample"].replace("cmd_", "", 1), "src": "skill_calls", "messages": [
                    {"role": "system", "content": sy.split("\n# Skill: ")[0] + idx}, {"role": "user", "content": t["prompt"]}, {"role": "assistant", "content": t["answer"]}]})
        i += 1
    return rows


def main(argv):
    opts = {}; pos = []; i = 0
    while i < len(argv):
        if argv[i] in ("--call", "--continue", "--nocall", "--skip"): opts[argv[i][2:]] = int(argv[i + 1]); i += 2
        else: pos.append(argv[i]); i += 1
    n = {"call": opts.get("call", 100), "continue": opts.get("continue", 100), "nocall": opts.get("nocall", 100), "skip": opts.get("skip", 0)}
    rows = build(pos[0], pos[1:-1], n)
    with open(pos[-1], "w", encoding="utf-8") as fh:
        for r in rows: fh.write(json.dumps(r, ensure_ascii=False) + "\n")
    st = {"rows": len(rows), "by_kind": dict(collections.Counter(r["kind"] for r in rows)), "samples": len({r["sample"] for r in rows})}
    json.dump(st, open(pos[-1] + ".stats.json", "w"), indent=1); print(json.dumps(st)); return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

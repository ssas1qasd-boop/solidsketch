#!/usr/bin/env python3
"""AI plan (owner 2026-12-04): the user guide (docs/guide/SolidSketch_User_Guide_small.pdf) as small skill sections, one per
tool and one per worked example, each with its UI steps and the Gemma tool call that does the same. Only the section a
request names is loaded (skill triggers = the section's words). Writes app/src/debug/assets/ai/skills/guide-*/SKILL.md
(old guide-* folders are replaced) and prints a table. Needs pdftotext (poppler). Safe to run again.
Usage: python3 tools/guide/split_guide.py [pdf] [skills_dir]"""
import os, re, shutil, subprocess, sys, tempfile

PDF = sys.argv[1] if len(sys.argv) > 1 else "docs/guide/SolidSketch_User_Guide_small.pdf"
OUT = sys.argv[2] if len(sys.argv) > 2 else "app/src/debug/assets/ai/skills"
CHAPTERS = [(4, 1, "the native app"), (54, 2, "Sky mode"), (79, 3, "AI assistant"), (107, 4, "from a drawing to a part")]
# the guide section -> Gemma's tool line that does the same (docs/ai/TOOLS.md); sections with no tool have none
TOOL = {
    "Line": '{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[0,0,40,0],[40,0,40,20],[40,20,0,20],[0,20,0,0]],"circles":[],"arcs":[],"from":0,"to":10,"op":"new"}',
    "Polyline": '{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[0,0,40,0],[40,0,40,10],[40,10,10,30],[10,30,0,30],[0,30,0,0]],"circles":[],"arcs":[],"from":0,"to":8,"op":"new"}',
    "Rectangle": '{"tool":"createBlock","x0":0,"x1":60,"y0":0,"y1":40,"z0":0,"z1":10}',
    "Circle": '{"tool":"createCylinder","d":30,"h":12,"x":0,"y":0,"z":0}',
    "Arc": '{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[[-20,0,20,0]],"circles":[],"arcs":[[20,0,-20,0,0,0,180]],"from":0,"to":5,"op":"new"}',
    "Polygon": '{"tool":"createPrism","sides":6,"af":19,"h":8,"x":0,"y":0,"z":0}',
    "Square and hexagon": '{"tool":"createPrism","sides":6,"af":19,"h":8,"x":0,"y":0,"z":0}',
    "Extrude": '{"tool":"sketchExtrude","origin":[0,0,0],"u":[1,0,0],"v":[0,1,0],"lines":[],"circles":[[0,0,15]],"arcs":[],"from":0,"to":20,"op":"new"}',
    "Cut a hole": '{"tool":"hole","body":"PL1","d":8,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}',
    "Hole": '{"tool":"hole","body":"PL1","d":8,"axis":"z","x":0,"y":0,"z":0,"depth":0,"cbore":0,"cdepth":0}',
    "Revolve": '{"tool":"revolve","profile":[[0,0],[20,0],[20,10],[10,10],[10,40],[0,40]],"deg":360,"x":0,"y":0}',
    "Loft": '{"tool":"loft","sections":[[0,40],[30,20]],"x":0,"y":0,"smooth":false}',
    "Sweep": '{"tool":"sweep","d":8,"path":[[0,0,0],[0,0,40],[30,0,40]],"round":10}',
    "Helical (spring, thread)": '{"tool":"thread","body":"SH1","d":12,"pitch":1.75,"length":30,"from":"top","hand":"r"}',
    "Box": '{"tool":"createBox","w":40,"d":30,"h":20,"x":0,"y":0,"z":0}',
    "Union": '{"tool":"combine","op":"union","target":"B1","with":"B2"}',
    "Subtract": '{"tool":"combine","op":"subtract","target":"B1","with":"B2"}',
    "Intersect": '{"tool":"combine","op":"intersect","target":"B1","with":"B2"}',
    "Move / Rotate": '{"tool":"move","body":"B1","dx":10,"dy":0,"dz":0}',
    "Move": '{"tool":"move","body":"B1","dx":10,"dy":0,"dz":0}',
    "Mirror": '{"tool":"mirror","body":"B1","plane":"x","at":0}',
    "Pattern": '{"tool":"linearPattern","body":"B1","n":4,"dx":20,"dy":0,"dz":0}',
    "Array": '{"tool":"linearPattern","body":"B1","n":4,"dx":20,"dy":0,"dz":0}',
    "Polar array": '{"tool":"circularPattern","body":"B1","n":6,"x":0,"y":0,"deg":360}',
    "Fillet": '{"tool":"fillet","body":"B1","r":3,"edges":"top"}',
    "Round": '{"tool":"fillet","body":"B1","r":3,"edges":"top"}',
    "Chamfer": '{"tool":"chamfer","body":"B1","c":1,"edges":"top","deg":45}',
    "Shell": '{"tool":"shell","body":"B1","t":2}',
    "Delete": '{"tool":"delete","body":"B1"}',
    # the worked example of chapter 4 (bolt and nut M12 x 80)
    "B · By hand: the 10 steps": '{"tool":"hexBolt","d":12,"pitch":1.75,"L":80,"b":30,"s":18,"k":7.5,"endChamfer":1,"headChamfer":30,"x":0,"y":0,"z":0}',
    "C · The AI assistant builds it from the PDF": '{"tool":"hexNut","d":12,"pitch":1.75,"s":18,"m":10.8,"hole":10.1,"chamfer":30,"x":0,"y":0,"z":40}',
}
CRANK = {"9. Project: a crankshaft in 27 steps", "The drawing CS-4L60", "The check"}
STOP = set("a an the and or of to in on from by with your its it is as at for how what does do can where why which works work".split())


def pages(pdf):
    with tempfile.TemporaryDirectory() as d:
        subprocess.run(["pdftotext", "-layout", pdf, os.path.join(d, "g.txt")], check=True)
        return open(os.path.join(d, "g.txt"), encoding="utf-8").read().split("\f")


def toc(pg):
    """Every entry of the two-column contents pages: a title then dots or wide space then its page number (either column)."""
    out = []
    for p in pg[1:4]:
        for line in p.splitlines():
            for m in re.finditer(r'((?:[A-Z]|\d+\.)[^.\n]{2,70}?)\s*(?:\.{2,}\s*|\s{3,})(\d{1,3})(?=\s|$)', line):
                t = re.sub(r"\s+", " ", m.group(1).strip())
                if not t.startswith("Chapter") and t not in out: out.append(t)
    return out


# body headings that differ from their contents entry
ALIAS = {"Drawing BN-M12-01 · Sheet 1 · Title block and assembly": "A · The drawing (6 sheets)",
         "By hand: the 10 steps": "B · By hand: the 10 steps",
         "The AI assistant builds it from the PDF": "C · The AI assistant builds it from the PDF",
         "The two ways side by side": "The old way and the new way compared",
         "On your phone": "What is different on your phone",
         "Behind the scenes: the plan": "Behind the scenes: the plan and the split",
         "Behind the scenes: taking turns": "Behind the scenes: turns, Undo, cancel",
         "Behind the scenes: the number, the plan, the results": "Behind the scenes: number, plan, results"}


def chapter(page_no):
    c = CHAPTERS[0]
    for ch in CHAPTERS:
        if page_no >= ch[0]: c = ch
    return c


def slug(s): return re.sub(r"[^a-z0-9]+", "-", s.lower()).strip("-")[:40]


def main():
    pg = pages(PDF); titles = set(toc(pg)); secs = []; cur = None
    for i, p in enumerate(pg[3:], start=4):
        for line in p.splitlines():
            s = re.sub(r"\s+", " ", line.strip())
            if not s or s.startswith("SolidSketch · User Guide") or re.fullmatch(r"\d+", s): continue
            # chapter part headings ("2. Sketch"), not the numbered steps (they end with a full stop)
            if (re.fullmatch(r"\d+\. [A-Z][\w &/,:-]{0,40}", s) or re.fullmatch(r"(Chapter \d.*|Contents.*)", s)) and s not in titles: continue
            s = ALIAS.get(s, s)
            m = re.fullmatch(r"(\d{2}) / 27 (.+)", s)   # the crankshaft project: one section per step (all 27 do not fit one)
            if m:
                cur = {"title": f"Crankshaft step {m.group(1)}: {m.group(2)}", "ch": chapter(i), "page": i, "lines": []}; secs.append(cur); continue
            if s in titles and not (cur and cur["title"] == s):
                cur = {"title": s, "ch": chapter(i), "page": i, "lines": []}; secs.append(cur); continue
            if cur: cur["lines"].append(s)
    for d in os.listdir(OUT):
        if d.startswith("guide-"): shutil.rmtree(os.path.join(OUT, d))
    rows = []; seen = set()
    for s in secs:
        body = "\n".join(s["lines"]).strip()
        if len(body) < (25 if s["title"].startswith("Crankshaft step") else 40): continue
        name = f"guide-c{s['ch'][1]}-{slug(s['title'])}"
        if name in seen: continue
        seen.add(name)
        words = [w for w in re.findall(r"[a-z0-9]+", s["title"].lower()) if w not in STOP and len(w) > 2]
        tool = TOOL.get(s["title"])
        if not words: words = [s["title"].lower()]   # "How it works": the whole title as one phrase
        # owner 2026-12-04: the crankshaft project is the CS-4L60 exam answer, excluded like crankshaft-example (never loaded for
        # a crankshaft request, never in the training data: AiSkills.trainable)
        crank = s["title"].startswith("Crankshaft step") or s["title"] in CRANK
        if s["title"].startswith("Crankshaft step"):
            n, t = re.match(r"Crankshaft step (\d+): (.+)", s["title"]).groups()
            words = [f"step {int(n)} {t.lower()}", f"step {n}"]   # never a bare tool word: "how do I mirror" loads the Mirror section
        words = [w for w in words if not re.search(r"crank|cs-4l60", w)] or [s["title"].lower()]
        trig = words + ([re.search(r'"tool":"(\w+)"', tool).group(1).lower()] if tool else [])
        text = (f"---\nname: {name}\ndescription: User guide, chapter {s['ch'][1]} ({s['ch'][2]}), page {s['page']}: {s['title']}\n"
                f"version: 1\nload: match\ntriggers: {', '.join(dict.fromkeys(trig))}\n"
                + ("exclude: crank, crankshaft, كرنك, CS-4L60\n" if crank else "") + f"---\n\n# {s['title']}\n{body[:1300]}\n")
        if tool: text += f"\nGemma's tool for this (docs/ai/TOOLS.md), one line:\n{tool}\n"
        os.makedirs(os.path.join(OUT, name), exist_ok=True)
        open(os.path.join(OUT, name, "SKILL.md"), "w", encoding="utf-8").write(text)
        rows.append((name, s["title"], s["page"], len(text), "yes" if tool else ""))
    print("| Skill | Section | Page | Chars | Tool line |\n|---|---|---|---|---|")
    for r in rows: print("| %s | %s | %d | %d | %s |" % r)
    print(f"\n{len(rows)} sections, {sum(1 for r in rows if r[4])} with a tool line")


if __name__ == "__main__":
    main()

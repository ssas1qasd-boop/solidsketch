#!/usr/bin/env python3
"""Stage 5 (docs/ai/STAGE5.md, owner approved 2026-12-07): request specs for team mode, for the frozen test sets AND the
training rows, from one catalog so the two can be kept apart.

A spec = one user request with its gold tool calls and the code checks the app's reviewer makes:
  {"id", "split": "train" | "test", "source", "lang": "en" | "ar", "family", "request", "steps": [{"text", "calls": [...],
   "size": [x, y, z] | null}], "params": {...}, ...}
Gold calls are the app's tool lines (AiCommands grammar); "$1", "$2" = the body the first / second call of that step made
(the row builder, AiTeamRowsTest, puts in the names the app gives).

Train and test never share a size: test sizes come from TEST_GRID (odd fives: 45, 55, ...), train sizes from TRAIN_GRID
(multiples of ten and other values), and the stage 5 mix's near-duplicate gate checks again (0 overlaps or the build fails).
Usage: specs.py test <out_dir>     the frozen team (120) and worker (200) sets + manifest
       specs.py train <out.jsonl> [--n N] [--seed S]   training specs for AiTeamRowsTest
       specs.py train-s6 <out.jsonl> [--seed S]      stage 6 role specs (the 1000-run error kinds)"""
import hashlib, json, os, random, re, sys

TEST_GRID = [45, 55, 65, 75, 85, 95, 105, 115]          # frozen test sizes (mm)
TRAIN_GRID = [30, 40, 50, 60, 70, 80, 90, 100, 110, 120, 36, 48, 64, 72, 96]
HOLE_D = {"train": [4, 5, 6, 8, 10, 12], "test": [7, 9, 11]}
THICK = {"train": [6, 8, 10, 12, 15, 20], "test": [7, 9, 13]}
COUNT = {"train": [3, 4, 6, 8], "test": [5, 7]}


def f(v):
    return str(int(v)) if float(v) == int(v) else ("%.1f" % v)


def j(tool, **kw):
    """A tool line with the keys in the grammar's order (AiCommands.TOOL_LINES)."""
    o = {"tool": tool}; o.update(kw)
    return json.dumps(o, separators=(",", ":"), ensure_ascii=False)


def pick(rnd, split, table):
    return rnd.choice(table[split])


def size_pair(rnd, split, big=True):
    g = TEST_GRID if split == "test" else TRAIN_GRID
    return rnd.choice(g)


# ---- part families: request words (EN, Egyptian Arabic), gold calls, the size the reviewer checks ----
def flange(rnd, split, lang):
    D = size_pair(rnd, split); T = pick(rnd, split, THICK); n = pick(rnd, split, COUNT); d = pick(rnd, split, HOLE_D)
    pcd = D - 2 * max(d, 6) - (10 if D >= 60 else 4)
    if pcd <= d: pcd = D * 0.6
    pcd = round(pcd)
    en = rnd.choice([f"make a flange {f(D)} mm diameter {f(T)} mm thick with {n} holes of {f(d)} mm on a {f(pcd)} mm circle",
                     f"a round flange, diameter {f(D)}, thickness {f(T)}, {n} holes d {f(d)} on a {f(pcd)} mm bolt circle",
                     f"create a disc {f(D)} mm diameter {f(T)} mm thick and drill {n} holes of {f(d)} mm on a {f(pcd)} mm circle"])
    ar = rnd.choice([f"اعمل فلانشة قطرها {f(D)} مم وسمكها {f(T)} مم فيها {n} خروم قطر {f(d)} مم على دايرة {f(pcd)} مم",
                     f"عايز فلانشة قطر {f(D)} وسمك {f(T)} وفيها {n} خروم قطر {f(d)} على دايرة {f(pcd)}",
                     f"ارسم قرص قطره {f(D)} مم وسمكه {f(T)} مم واخرم فيه {n} خروم قطر {f(d)} على دايرة {f(pcd)} مم"])
    calls = [j("createCylinder", d=D, h=T, x=0, y=0, z=0),
             j("holeCircle", body="$1", n=n, d=d, pcd=pcd, x=0, y=0, angle=0, depth=0)]
    return (en if lang == "en" else ar), calls, [D, D, T], dict(D=D, T=T, n=n, d=d, pcd=pcd)


def bushing(rnd, split, lang):
    OD = size_pair(rnd, split); H = pick(rnd, split, THICK) * 2; ID = max(4, OD // 2)
    en = rnd.choice([f"make a bushing {f(OD)} mm outside diameter, {f(ID)} mm hole, {f(H)} mm high",
                     f"a tube {f(OD)} mm diameter {f(H)} mm high with a {f(ID)} mm bore through it"])
    ar = rnd.choice([f"اعمل جلبة قطرها الخارجي {f(OD)} مم وفيها خرم {f(ID)} مم وارتفاعها {f(H)} مم",
                     f"ماسورة قطرها {f(OD)} وارتفاعها {f(H)} وفيها خرم قطره {f(ID)} من أولها لآخرها"])
    calls = [j("createCylinder", d=OD, h=H, x=0, y=0, z=0),
             j("hole", body="$1", d=ID, axis="z", x=0, y=0, z=0, depth=0, cbore=0, cdepth=0)]
    return (en if lang == "en" else ar), calls, [OD, OD, H], dict(OD=OD, ID=ID, H=H)


def plate(rnd, split, lang):
    W = size_pair(rnd, split) + 40; L = size_pair(rnd, split); T = pick(rnd, split, THICK); d = pick(rnd, split, HOLE_D)
    e = max(d, 8)
    en = rnd.choice([f"a plate {f(W)} x {f(L)} x {f(T)} mm with a {f(d)} mm hole in each corner, {f(e)} mm from the edges",
                     f"make a base plate {f(W)} by {f(L)}, {f(T)} thick, 4 corner holes d {f(d)} at {f(e)} mm from the sides"])
    ar = rnd.choice([f"اعمل لوح {f(W)} في {f(L)} وسمكه {f(T)} مم وفي كل ركن خرم قطر {f(d)} على بعد {f(e)} مم من الحرف",
                     f"لوح قاعدة {f(W)}×{f(L)} سمك {f(T)} وفيه ٤ خروم في الأركان قطر {f(d)} بعيد {f(e)} مم عن الجوانب"])
    hx, hy = W / 2 - e, L / 2 - e
    calls = [j("createBox", w=W, d=L, h=T, x=0, y=0, z=0)] + [
        j("hole", body="$1", d=d, axis="z", x=sx * hx, y=sy * hy, z=0, depth=0, cbore=0, cdepth=0) for sx in (-1, 1) for sy in (-1, 1)]
    return (en if lang == "en" else ar), calls, [W, L, T], dict(W=W, L=L, T=T, d=d, e=e)


def shaft(rnd, split, lang):
    D1 = size_pair(rnd, split); D2 = max(10, D1 // 2); L1 = pick(rnd, split, THICK) * 3; L2 = pick(rnd, split, THICK) * 4
    en = rnd.choice([f"a stepped shaft: {f(D1)} mm diameter for {f(L1)} mm with {f(D2)} mm diameter for {f(L2)} mm on top",
                     f"make a shaft with two steps, d {f(D1)} length {f(L1)} and d {f(D2)} length {f(L2)} above it"])
    ar = rnd.choice([f"اعمل عمود بدرجتين: قطر {f(D1)} مم بطول {f(L1)} مم وفوقه قطر {f(D2)} مم بطول {f(L2)} مم",
                     f"عمود قطره {f(D1)} وطوله {f(L1)} وفوقه جزء قطره {f(D2)} وطوله {f(L2)}"])
    calls = [j("createCylinder", d=D1, h=L1, x=0, y=0, z=0), j("createCylinder", d=D2, h=L2, x=0, y=0, z=L1),
             j("combine", op="union", target="$1", **{"with": "$2"})]
    return (en if lang == "en" else ar), calls, [D1, D1, L1 + L2], dict(D1=D1, L1=L1, D2=D2, L2=L2)


def bracket(rnd, split, lang):
    W = size_pair(rnd, split); D = size_pair(rnd, split); H = size_pair(rnd, split); T = pick(rnd, split, THICK)
    en = rnd.choice([f"an L bracket {f(W)} mm long, {f(D)} mm wide, {f(H)} mm high, {f(T)} mm thick",
                     f"make an angle bracket: base {f(W)} x {f(D)}, upright {f(H)} high, all {f(T)} mm thick"])
    ar = rnd.choice([f"اعمل زاوية على شكل L طولها {f(W)} مم وعرضها {f(D)} مم وارتفاعها {f(H)} مم وسمكها {f(T)} مم",
                     f"كتيفة L: القاعدة {f(W)} في {f(D)} والجزء الواقف ارتفاعه {f(H)} والسمك {f(T)} مم"])
    calls = [j("createBlock", x0=0, x1=W, y0=0, y1=D, z0=0, z1=T), j("createBlock", x0=0, x1=T, y0=0, y1=D, z0=0, z1=H),
             j("combine", op="union", target="$1", **{"with": "$2"})]
    return (en if lang == "en" else ar), calls, [W, D, H], dict(W=W, D=D, H=H, T=T)


FAMILIES = {"flange": flange, "bushing": bushing, "plate": plate, "shaft": shaft, "bracket": bracket}

THEN = {"en": ", then ", "ar": "، وبعدين "}
COPY = {"en": ["copy it once", "copy it twice", "copy it 3 times"], "ar": ["انسخها مرة واحدة", "انسخها مرتين", "انسخها 3 مرات"]}
TOGETHER = {"en": [" and a copy of it next to it", " and two more like it beside it"],
            "ar": [" ونسخة منها جنبها", " واتنين زيها جنبها"]}
PREFIX = {"en": "team: ", "ar": "فريق: "}


def part(rnd, split, lang, family=None):
    fam = family or rnd.choice(sorted(FAMILIES))
    text, calls, size, params = FAMILIES[fam](rnd, split, lang)
    return fam, {"text": text, "calls": calls, "size": size}, params


def sid(*parts):
    return hashlib.sha1("|".join(map(str, parts)).encode()).hexdigest()[:10]


def numbers(text):
    return re.findall(r"(?<![\d.])\d+(?:\.\d+)?(?![\d.])", text)


def team_spec(rnd, split, kind, lang, i):
    """One team request of [kind]: part | then | planner | retry | skill."""
    if kind == "skill":   # a saved flange skill run again with another hole count (its own number in the text)
        while True:
            fam, st, params = part(rnd, split, lang, "flange")
            if numbers(st["text"]).count(str(params["n"])) == 1: break
    elif kind == "retry":   # the reviewer's size reason needs a size the app checks: a round part
        fam, st, params = part(rnd, split, lang, "flange")
    else:
        fam, st, params = part(rnd, split, lang)
    steps = [st]; req = st["text"]; extra = {}
    if kind == "then":
        c = rnd.randrange(3)
        steps.append({"text": COPY[lang][c], "calls": [], "copy": c + 1, "size": None})
        req = st["text"] + THEN[lang] + COPY[lang][c]
    elif kind == "planner":
        t = rnd.randrange(2)
        req = st["text"] + TOGETHER[lang][t]
        steps.append({"text": COPY[lang][0 if t == 0 else 1], "calls": [], "copy": 1 if t == 0 else 2, "size": None})
    elif kind == "retry":
        # the worker's try 2: the reviewer's reason about a wrong size is in the first message
        wrong = list(st["size"]); wrong[2] = wrong[2] * 3 + 8
        extra["reason"] = f"the part is {' x '.join(f(v) for v in wrong)} mm; the step asks for {' x '.join(f(v) for v in st['size'])} mm (X x Y x Z)"
    elif kind == "skill":
        n = params["n"]; others = set(numbers(st["text"]))
        n2 = next(v for v in rnd.sample(COUNT[split] + [2, 10, 12], len(COUNT[split]) + 3) if v != n and str(v) not in others)
        text2 = re.sub(rf"(?<![\d.]){n}(?![\d.])", str(n2), st["text"], count=1)
        calls2 = [c.replace(f'"n":{n},', f'"n":{n2},') for c in st["calls"]]
        extra["skill"] = {"name": ("flange " if lang == "en" else "فلانشة ") + str(i), "saved": {"n": str(n)}, "run": {"n": str(n2)},
                          "run_steps": [{"text": text2, "calls": calls2, "size": st["size"]}]}
    return {"id": f"team-{split}-{kind}-{lang}-{i:03d}-{sid(split, kind, lang, i, req)}", "split": split, "kind": kind, "lang": lang,
            "family": fam, "request": PREFIX[lang] + req, "steps": steps, "params": params, **extra}


# ---- worker test (tool-language tasks for the small worker model): 10 commands x 20 ----
def worker_task(rnd, split, cmd, i):
    D = size_pair(rnd, split); T = pick(rnd, split, THICK); d = pick(rnd, split, HOLE_D); n = pick(rnd, split, COUNT)
    if cmd == "sketchExtrude":
        w, h = D, size_pair(rnd, split)
        ax, ay = -w / 2, -h / 2
        lines = [[ax, ay, -ax, ay], [-ax, ay, -ax, -ay], [-ax, -ay, ax, -ay], [ax, -ay, ax, ay]]
        task = f"Extrude a {f(w)} x {f(h)} rectangle centred on the origin on the XY plane from 0 to {f(T)} mm as a new body."
        call = j("sketchExtrude", origin=[0, 0, 0], u=[1, 0, 0], v=[0, 1, 0], lines=lines, circles=[], arcs=[], **{"from": 0, "to": T}, op="new")
    elif cmd == "linearPattern":
        task = f"Pattern Body 1 into {n} copies, {f(D)} mm apart along x, joined."
        call = j("linearPattern", body="Body 1", n=n, dx=D, dy=0, dz=0)
    elif cmd == "circularPattern":
        task = f"Pattern Body 1 into {n} copies round the z axis through x 0 y 0, full circle, joined."
        call = j("circularPattern", body="Body 1", n=n, x=0, y=0, deg=360)
    elif cmd == "loft":
        task = f"Loft a new body from a circle d {f(D)} at z 0 to a circle d {f(max(d, D // 2))} at z {f(T * 4)}, ruled, centred on x 0 y 0."
        call = j("loft", sections=[[0, D], [T * 4, max(d, D // 2)]], x=0, y=0, smooth=False)
    elif cmd == "fillet":
        task = f"Round the top edges of Body 1 with radius {f(max(1, d // 4))} mm."
        call = j("fillet", body="Body 1", r=max(1, d // 4), edges="top")
    elif cmd == "hole":
        task = f"Drill a through hole d {f(d)} mm along z into Body 1 at x {f(D // 4)} y 0."
        call = j("hole", body="Body 1", d=d, axis="z", x=D // 4, y=0, z=0, depth=0, cbore=0, cdepth=0)
    elif cmd == "holeCircle":
        task = f"Drill {n} through holes d {f(d)} on a {f(D)} mm circle round x 0 y 0 in Body 1, the first at 0 degrees."
        call = j("holeCircle", body="Body 1", n=n, d=d, pcd=D, x=0, y=0, angle=0, depth=0)
    elif cmd == "revolve":
        r = D / 2
        task = f"Revolve a new body: the closed outline r,z (0,0) ({f(r)},0) ({f(r)},{f(T)}) (0,{f(T)}) a full turn about the z axis through x 0 y 0."
        call = j("revolve", profile=[[0, 0], [r, 0], [r, T], [0, T]], deg=360, x=0, y=0)
    elif cmd == "sweep":
        task = f"Sweep a round section d {f(d)} along the path (0,0,0) ({f(D)},0,0) ({f(D)},{f(D)},0), corners rounded {f(d)} mm."
        call = j("sweep", d=d, path=[[0, 0, 0], [D, 0, 0], [D, D, 0]], round=d)
    else:  # combine
        op = rnd.choice(["union", "subtract", "intersect"])
        task = {"union": "Join Body 2 to Body 1.", "subtract": "Cut Body 2 out of Body 1.", "intersect": "Keep only the common part of Body 1 and Body 2."}[op]
        call = j("combine", op=op, target="Body 1", **{"with": "Body 2"})
    return {"id": f"worker-{split}-{cmd}-{i:03d}-{sid(split, cmd, i, task)}", "split": split, "command": cmd, "task": task, "gold": call}


WORKER_CMDS = ["sketchExtrude", "linearPattern", "circularPattern", "loft", "fillet", "hole", "holeCircle", "revolve", "sweep", "combine"]
TEAM_TEST = [("part", 40), ("then", 30), ("planner", 20), ("retry", 15), ("skill", 15)]


def team_test_set(seed=5005):
    rnd = random.Random(seed); out = []
    for kind, n in TEAM_TEST:
        for i in range(n):
            out.append(team_spec(rnd, "test", kind, "en" if len(out) % 2 == 0 else "ar", i))
    return out


def worker_test_set(seed=5006):
    rnd = random.Random(seed)
    return [worker_task(rnd, "test", c, i) for c in WORKER_CMDS for i in range(20)]


def train_specs(n, seed=5100):
    """Training specs: kinds in the approved shares (team_worker 450, team_retry 200, team_nudge 100, team_plan 250,
    team_skill 100; team_judge 150 comes from the same requests with a wrong result), EN : AR = 50 : 50."""
    rnd = random.Random(seed)
    share = [("part", 300), ("then", 150), ("retry", 200), ("nudge", 100), ("planner", 250), ("skill", 100), ("judge", 150)]
    tot = sum(s for _, s in share); out = []
    for kind, s in share:
        for i in range(max(1, round(n * s / tot))):
            k = "part" if kind in ("nudge", "judge") else kind
            sp = team_spec(rnd, "train", k, "en" if i % 2 == 0 else "ar", i)
            sp["kind"] = kind; sp["id"] = sp["id"].replace(f"-{k}-", f"-{kind}-", 1)
            out.append(sp)
    return out


def train_specs_s6(seed=6200):
    """Stage 6 role rows (stage6-kaggle-training-plan.md section 5, owner 2026-12-17): NEW requests for the error kinds of the
    1000-question run, in the plan's counts: judge 400 (a first try built too big -> ok=false with the sizes, then ok=true),
    retry 300 (the reviewer's size reason -> the corrected calls), worker 300 (part 200 + then 100: corner holes, L brackets,
    blocks), plan 150. Train grid sizes only (never a test size); another seed than stage 5's 5100."""
    rnd = random.Random(seed); out = []
    for kind, n in (("judge", 400), ("retry", 300), ("part", 200), ("then", 100), ("planner", 150)):
        for i in range(n):
            k = "part" if kind == "judge" else kind
            sp = team_spec(rnd, "train", k, "en" if i % 2 == 0 else "ar", i)
            sp["kind"] = kind; sp["id"] = "s6r-" + sp["id"].replace(f"-{k}-", f"-{kind}-", 1)
            out.append(sp)
    return out


def manifest(team, worker):
    def h(t): return hashlib.sha256(t.encode("utf-8")).hexdigest()
    return {"_note": "stage 5 frozen sets (docs/ai/STAGE5.md 5): never trained; the stage 5 mix refuses any row near them",
            "team": [{"id": s["id"], "request_sha256": h(s["request"])} for s in team],
            "worker": [{"id": w["id"], "task_sha256": h(w["task"])} for w in worker]}


def fixture(path):
    """The first step's text and size of every test spec and 400 training specs (the app's size check is tested on them)."""
    with open(path, "w", encoding="utf-8") as w:
        for sp in team_test_set() + train_specs(400):
            w.write(json.dumps({"text": sp["steps"][0]["text"], "size": sp["steps"][0]["size"], "family": sp["family"]}, ensure_ascii=False) + "\n")


def main(argv):
    if argv[:1] == ["fixture"]:
        fixture(argv[1]); return 0
    if argv[:1] == ["test"]:
        out = argv[1]; os.makedirs(out, exist_ok=True)
        team, worker = team_test_set(), worker_test_set()
        for name, rows in (("team_test.jsonl", team), ("worker_test.jsonl", worker)):
            with open(os.path.join(out, name), "w", encoding="utf-8") as w:
                for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")
        json.dump(manifest(team, worker), open(os.path.join(out, "stage5_manifest.json"), "w"), indent=1)
        print(f"team test {len(team)}, worker test {len(worker)} -> {out}")
    elif argv[:1] == ["train"]:
        n = int(argv[argv.index("--n") + 1]) if "--n" in argv else 1250
        seed = int(argv[argv.index("--seed") + 1]) if "--seed" in argv else 5100
        rows = train_specs(n, seed)
        with open(argv[1], "w", encoding="utf-8") as w:
            for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")
        print(f"{len(rows)} training specs -> {argv[1]}")
    elif argv[:1] == ["train-s6"]:
        rows = train_specs_s6(int(argv[argv.index("--seed") + 1]) if "--seed" in argv else 6200)
        with open(argv[1], "w", encoding="utf-8") as w:
            for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")
        print(f"{len(rows)} stage 6 role specs -> {argv[1]}", {k: sum(1 for r in rows if r["kind"] == k) for k in ("judge", "retry", "part", "then", "planner")})
    else:
        print(__doc__); return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

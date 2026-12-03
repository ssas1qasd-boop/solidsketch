"""Quality test of Qwen3-VL-4B-Instruct with SolidSketch's own AI prompts (ai-agents 330352b), on a CPU runner.
Not a speed test. Starts llama-server, runs the cases, prints every model answer and a verdict table."""
import base64, io, json, math, os, re, subprocess, sys, time, urllib.request

SERVER, MODEL, MMPROJ = sys.argv[1], sys.argv[2], sys.argv[3]
MIN_MM, MAX_MM = 0.1, 10000.0
TOOLS = [("createBox", "w, d, h (mm), x, y, z (optional, base centre)", "a new box w wide (X), d deep (Y), h high (Z)"),
         ("createCylinder", "d, h (mm), x, y, z (optional, base centre)", "a new upright cylinder of diameter d and height h"),
         ("createSphere", "d (mm), x, y, z (optional, centre)", "a new sphere of diameter d"),
         ("move", "body, dx, dy, dz (mm)", "moves a body"),
         ("rotate", "body, axis (x|y|z), deg", "turns a body about its own centre"),
         ("combine", "op (union|subtract|intersect), target, with", "target op with; the result keeps the target's name, the \"with\" body is used up"),
         ("shell", "body, t (mm)", "hollows a body to wall thickness t (closed)"),
         ("delete", "body", "removes a body"),
         ("listBodies", "", "the bodies with their sizes")]
SYSTEM = ("You are the assistant of SolidSketch, a CAD app. Units are millimetres; Z is up; the ground is z = 0.\n"
          "Work in steps. Each answer is exactly ONE line of JSON and nothing else:\n"
          "- a tool call: {\"tool\":\"<name>\", <arguments>}\n"
          "- when the task is done: {\"answer\":\"<short reply to the user>\"}\n"
          "- when the tools cannot do the task: {\"cannot\":\"<why, in one short sentence>\"} (never pretend it is done)\n"
          "After each tool call you get \"Result: ...\" (new bodies are named there, e.g. \"Box 3\") or \"Tool error: ...\" (fix the call).\n"
          "Tools:\n" + "".join(f"- {n}({a}): {w}\n" for n, a, w in TOOLS) +
          f"Bodies are named as listBodies shows them; \"last\" means the newest body. Sizes {MIN_MM} to {MAX_MM} mm.")


def plan_prompt(request, bodies, n):
    s = ("You split a CAD request of SolidSketch into independent tasks, one per agent (at most 4).\n"
         "Each task works on ONE target: an existing body, or an empty region where it makes new bodies. Different tasks "
         "must have different targets that do not overlap, so the agents can work at the same time.\n"
         "Answer with exactly ONE line of JSON and nothing else:\n"
         "{\"tasks\":[{\"title\":\"<3 to 6 words>\",\"task\":\"<the full instruction for this agent>\","
         "\"tools\":[\"<tool>\",...],\"target\":{\"body\":\"<body name>\"} or {\"region\":[x,y,z,size]}}]}\n"
         "Tools: " + ", ".join(t[0] for t in TOOLS) + ".\n"
         "Units mm, Z up, ground z = 0. Bodies now: " + bodies + "\n")
    if n: s += f"The user asks for {n} agents: make exactly {n} tasks (at most 4).\n"
    s += "The user wrote in English: write each title and task in English; keep the JSON keys and tool names in English.\n"
    return s + "Request: " + request


CALL_SCHEMA = {"type": "object", "oneOf": [
    {"type": "object", "properties": {"tool": {"type": "string", "enum": [t[0] for t in TOOLS]},
                                      "w": {"type": "number"}, "d": {"type": "number"}, "h": {"type": "number"},
                                      "x": {"type": "number"}, "y": {"type": "number"}, "z": {"type": "number"},
                                      "dx": {"type": "number"}, "dy": {"type": "number"}, "dz": {"type": "number"},
                                      "deg": {"type": "number"}, "t": {"type": "number"},
                                      "axis": {"type": "string", "enum": ["x", "y", "z"]},
                                      "op": {"type": "string", "enum": ["union", "subtract", "intersect"]},
                                      "body": {"type": "string"}, "target": {"type": "string"}, "with": {"type": "string"}},
     "required": ["tool"], "additionalProperties": False},
    {"type": "object", "properties": {"answer": {"type": "string"}}, "required": ["answer"], "additionalProperties": False},
    {"type": "object", "properties": {"cannot": {"type": "string"}}, "required": ["cannot"], "additionalProperties": False}]}


def chat(messages, schema=None, max_tokens=400):
    body = {"messages": messages, "temperature": 0, "max_tokens": max_tokens}
    if schema: body["response_format"] = {"type": "json_schema", "json_schema": {"name": "call", "schema": schema}}
    req = urllib.request.Request("http://127.0.0.1:8080/v1/chat/completions", json.dumps(body).encode(),
                                 {"Content-Type": "application/json"})
    t = time.time()
    r = json.load(urllib.request.urlopen(req, timeout=900))
    return r["choices"][0]["message"]["content"] or "", time.time() - t


class World:
    def __init__(self, bodies=()):
        self.b, self.n = {}, 0
        for name, kind, dims, pos in bodies:
            self.b[name] = dict(kind=kind, dims=dims, pos=pos, rot=[]); self.n = max(self.n, int(name.split()[-1]))

    def new(self, kind, dims, pos):
        self.n += 1; name = f"{kind} {self.n}"; self.b[name] = dict(kind=kind, dims=dims, pos=pos, rot=[]); return name

    def find(self, s):
        if s == "last" and self.b: return list(self.b)[-1]
        return s if s in self.b else None

    def listing(self):
        return "; ".join(f"{k}: {v['kind']} {v['dims']} at {v['pos']}" + (f" rotated {v['rot']}" if v['rot'] else "")
                         for k, v in self.b.items()) or "(no bodies yet)"

    def run(self, c):
        g = lambda k, d=None: c.get(k, d)
        num = lambda k, d=0.0: float(g(k, d))
        t = c["tool"]
        size = lambda *v: all(MIN_MM <= x <= MAX_MM for x in v)
        if t == "createBox":
            w, d, h = num("w", -1), num("d", -1), num("h", -1)
            if not size(w, d, h): return "Tool error: w, d, h must be sizes in mm"
            return "Result: created \"" + self.new("Box", dict(w=w, d=d, h=h), [num("x"), num("y"), num("z")]) + "\""
        if t == "createCylinder":
            d, h = num("d", -1), num("h", -1)
            if not size(d, h): return "Tool error: d, h must be sizes in mm"
            return "Result: created \"" + self.new("Cylinder", dict(d=d, h=h), [num("x"), num("y"), num("z")]) + "\""
        if t == "createSphere":
            d = num("d", -1)
            if not size(d): return "Tool error: d must be a size in mm"
            return "Result: created \"" + self.new("Sphere", dict(d=d), [num("x"), num("y"), num("z")]) + "\""
        if t == "listBodies": return "Result: " + self.listing()
        name = self.find(str(g("body", g("target", ""))))
        if not name: return "Tool error: no body named " + json.dumps(g("body", g("target")))
        if t == "move":
            p = self.b[name]["pos"]; self.b[name]["pos"] = [p[0] + num("dx"), p[1] + num("dy"), p[2] + num("dz")]
            return f"Result: moved \"{name}\""
        if t == "rotate":
            self.b[name]["rot"].append((g("axis"), num("deg"))); return f"Result: turned \"{name}\""
        if t == "combine":
            w = self.find(str(g("with", "")))
            if not w: return "Tool error: no body named " + json.dumps(g("with"))
            self.b.pop(w); self.b[name]["kind"] = "Solid"; return f"Result: \"{name}\" {g('op')} \"{w}\""
        if t == "shell": self.b[name]["shell"] = num("t"); return f"Result: shelled \"{name}\""
        if t == "delete": self.b.pop(name); return f"Result: deleted \"{name}\""
        return "Tool error: unknown tool"


def parse(ans):
    s = ans.strip()
    m = re.search(r"\{.*\}", s, re.S)
    if not m: return None, "no JSON"
    try: j = json.loads(m.group(0))
    except Exception as e: return None, "bad JSON"
    exact = (s == m.group(0).strip() and "\n" not in s)
    return j, ("ok" if exact else "extra text around the JSON")


def agent(task, world, image=None, schema=None, max_turns=30):
    msgs = [{"role": "system", "content": SYSTEM}]
    msgs.append({"role": "user", "content": [{"type": "text", "text": task},
                                              {"type": "image_url", "image_url": {"url": image}}] if image else task})
    log, fmt_errors, calls, t_all, final = [], 0, 0, 0.0, None
    for _ in range(max_turns):
        ans, dt = chat(msgs, schema); t_all += dt
        log.append(("model", ans.replace("\n", "\\n")[:400], round(dt, 1)))
        msgs.append({"role": "assistant", "content": ans})
        j, how = parse(ans)
        if how != "ok": fmt_errors += 1
        if j is None:
            fb = "Tool error: answer with exactly ONE line of JSON and nothing else"
        elif "answer" in j or "cannot" in j:
            final = j; break
        elif "tool" in j:
            calls += 1
            try: fb = world.run(j)
            except Exception as e: fb = f"Tool error: {e}"
        else:
            fb = "Tool error: use {\"tool\":...}, {\"answer\":...} or {\"cannot\":...}"
        log.append(("app", fb, 0)); msgs.append({"role": "user", "content": fb})
    return dict(log=log, fmt_errors=fmt_errors, calls=calls, secs=round(t_all, 1), final=final, world=world)


def drawing():
    from PIL import Image, ImageDraw, ImageFont
    im = Image.new("RGB", (900, 620), "white"); d = ImageDraw.Draw(im)
    f = None
    for fp in ("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", "C:/Windows/Fonts/arial.ttf"):
        try: f = ImageFont.truetype(fp, 26); break
        except Exception: pass
    f = f or ImageFont.load_default()
    x0, y0, x1, y1 = 150, 140, 750, 500                      # 120 x 72 mm at 5 px/mm
    d.rectangle([x0, y0, x1, y1], outline="black", width=4)
    for cx in (x0 + 100, x1 - 100):                          # holes 20 mm from the ends, centred, d 12 mm
        d.ellipse([cx - 30, (y0 + y1) / 2 - 30, cx + 30, (y0 + y1) / 2 + 30], outline="black", width=4)
    d.line([x0, 100, x1, 100], fill="black", width=2); d.text(((x0 + x1) / 2 - 30, 65), "120", fill="black", font=f)
    d.line([800, y0, 800, y1], fill="black", width=2); d.text((812, (y0 + y1) / 2 - 15), "72", fill="black", font=f)
    d.text((x0 + 60, (y0 + y1) / 2 + 45), "2x Ø12", fill="black", font=f)
    d.line([x0, 540, x0 + 100, 540], fill="black", width=2); d.text((x0 + 30, 548), "20", fill="black", font=f)
    d.text((40, 580), "PLATE, THICKNESS 10", fill="black", font=f)
    b = io.BytesIO(); im.save(b, "PNG"); im.save("drawing.png")
    return "data:image/png;base64," + base64.b64encode(b.getvalue()).decode()


CRANK = ("journals: three cylinders d 50 h 40 at x -100, 0 and 100, y 0, z 40, then rotate each about y by 90; webs: four "
         "boxes w 20 d 60 h 100 at x -70, -30, 30 and 70, y 0, z 30; pins: two cylinders d 40 h 20 at x -50 and 50, y 0, "
         "z 90, then rotate each about y by 90")


def check_crank(w):
    cyl = [v for v in w.b.values() if v["kind"] == "Cylinder"]
    box = [v for v in w.b.values() if v["kind"] == "Box"]
    j = sorted(v["pos"][0] for v in cyl if abs(v["dims"]["d"] - 50) < .01 and abs(v["dims"]["h"] - 40) < .01 and v["rot"])
    p = sorted(v["pos"][0] for v in cyl if abs(v["dims"]["d"] - 40) < .01 and abs(v["dims"]["h"] - 20) < .01 and v["rot"])
    wb = sorted(v["pos"][0] for v in box if (v["dims"]["w"], v["dims"]["d"], v["dims"]["h"]) == (20, 60, 100))
    ok = j == [-100, 0, 100] and p == [-50, 50] and wb == [-70, -30, 30, 70]
    return ok, f"journals at {j}, pins at {p}, webs at {wb} (want [-100,0,100], [-50,50], [-70,-30,30,70]); {len(w.b)} bodies"


def main():
    sys.stdout.reconfigure(encoding='utf-8')
    extra = os.environ.get("QWEN_ARGS", "").split()        # e.g. QWEN_ARGS="-ngl 99" on a PC with an NVIDIA card
    srv = subprocess.Popen([SERVER, "-m", MODEL, "--mmproj", MMPROJ, "-c", "16384", "--jinja", "--port", "8080",
                            "-t", str(os.cpu_count())] + extra, stdout=open("server.log", "w"), stderr=subprocess.STDOUT)
    for _ in range(300):
        try:
            urllib.request.urlopen("http://127.0.0.1:8080/health", timeout=5).read(); break
        except Exception: time.sleep(2)
    rows = []

    def show(name, r, ok, why):
        print(f"\n===== {name} =====")
        for who, txt, dt in r["log"]: print(f"[{who}{' %ss' % dt if dt else ''}] {txt}")
        print(f"FINAL: {r['final']}\nBODIES: {r['world'].listing()}\nVERDICT: {'PASS' if ok else 'FAIL'} - {why}; "
              f"format errors {r['fmt_errors']}, tool calls {r['calls']}, model time {r['secs']} s")
        rows.append((name, "PASS" if ok else "FAIL", r["fmt_errors"], r["calls"], r["secs"], why[:110]))

    # 1-2: the planner, with the app's exact prompt ("Bodies now: none") and with a clearer one
    req = "3 agents: " + CRANK
    for label, bodies in (("plan, app prompt (Bodies now: none)", "none"), ("plan, clearer prompt", "(no bodies yet)")):
        ans, dt = chat([{"role": "user", "content": plan_prompt(req, bodies, 3)}], max_tokens=900)
        j, how = parse(ans)
        tasks = (j or {}).get("tasks", [])
        names = {t[0] for t in TOOLS}
        tools_ok = all(set(t.get("tools", [])) <= names for t in tasks)
        none_t = sum(1 for t in tasks if str(t.get("target", {}).get("body", "")).lower() in ("none", "null", ""))
        ok = len(tasks) == 3 and tools_ok and how == "ok"
        print(f"\n===== {label} =====\n[model {dt:.1f}s] {ans}\nVERDICT: {'PASS' if ok else 'FAIL'} - {len(tasks)} tasks, "
              f"tools ok {tools_ok}, format {how}, targets with body none/empty: {none_t}")
        rows.append((label, "PASS" if ok else "FAIL", 0 if how == "ok" else 1, 0, round(dt, 1),
                     f"{len(tasks)} tasks, tools ok {tools_ok}, body-none targets {none_t}"))

    # 3-4: one agent does the whole crankshaft, free and with the JSON grammar
    for label, sch in (("crankshaft, one agent, free", None), ("crankshaft, one agent, grammar", CALL_SCHEMA)):
        r = agent(CRANK, World(), schema=sch, max_turns=40)
        ok, why = check_crank(r["world"]); show(label, r, ok, why)

    # 5: a question must not make bodies
    w = World([("Box 1", "Box", dict(w=40, d=40, h=40), [150, 180, 10])])
    r = agent("where is the cube?", w)
    ok = len(r["world"].b) == 1 and r["final"] is not None and "answer" in r["final"] and "150" in json.dumps(r["final"])
    show("question: where is the cube?", r, ok, f"bodies {len(r['world'].b)} (want 1), answer mentions x 150: {ok}")

    # 6: Arabic
    r = agent("اعمل كورة قطرها 30 عند x 10 و y 20 و z 15", World())
    s = [v for v in r["world"].b.values() if v["kind"] == "Sphere"]
    ok = len(s) == 1 and s[0]["dims"]["d"] == 30 and s[0]["pos"] == [10, 20, 15]
    show("Arabic: a sphere d 30 at 10, 20, 15", r, ok, f"spheres {[(v['dims'], v['pos']) for v in s]}")

    # 7: a picture of a drawing
    r = agent("Make this part from the drawing. Put it on the ground at the origin.", World(), image=drawing(), max_turns=20)
    bx = [v for v in r["world"].b.values() if v["kind"] in ("Box", "Solid")]
    holes = sum(1 for v in r["world"].b.values() if v["kind"] == "Cylinder")
    sub = any("subtract" in x[1] for x in r["log"] if x[0] == "app")
    dims = [v["dims"] for v in bx]
    ok = any(sorted([v.get("w", 0), v.get("d", 0), v.get("h", 0)]) == [10, 72, 120] for v in dims) and sub
    show("picture: plate 120 x 72 x 10 with 2 holes d 12", r, ok, f"plate dims {dims}, cylinders left {holes}, subtract used {sub}")

    print("\n\n===== SUMMARY (Qwen3-VL-4B-Instruct Q4_K_M, CPU, temperature 0) =====")
    print("| case | verdict | format errors | tool calls | model s | detail |\n|---|---|---|---|---|---|")
    for r in rows: print("| " + " | ".join(str(x) for x in r) + " |")
    srv.terminate()


main()

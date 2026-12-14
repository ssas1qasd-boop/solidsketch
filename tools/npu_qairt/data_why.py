#!/usr/bin/env python3
"""plan=qairt-why (owner 2026-12-14 10:53 "عاوز أعرف أسباب الغلط ايه و نصلحها"): what the training rows teach for the failure groups
of the 100-question QDC test: missing values, prism sides, cm units, "cannot" answers. Reads training files only, prints counts + examples.
usage: data_why.py <train.jsonl>..."""
import json, re, sys
from collections import Counter
AR = str.maketrans("٠١٢٣٤٥٦٧٨٩", "0123456789")


def split_old(c):
    if not c.startswith("You are"): return "", c
    i = c.find("\n\n"); return (c[:i], c[i + 2:]) if i > 0 else ("", c)


def nums(s): return [float(x) for x in re.findall(r"-?\d+(?:\.\d+)?", s.translate(AR))]


def walk(o):
    if isinstance(o, dict):
        for k, v in o.items():
            if isinstance(v, (int, float)) and not isinstance(v, bool): yield k, float(v)
            else: yield from walk(v)
    elif isinstance(o, list):
        for v in o: yield from walk(v)


for f in sys.argv[1:]:
    n = 0; tools = Counter(); cannot = []; sides = Counter(); prism_ex = []; cm = []; inv = Counter(); inv_ex = []; ask = []
    nocyl_h = []; poly = []
    for line in open(f, encoding="utf-8"):
        try: r = json.loads(line)
        except Exception: continue
        ms = r.get("messages") or []; u = next((m.get("content", "") for m in ms if m.get("role") == "user"), "")
        a = next((m.get("content", "") for m in ms if m.get("role") == "assistant"), "").strip()
        _, p = split_old(u); t = p.split("Task:", 1)[1].strip() if "Task:" in p else p.strip().splitlines()[-1] if p.strip() else ""
        n += 1; first = a.splitlines()[0] if a else ""
        try: j = json.loads(first)
        except Exception: j = None
        name = (j.get("tool") or j.get("name") or next(iter(j), "?")) if isinstance(j, dict) else "non-json"
        tools[name] += 1; tl = t.lower()
        if name == "cannot" or (isinstance(j, dict) and "cannot" in j): cannot.append((t[:90], first[:120]))
        if '"createPrism"' in first or name == "createPrism":
            s = re.search(r'"sides"\s*:\s*(\d+)', first); sides[s.group(1) if s else "?"] += 1
        if re.search(r"pentagon|triangle|triangular|heptagon|5[- ]sided|3[- ]sided|12[- ]sided|خماسي|مثلث|سباعي", tl): poly.append((t[:90], first[:120]))
        if re.search(r"\d\s*cm\b|سم|centimet", tl): cm.append((t[:90], first[:120]))
        if re.search(r"cylinder|cyl\b|اسطوان", tl) and not re.search(r"height|\bh\s*\d|\bh\b|tall|long|length|ارتفاع|طول", tl): nocyl_h.append((t[:90], first[:120]))
        if isinstance(j, dict) and name.startswith("create"):
            tn = set(nums(t)); bad = []
            for k, v in walk(j):
                if v == 0 or k in ("sides",): continue
                if not any(abs(v - x * m) < 1e-6 for x in tn for m in (1, 0.5, 2, 10, -1, -0.5)): bad.append(f"{k}={v:g}")
            if bad: inv[name] += 1; len(inv_ex) < 12 and inv_ex.append((t[:90], first[:120], bad))
        if isinstance(j, dict) and "answer" in j and re.search(r"cylinder|box|sphere|prism|cube|اسطوان|صندوق|كرة|مكعب", tl): ask.append((t[:90], first[:120]))
    print(f"\n===== {f}: {n} rows")
    print("first-answer kinds:", dict(tools.most_common(25)))
    print(f"createPrism sides used: {dict(sides)}")
    def show(title, xs, k=8):
        print(f"-- {title}: {len(xs)} rows")
        for x in xs[:k]: print("   ", x)
    show('"cannot" answers', cannot, 12)
    show("tasks naming a pentagon / triangle / heptagon / 12 sides", poly)
    show("tasks with cm", cm)
    show("cylinder tasks with no height word", nocyl_h)
    show('drawing tasks answered with {"answer"} (ask / no call)', ask)
    print(f"-- create calls with a value not in the task (not x1, x2, /2, x10): {sum(inv.values())} by tool {dict(inv)}")
    for x in inv_ex: print("   ", x)

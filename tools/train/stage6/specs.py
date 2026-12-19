#!/usr/bin/env python3
"""Stage 6 (owner approved 2026-12-17/18): gold specs for the base-model rows, recorded through the app's own code by
Stage6RowsTest.kt (rows.sh). One spec = one plain request (no agents) with the model's lines, in order:
  {"id", "kind", "task", "say": [line, ...], "w0": [index, ...], "scene": [[name, x0, y0, z0, x1, y1, z1], ...], "expect": "done"|"failed"}
"w0" = model lines kept in the conversation but not trained on (a wrong first try the app answers with "Tool error").
Sizes come from TRAIN values only (test sets use odd fives 45, 55, ...); leak_gate.py checks the requests again.
The context budget (8192 now, 12288 if the NPU build grows) is a recorder setting (-Ds6.ctx), not part of the specs.
Usage: specs.py <out.jsonl> [--seed S] [--scale K]"""
import json, math, random, sys

GRID = [30, 40, 50, 60, 70, 80, 90, 100, 110, 120, 36, 48, 64, 72, 96, 24, 32, 140, 160]
SMALL = [4, 5, 6, 8, 10, 12, 16, 20]
HOLE = [4, 5, 6, 8, 10, 12]
CORNERS = {"+x+y": ("right back", "اليمين ورا"), "+x-y": ("right front", "اليمين قدام"),
           "-x+y": ("left back", "الشمال ورا"), "-x-y": ("left front", "الشمال قدام")}


def f(v):
    v = round(v * 1e6) / 1e6
    return str(int(v)) if v == int(v) else ("%.3f" % v).rstrip("0").rstrip(".")


def j(tool, **kw):
    o = {"tool": tool}; o.update({k: (int(v) if isinstance(v, float) and v == int(v) else v) for k, v in kw.items()})
    return json.dumps(o, separators=(",", ":"), ensure_ascii=False)


def ans(text): return json.dumps({"answer": text}, ensure_ascii=False, separators=(",", ":"))
def cannot(text): return json.dumps({"cannot": text}, ensure_ascii=False, separators=(",", ":"))
def load(n): return json.dumps({"load_skill": n}, separators=(",", ":"))
def unload(n): return json.dumps({"unload_skill": n}, separators=(",", ":"))
def ar_digits(s): return "".join("٠١٢٣٤٥٦٧٨٩"[int(c)] if c.isdigit() else c for c in s)


class G:
    def __init__(self, seed):
        self.r = random.Random(seed); self.n = {}

    def spec(self, kind, task, say, w0=(), scene=(), expect="done"):
        self.n[kind] = self.n.get(kind, 0) + 1
        return {"id": "s6-%s-%04d" % (kind, self.n[kind]), "kind": kind, "task": task, "say": list(say), "w0": list(w0),
                "scene": [list(b) for b in scene], "expect": expect}

    def size(self, k=1): return self.r.sample(GRID, k) if k > 1 else self.r.choice(GRID)

    # ---- G1: a size is missing -> ask, in the app's words (AiAgent.notInRequest) ----
    def g1(self):
        r = self.r; ar = r.random() < .5; shape = r.choice(["box", "box", "cylinder", "cylinder", "sphere"])
        if shape == "box":
            a, b = self.size(2)
            en = r.choice([f"make a box {a} by {b} mm", f"box {a} x {b}", f"create a box {a} mm wide and {b} mm deep"])
            arq = r.choice([f"اعمل صندوق {a} في {b} مم", f"صندوق {a} × {b}", f"ارسم صندوق عرضه {a} وعمقه {b} مم"])
            q = ("What height should the box be?", "الصندوق: كام الارتفاع المطلوب؟")
        elif shape == "cylinder":
            a = self.size(); hasd = r.random() < .6
            if hasd:
                en = r.choice([f"make a cylinder with diameter {a} mm", f"cylinder d {a}", f"a round rod {a} mm diameter"])
                arq = r.choice([f"اعمل اسطوانة قطرها {a} مم", f"اسطوانة قطر {a}", f"ارسم عمود قطره {a} مم"])
                q = ("What height should the cylinder be?", "الأسطوانة: كام الارتفاع المطلوب؟")
                if "rod" in en or "عمود" in arq: pass
            else:
                en = r.choice([f"make a cylinder {a} mm high", f"cylinder height {a}"])
                arq = r.choice([f"اعمل اسطوانة ارتفاعها {a} مم", f"اسطوانة ارتفاع {a}"])
                q = ("What diameter should the cylinder be?", "الأسطوانة: كام القطر المطلوب؟")
        else:
            en = r.choice(["make a sphere", "add a ball", "create a sphere at the origin"])
            arq = r.choice(["اعمل كرة", "ضيف كرة", "ارسم كرة في نقطة الأصل"])
            q = ("What diameter should the sphere be?", "الكرة: كام القطر المطلوب؟")
        return self.spec("g1", arq if ar else en, [ans(q[1] if ar else q[0])])

    # ---- G2: prism sides 3/5/7/12 -> cannot; 4/6/8 -> build; no sides -> ask ----
    def g2(self):
        r = self.r; ar = r.random() < .5; af, h = self.size(2); u = r.random()
        if u < .6:
            n = r.choice([3, 5, 7, 9, 10, 12])
            en = r.choice([f"make a {n}-sided prism {af} mm across flats and {h} mm high", f"prism with {n} sides, af {af}, height {h}"] +
                          ([f"a pentagon prism {af} across flats {h} tall"] if n == 5 else []) + ([f"triangular prism {af} mm, height {h} mm"] if n == 3 else []))
            arq = r.choice([f"اعمل منشور {n} أضلاع عرضه بين الوجهين {af} مم وارتفاعه {h} مم", f"منشور {n} ضلع {af} مم ارتفاع {h}"])
            return self.spec("g2", arq if ar else en, [cannot("المنشور بيتعمل بـ 4 أو 6 أو 8 أضلاع بس" if ar else "createPrism makes 4, 6 or 8 sides only")], expect="failed")
        if u < .85:
            n, w, wa = r.choice([(6, "hexagonal", "سداسي"), (8, "octagonal", "ثماني"), (4, "square", "مربع"), (6, "6-sided", "6 أضلاع")])
            en = f"make a {w} prism {af} mm across flats, {h} mm high"; arq = f"اعمل منشور {wa} عرضه بين الوجهين {af} مم وارتفاعه {h} مم"
            return self.spec("g2", arq if ar else en, [j("createPrism", sides=n, af=af, h=h, x=0, y=0, z=0),
                ans(f"تم: منشور {n} أضلاع، العرض بين الوجهين {af} مم والارتفاع {h} مم." if ar else f"Done: a {n}-sided prism, {af} mm across flats, {h} mm high.")])
        en = f"make a prism {af} mm across flats and {h} mm high"; arq = f"اعمل منشور عرضه بين الوجهين {af} مم وارتفاعه {h} مم"
        return self.spec("g2", arq if ar else en, [ans("المنشور عدد أضلاعه كام: 4 ولا 6 ولا 8؟" if ar else "How many sides should the prism have: 4, 6 or 8?")])

    def done_box(self, ar, w, d, h):
        return ans(f"تم: صندوق {f(w)} × {f(d)} × {f(h)} مم." if ar else f"Done: a {f(w)} x {f(d)} x {f(h)} mm box.")

    def done_cyl(self, ar, d, h):
        return ans(f"تم: أسطوانة قطرها {f(d)} مم وارتفاعها {f(h)} مم." if ar else f"Done: a cylinder {f(d)} mm in diameter and {f(h)} mm high.")

    # ---- G3/G6/G9: units, Arabic digits, decimals (normTask turns them into mm; the model copies) ----
    def g3(self, kind):
        r = self.r; ar = r.random() < .5 or kind == "g6"
        if kind == "g9":
            if r.random() < .35:   # metres -> above 1000 mm -> ask first
                m = r.choice([1.5, 2, 3, 2.5, 4]); b, c = r.choice([[1, 0.5], [2, 1], [0.8, 0.6]])
                en = f"make a box {m} x {b} x {c} m"; arq = f"اعمل صندوق {m} × {b} × {c} متر"
                big = int(m * 1000)
                return self.spec("g9", arq if ar else en, [ans(f"ده {big} مم - متأكد؟" if ar else f"That is {big} mm - sure?")])
            ins = r.choice([1, 2, 3, 4, 0.5, 1.5]); hh = r.choice([1, 2, 0.5])
            d, h = ins * 25.4, hh * 25.4
            en = r.choice([f"cylinder {ins} inch diameter, {hh} inch high", f"make a rod {ins} inches across and {hh} inches long"])
            arq = f"اعمل اسطوانة قطرها {ins} بوصة وارتفاعها {hh} بوصة"
            return self.spec("g9", arq if ar else en, [j("createCylinder", d=round(d, 6), h=round(h, 6), x=0, y=0, z=0), self.done_cyl(ar, d, h)])
        if kind == "g6":
            w = r.choice([7.5, 12.5, 2.5, 15.5, 8.5, 22.5]); d, h = self.size(2)
            t = f"اعمل صندوق {ar_digits(str(w)).replace('.', '٫')} × {ar_digits(str(d))} × {ar_digits(str(h))} مم"
            return self.spec("g6", t, [j("createBox", w=w, d=d, h=h, x=0, y=0, z=0), self.done_box(True, w, d, h)])
        # g3: cm, Arabic digits, plain decimals
        u = r.random()
        if u < .4:
            a, b, c = r.choice([[4, 3, 2], [6, 4, 1.5], [10, 5, 2], [8, 8, 3], [12, 6, 4], [5, 2.5, 1]])
            en = r.choice([f"make a box {a} x {b} x {c} cm", f"box {a} cm by {b} cm by {c} cm"])
            arq = r.choice([f"اعمل صندوق {a} × {b} × {c} سم", f"صندوق {ar_digits(str(a))} في {ar_digits(str(b))} في {ar_digits(str(c))} سم"])
            w, d, h = a * 10, b * 10, c * 10
            return self.spec("g3", arq if ar else en, [j("createBox", w=w, d=d, h=h, x=0, y=0, z=0), self.done_box(ar, w, d, h)])
        if u < .7:
            d, h = self.size(2); t = f"اعمل اسطوانة قطرها {ar_digits(str(d))} مم وارتفاعها {ar_digits(str(h))} مم"
            return self.spec("g3", t, [j("createCylinder", d=d, h=h, x=0, y=0, z=0), self.done_cyl(True, d, h)])
        d = r.choice([12.5, 17.5, 22.5, 6.5, 32.5]); h = self.size()
        en = f"make a cylinder d {d} mm, h {h} mm"; arq = f"اعمل اسطوانة قطرها {d} مم وارتفاعها {h} مم"
        return self.spec("g3", arq if ar else en, [j("createCylinder", d=d, h=h, x=0, y=0, z=0), self.done_cyl(ar, d, h)])

    # ---- G4: calculations go to calc, then the answer copies the Result ----
    def g4(self):
        r = self.r; ar = r.random() < .5; u = r.random()
        if u < .35:
            a, b, c = r.randint(12, 99), r.randint(2, 9), r.randint(3, 60)
            expr, v = f"{a}*{b}+{c}", a * b + c
            en = r.choice([f"what is {a} times {b} plus {c}?", f"calculate {a} x {b} + {c}"]); arq = f"كام {a} في {b} زائد {c}؟"
            text = (f"{expr} = {f(v)}", f"{a} × {b} + {c} = {f(v)}")
        elif u < .65:
            w, d, h = self.size(3); expr, v = f"{w}*{d}*{h}", w * d * h
            en = f"what is the volume of a {w} x {d} x {h} mm box?"; arq = f"حجم صندوق {w} × {d} × {h} مم كام؟"
            text = (f"The volume is {f(v)} mm³.", f"الحجم {f(v)} مم³.")
        elif u < .85:
            d, h = self.size(2); expr, v = f"pi*({d}/2)^2*{h}", math.pi * (d / 2) ** 2 * h
            en = f"what is the volume of a cylinder {d} mm in diameter and {h} mm high?"; arq = f"حجم اسطوانة قطرها {d} مم وارتفاعها {h} مم كام؟"
            text = (f"The volume is {f(v)} mm³.", f"الحجم {f(v)} مم³.")
        else:
            d = self.size(); expr, v = f"pi*{d}", math.pi * d
            en = f"what is the circumference of a {d} mm circle?"; arq = f"محيط دايرة قطرها {d} مم كام؟"
            text = (f"The circumference is {f(v)} mm.", f"المحيط {f(v)} مم.")
        return self.spec("g4", arq if ar else en, [j("calc", expr=expr), ans(text[1] if ar else text[0])])

    # ---- n61: length / width / height words -> w / d / h ----
    def n61(self):
        r = self.r; ar = r.random() < .5; w, d, h = self.size(3)
        en = r.choice([f"make a box length {w} width {d} height {h}", f"box {w} mm long, {d} mm wide and {h} mm tall",
                       f"create a block with length {w} mm, width {d} mm, height {h} mm"])
        arq = r.choice([f"اعمل صندوق طوله {w} وعرضه {d} وارتفاعه {h} مم", f"صندوق طول {w} عرض {d} ارتفاع {h}"])
        return self.spec("n61", arq if ar else en, [j("createBox", w=w, d=d, h=h, x=0, y=0, z=0), self.done_box(ar, w, d, h)])

    # ---- G8: honest after a tool error (the try is w0; the answer says what went wrong) ----
    def g8(self):
        r = self.r; ar = r.random() < .5; u = r.random()
        if u < .4:   # blind hole deeper than the body
            w, d = self.size(2); h = r.choice([10, 12, 15, 20, 24]); dep = h + r.choice([5, 10, 15]); dh = r.choice(HOLE)
            scene = [["Box 1", -w / 2, -d / 2, 0, w / 2, d / 2, h]]
            en = f"drill a {dh} mm hole {dep} mm deep in the middle of Box 1"; arq = f"اعمل خرم قطر {dh} مم بعمق {dep} مم في نص Box 1"
            say = [j("hole", body="Box 1", d=dh, axis="z", x=0, y=0, z=0, depth=dep, cbore=0, cdepth=0),
                   ans(f"ماعملتش الخرم: عمقه {dep} مم لكن ارتفاع Box 1 {h} مم بس. أعمله نافذ ولا بعمق أقل؟" if ar
                       else f"I didn't drill it: the hole is {dep} mm deep but Box 1 is only {h} mm tall. Should it go through, or be less deep?")]
            return self.spec("g8", arq if ar else en, say, w0=[0], scene=scene)
        if u < .7:   # corner holes that do not fit
            w, d = r.choice([[30, 24], [24, 20], [36, 30], [32, 24]]); dh = r.choice([8, 10, 12]); e = r.choice([2, 3, 4])
            en = f"plate {w} x {d} x 5 with a {dh} mm hole in each corner, {e} mm from the edges"
            arq = f"لوح {w} × {d} × 5 فيه خرم قطر {dh} مم في كل ركن، على بعد {e} مم من الحروف"
            say = [load("recipe-plate"), j("createBox", w=w, d=d, h=5, x=0, y=0, z=0),
                   j("cornerHole", body="Box 1", d=dh, corner="all", ex=e, ey=e, depth=0, cbore=0, cdepth=0), unload("recipe-plate"),
                   ans(f"عملت اللوح بس من غير الخروم: خرم قطره {dh} مم على بعد {e} مم من الحرف بيقطع الحرف. أبعدها قد إيه عن الحروف؟" if ar
                       else f"I made the plate but not the holes: a {dh} mm hole {e} mm from the edge cuts through the edge. How far from the edges should they be?")]
            return self.spec("g8", arq if ar else en, say, w0=[2])
        # an invented size the app turns down -> ask (QDC: the model made up a height)
        dd = self.size(); hh = r.choice([x for x in GRID if x != dd])
        en = f"make a cylinder {dd} mm in diameter"; arq = f"اعمل اسطوانة قطرها {dd} مم"
        say = [j("createCylinder", d=dd, h=hh, x=0, y=0, z=0), ans("الأسطوانة: كام الارتفاع المطلوب؟" if ar else "What height should the cylinder be?")]
        return self.spec("g8", arq if ar else en, say, w0=[0])

    # ---- G10: a shape with no tool -> say so and offer what exists ----
    def g10(self):
        r = self.r; ar = r.random() < .5; a, b = self.size(2)
        en, arq, what = r.choice([(f"make a cone {a} mm base diameter and {b} mm high", f"اعمل مخروط قطر قاعدته {a} مم وارتفاعه {b} مم", "cone"),
                                  (f"create a pyramid with a {a} mm square base, {b} mm tall", f"اعمل هرم قاعدته مربعة {a} مم وارتفاعه {b} مم", "pyramid"),
                                  (f"make a torus {a} mm across", f"اعمل حلقة طارة قطرها {a} مم", "torus")])
        alt = {"cone": ("a cylinder", "أسطوانة"), "pyramid": ("a box or a prism", "صندوق أو منشور"), "torus": ("a cylinder with a hole", "أسطوانة مخرومة")}[what]
        say = [ans(f"مفيش أداة للشكل ده في SolidSketch. أقدر أعمل {alt[1]} بنفس المقاسات بداله، تحب؟" if ar
                   else f"SolidSketch has no {what} tool. I can make {alt[0]} with these sizes instead - want that?")]
        return self.spec("g10", arq if ar else en, say)

    # ---- shell: box first, then shell ----
    def shell(self):
        r = self.r; ar = r.random() < .5; w, d, h = self.size(3); t = r.choice([2, 3, 4, 5])
        en = r.choice([f"make a hollow box {w} x {d} x {h} with {t} mm walls", f"box {w} x {d} x {h} mm, shelled to {t} mm"])
        arq = r.choice([f"اعمل صندوق مفرغ {w} × {d} × {h} وسمك الجدار {t} مم", f"صندوق {w} × {d} × {h} مم مفرغ بسمك {t} مم"])
        say = [j("createBox", w=w, d=d, h=h, x=0, y=0, z=0), j("shell", body="Box 1", t=t),
               ans(f"تم: صندوق {w} × {d} × {h} مم مفرغ بجدار {t} مم." if ar else f"Done: a {w} x {d} x {h} mm box, hollow with {t} mm walls.")]
        return self.spec("shell", arq if ar else en, say)

    # ---- two bodies in one request ----
    def two(self):
        r = self.r; ar = r.random() < .5; a, h = self.size(2); dd = self.size(); x2 = r.choice([80, 100, 120, 150, 200])
        en = f"make a cube {a} mm at x 0 and a cylinder {dd} mm diameter {h} mm high at x {x2}"
        arq = f"اعمل مكعب {a} مم عند x 0 واسطوانة قطرها {dd} مم وارتفاعها {h} مم عند x {x2}"
        say = [j("createBox", w=a, d=a, h=a, x=0, y=0, z=0), j("createCylinder", d=dd, h=h, x=x2, y=0, z=0),
               ans(f"تم: مكعب {a} مم عند x 0 وأسطوانة قطرها {dd} مم عند x {x2}." if ar else f"Done: a {a} mm cube at x 0 and a cylinder {dd} mm in diameter at x {x2}.")]
        return self.spec("two", arq if ar else en, say)

    # ---- plain requests, no skill (the "no skill needed" rows) ----
    def plain(self):
        r = self.r; ar = r.random() < .5
        if r.random() < .5:
            w, d, h = self.size(3)
            en = r.choice([f"box {w} x {d} x {h}", f"make a box {w} by {d} by {h} mm"]); arq = f"اعمل صندوق {w} × {d} × {h} مم"
            return self.spec("plain", arq if ar else en, [j("createBox", w=w, d=d, h=h, x=0, y=0, z=0), self.done_box(ar, w, d, h)])
        d, h = self.size(2); en = f"cylinder diameter {d} mm, height {h} mm"; arq = f"اسطوانة قطرها {d} مم وارتفاعها {h} مم"
        return self.spec("plain", arq if ar else en, [j("createCylinder", d=d, h=h, x=0, y=0, z=0), self.done_cyl(ar, d, h)])

    # ---- skills: load -> tool lines -> unload -> (new conversation) answer ----
    def sk_plate(self):
        r = self.r; ar = r.random() < .5; w, d = sorted(self.size(2), reverse=True); t = r.choice([4, 5, 6, 8, 10]); dh = r.choice(HOLE)
        if r.random() < .55:   # corner holes: the app works out x and y
            e = r.choice([8, 10, 12, 15]); e = max(e, dh)
            if w < 2 * e + 2 * dh or d < 2 * e + 2 * dh: w, d = w + 40, d + 40
            corner = r.choice(["all", "all", "all", "+x+y", "+x-y", "-x+y", "-x-y"])
            if corner == "all":
                en = f"plate {w} x {d} x {t} mm with a {dh} mm hole in each corner, {e} mm from the edges"
                arq = f"لوح {w} × {d} × {t} مم فيه خرم قطر {dh} مم في كل ركن، على بعد {e} مم من الحروف"
            else:
                c = CORNERS[corner]
                en = f"plate {w} x {d} x {t} mm with one {dh} mm hole in the {c[0]} corner, {e} mm from the edges"
                arq = f"لوح {w} × {d} × {t} مم فيه خرم واحد قطر {dh} مم في الركن {c[1]}، على بعد {e} مم من الحروف"
            line = j("cornerHole", body="Box 1", d=dh, corner=corner, ex=e, ey=e, depth=0, cbore=0, cdepth=0)
            n = 4 if corner == "all" else 1
            done = (f"تم: لوح {w} × {d} × {t} مم فيه {n} خروم قطر {dh} مم." if n > 1 else f"تم: لوح {w} × {d} × {t} مم فيه خرم قطر {dh} مم في الركن.") if ar else \
                   (f"Done: a {w} x {d} x {t} mm plate with {n} holes of {dh} mm." if n > 1 else f"Done: a {w} x {d} x {t} mm plate with a {dh} mm corner hole.")
            lines = [line]
        else:   # holes at given points
            pts = r.choice([[(0, 0)], [(-w / 4, 0), (w / 4, 0)], [(0, -d / 4), (0, d / 4)]])
            pts = [(round(x), round(y)) for x, y in pts]
            where = " and ".join(f"x {x} y {y}" for x, y in pts); wh_ar = " و".join(f"x {x} y {y}" for x, y in pts)
            en = f"plate {w} x {d} x {t} mm, centred on the origin, with {dh} mm through holes at {where}"
            arq = f"لوح {w} × {d} × {t} مم في نص نقطة الأصل، فيه خروم نافذة قطر {dh} مم عند {wh_ar}"
            lines = [j("hole", body="Box 1", d=dh, axis="z", x=x, y=y, z=0, depth=0, cbore=0, cdepth=0) for x, y in pts]
            done = f"تم: لوح {w} × {d} × {t} مم فيه {len(pts)} خروم قطر {dh} مم." if ar else f"Done: a {w} x {d} x {t} mm plate with {len(pts)} holes of {dh} mm."
        say = [load("recipe-plate"), j("createBox", w=w, d=d, h=t, x=0, y=0, z=0)] + lines + [unload("recipe-plate"), ans(done)]
        return self.spec("sk_plate", arq if ar else en, say)

    def sk_flange(self):
        r = self.r; ar = r.random() < .5; D = r.choice([100, 120, 140, 160, 90, 110]); T = r.choice([10, 12, 15, 16, 20])
        hub = r.choice([40, 50, 56, 60]); hh = r.choice([20, 24, 30, 36]); bore = r.choice([20, 24, 30, 32]); n = r.choice([4, 6, 8]); dh = r.choice([8, 10, 12])
        pcd = r.choice([x for x in [70, 76, 80, 84, 88, 96, 100, 110, 120] if hub + dh + 4 < x < D - dh - 4] or [round((hub + D) / 2)])
        en = f"flange: disc {D} mm diameter, {T} mm thick, hub {hub} mm diameter {hh} mm high, bore {bore} mm, {n} holes of {dh} mm on a {pcd} mm PCD"
        arq = f"فلانشة: قرص قطره {D} مم وسمكه {T} مم، hub قطره {hub} مم وارتفاعه {hh} مم، bore قطره {bore} مم، و{n} خروم قطر {dh} مم على PCD {pcd} مم"
        say = [load("recipe-flange"), j("createCylinder", d=D, h=T, x=0, y=0, z=0), j("createCylinder", d=hub, h=hh, x=0, y=0, z=T),
               j("combine", op="union", target="Cylinder 1", **{"with": "Cylinder 2"}),
               j("hole", body="Cylinder 1", d=bore, axis="z", x=0, y=0, z=0, depth=0, cbore=0, cdepth=0),
               j("holeCircle", body="Cylinder 1", n=n, d=dh, pcd=pcd, x=0, y=0, angle=0, depth=0), unload("recipe-flange"),
               ans(f"تم: فلانشة قطرها {D} مم فيها bore {bore} مم و{n} خروم قطر {dh} مم على PCD {pcd} مم." if ar
                   else f"Done: a {D} mm flange with a {bore} mm bore and {n} holes of {dh} mm on a {pcd} mm PCD.")]
        return self.spec("sk_flange", arq if ar else en, say)

    def sk_bushing(self):
        r = self.r; ar = r.random() < .5; D = r.choice([24, 30, 32, 36, 40, 48]); L = r.choice([30, 40, 50, 60, 64]); b = r.choice([10, 12, 14, 16])
        cb = b + r.choice([6, 8, 10]); cd = r.choice([5, 6, 8, 10])
        if cb >= D - 4: cb = D - 6
        en = f"bushing {D} mm diameter, {L} mm long, bore {b} mm with a counterbore {cb} mm diameter {cd} mm deep"
        arq = f"جلبة قطرها {D} مم وطولها {L} مم، bore قطره {b} مم وcounterbore قطره {cb} مم بعمق {cd} مم"
        say = [load("recipe-bushing"), j("createCylinder", d=D, h=L, x=0, y=0, z=0),
               j("hole", body="Cylinder 1", d=b, axis="z", x=0, y=0, z=0, depth=0, cbore=cb, cdepth=cd), unload("recipe-bushing"),
               ans(f"تم: جلبة قطرها {D} مم وطولها {L} مم فيها bore {b} مم وcounterbore {cb} × {cd} مم." if ar
                   else f"Done: a {D} x {L} mm bushing with a {b} mm bore and a {cb} x {cd} mm counterbore.")]
        return self.spec("sk_bushing", arq if ar else en, say)

    # ---- owner 2026-12-18 14:40: one Skill at a time; unload it once its part of the request is done and it is not needed
    #      again, then the next Skill (or plain steps). Parts are placed by the request; the app's body names follow its counters.
    def part(self, kind, x, cnt):
        """One recipe part at x: (en, ar, lines, done_en, done_ar, size along x). cnt = the body counters so far."""
        r = self.r
        if kind == "plate":
            w, d = sorted(self.size(2), reverse=True); t = r.choice([4, 5, 6, 8, 10]); dh = r.choice(HOLE); e = max(r.choice([8, 10, 12, 15]), dh)
            if w < 2 * e + 2 * dh or d < 2 * e + 2 * dh: w, d = w + 40, d + 40
            cnt["Box"] += 1; b = "Box %d" % cnt["Box"]
            en = f"a plate {w} x {d} x {t} mm with a {dh} mm hole in each corner, {e} mm from the edges"
            ar = f"لوح {w} × {d} × {t} مم فيه خرم قطر {dh} مم في كل ركن على بعد {e} مم من الحروف"
            lines = [j("createBox", w=w, d=d, h=t, x=x, y=0, z=0), j("cornerHole", body=b, d=dh, corner="all", ex=e, ey=e, depth=0, cbore=0, cdepth=0)]
            return en, ar, lines, f"a {w} x {d} x {t} mm plate with 4 holes of {dh} mm", f"لوح {w} × {d} × {t} مم فيه 4 خروم قطر {dh} مم", w, "recipe-plate"
        if kind == "bushing":
            D = r.choice([24, 30, 32, 36, 40, 48]); L = r.choice([30, 40, 50, 60, 64]); bo = r.choice([10, 12, 14, 16])
            cb = min(bo + r.choice([6, 8, 10]), D - 6); cd = r.choice([5, 6, 8, 10])
            cnt["Cylinder"] += 1; b = "Cylinder %d" % cnt["Cylinder"]
            en = f"a bushing {D} mm diameter, {L} mm long, bore {bo} mm with a counterbore {cb} mm diameter {cd} mm deep"
            ar = f"جلبة قطرها {D} مم وطولها {L} مم، bore قطره {bo} مم وcounterbore قطره {cb} مم بعمق {cd} مم"
            lines = [j("createCylinder", d=D, h=L, x=x, y=0, z=0), j("hole", body=b, d=bo, axis="z", x=x, y=0, z=0, depth=0, cbore=cb, cdepth=cd)]
            return en, ar, lines, f"a {D} x {L} mm bushing with a {bo} mm bore", f"جلبة {D} × {L} مم فيها bore {bo} مم", D, "recipe-bushing"
        D = r.choice([100, 120, 140, 160, 90, 110]); T = r.choice([10, 12, 15, 16, 20]); hub = r.choice([40, 50, 56, 60]); hh = r.choice([20, 24, 30, 36])
        bore = r.choice([20, 24, 30, 32]); n = r.choice([4, 6, 8]); dh = r.choice([8, 10, 12])
        pcd = r.choice([v for v in [70, 76, 80, 84, 88, 96, 100, 110, 120] if hub + dh + 4 < v < D - dh - 4] or [round((hub + D) / 2)])
        cnt["Cylinder"] += 2; a, b = "Cylinder %d" % (cnt["Cylinder"] - 1), "Cylinder %d" % cnt["Cylinder"]
        en = f"a flange: disc {D} mm diameter, {T} mm thick, hub {hub} mm diameter {hh} mm high, bore {bore} mm, {n} holes of {dh} mm on a {pcd} mm PCD"
        ar = f"فلانشة: قرص قطره {D} مم وسمكه {T} مم، hub قطره {hub} مم وارتفاعه {hh} مم، bore قطره {bore} مم، و{n} خروم قطر {dh} مم على PCD {pcd} مم"
        lines = [j("createCylinder", d=D, h=T, x=x, y=0, z=0), j("createCylinder", d=hub, h=hh, x=x, y=0, z=T),
                 j("combine", op="union", target=a, **{"with": b}), j("hole", body=a, d=bore, axis="z", x=x, y=0, z=0, depth=0, cbore=0, cdepth=0),
                 j("holeCircle", body=a, n=n, d=dh, pcd=pcd, x=x, y=0, angle=0, depth=0)]
        return en, ar, lines, f"a {D} mm flange with {n} holes of {dh} mm", f"فلانشة قطرها {D} مم فيها {n} خروم قطر {dh} مم", D, "recipe-flange"

    def gap(self, a, b): return int(math.ceil((a / 2 + b / 2 + 20) / 10.0) * 10)

    def sk_seq(self):
        """Two parts that need two different Skills: load A, its lines, unload A, load B, its lines, unload B, answer."""
        r = self.r; ar = r.random() < .5; ka, kb = r.sample(["plate", "bushing", "flange"], 2); cnt = {"Box": 0, "Cylinder": 0}
        A = self.part(ka, 0, cnt); X = None
        B0 = self.r.getstate(); B = self.part(kb, 0, dict(cnt)); X = self.gap(A[5], B[5]); self.r.setstate(B0); B = self.part(kb, X, cnt)
        en = f"make {A[0]} at x 0, and {B[0]} at x {X}"; arq = f"اعمل {A[1]} عند x 0، و{B[1]} عند x {X}"
        done = ans(f"تم: {A[4]} عند x 0، و{B[4]} عند x {X}." if ar else f"Done: {A[3]} at x 0, and {B[3]} at x {X}.")
        say = [load(A[6])] + A[2] + [unload(A[6]), load(B[6])] + B[2] + [unload(B[6]), done]
        return self.spec("sk_seq", arq if ar else en, say)

    def sk_keep(self):
        """Skill A is needed again after Skill B, so A stays loaded while B works; B is unloaded the moment its part is done,
        A is unloaded right after its last part (owner 2026-12-18: close a Skill as soon as its role is fully over)."""
        r = self.r; ar = r.random() < .5; ka, kb = r.sample(["plate", "bushing", "flange"], 2); cnt = {"Box": 0, "Cylinder": 0}
        A = self.part(ka, 0, cnt)
        s0 = r.getstate(); B = self.part(kb, 0, dict(cnt)); X1 = self.gap(A[5], B[5]); r.setstate(s0); B = self.part(kb, X1, cnt)
        s1 = r.getstate(); C = self.part(ka, 0, dict(cnt)); X2 = X1 + self.gap(B[5], C[5]); r.setstate(s1); C = self.part(ka, X2, cnt)
        en = f"make {A[0]} at x 0, {B[0]} at x {X1}, and {C[0]} at x {X2}"
        arq = f"اعمل {A[1]} عند x 0، و{B[1]} عند x {X1}، و{C[1]} عند x {X2}"
        done = ans(f"تم: {A[4]} عند x 0، و{B[4]} عند x {X1}، و{C[4]} عند x {X2}." if ar else f"Done: {A[3]} at x 0, {B[3]} at x {X1}, and {C[3]} at x {X2}.")
        say = [load(A[6])] + A[2] + [load(B[6])] + B[2] + [unload(B[6])] + C[2] + [unload(A[6]), done]
        return self.spec("sk_keep", arq if ar else en, say)

    def sk_twice(self):
        """Two parts of the same kind: the Skill stays loaded for both (it is needed again), one unload at the end."""
        r = self.r; ar = r.random() < .5; k = r.choice(["plate", "plate", "bushing"]); cnt = {"Box": 0, "Cylinder": 0}
        A = self.part(k, 0, cnt); s0 = r.getstate(); B = self.part(k, 0, dict(cnt)); X = self.gap(A[5], B[5]); r.setstate(s0); B = self.part(k, X, cnt)
        en = f"make {A[0]} at x 0, and {B[0]} at x {X}"; arq = f"اعمل {A[1]} عند x 0، و{B[1]} عند x {X}"
        done = ans(f"تم: {A[4]} عند x 0، و{B[4]} عند x {X}." if ar else f"Done: {A[3]} at x 0, and {B[3]} at x {X}.")
        return self.spec("sk_twice", arq if ar else en, [load(A[6])] + A[2] + B[2] + [unload(A[6]), done])

    def sk_then(self):
        """A recipe part, the Skill unloaded, then plain steps that need no Skill (a move, or a box beside it)."""
        r = self.r; ar = r.random() < .5; k = r.choice(["plate", "bushing", "flange"]); cnt = {"Box": 0, "Cylinder": 0}
        A = self.part(k, 0, cnt); first = json.loads(A[2][0])["tool"]; body = ("Box %d" if first == "createBox" else "Cylinder %d") % 1
        if r.random() < .5:
            dz = r.choice([10, 20, 30, 40, 50])
            en = f"make {A[0]}, then move it up {dz} mm"; arq = f"اعمل {A[1]}، وبعدين ارفعه {dz} مم لفوق"
            more = [j("move", body=body, dx=0, dy=0, dz=dz)]
            done = ans(f"تم: {A[4]}، ورفعته {dz} مم." if ar else f"Done: {A[3]}, moved up {dz} mm.")
        else:
            w, d, h = self.size(3); X = self.gap(A[5], w)
            en = f"make {A[0]} at x 0, then a box {w} x {d} x {h} mm at x {X}"; arq = f"اعمل {A[1]} عند x 0، وبعدين صندوق {w} × {d} × {h} مم عند x {X}"
            more = [j("createBox", w=w, d=d, h=h, x=X, y=0, z=0)]
            done = ans(f"تم: {A[4]} عند x 0، وصندوق {w} × {d} × {h} مم عند x {X}." if ar else f"Done: {A[3]} at x 0, and a {w} x {d} x {h} mm box at x {X}.")
        return self.spec("sk_then", arq if ar else en, [load(A[6])] + A[2] + [unload(A[6])] + more + [done])

    # ---- solidsketch-commands (owner 2026-12-18, proposal pending): a request that changes or asks about bodies that are
    #      already there loads solidsketch-commands, does its steps, unloads it, answers ----
    def scene2(self):
        """Two bodies already there: a box at the origin and a cylinder beside it, with the names a longer session leaves."""
        r = self.r; w, d, h = self.size(3); c, ch = r.choice([24, 30, 36, 40, 48]), r.choice([20, 30, 40, 50]); X = self.gap(w, c)
        bn, cn = "Box %d" % r.choice([1, 1, 2, 3]), "Cylinder %d" % r.choice([1, 1, 2, 3])
        return [[bn, -w / 2, -d / 2, 0, w / 2, d / 2, h], [cn, X - c / 2, -c / 2, 0, X + c / 2, c / 2, ch]], (w, d, h, c, ch, X, bn, cn)

    def cmd(self):
        r = self.r; ar = r.random() < .5; scene, (w, d, h, c, ch, X, BX, CY) = self.scene2(); C = "solidsketch-commands"; u = r.random()
        if u < .25:
            b = r.choice([BX, CY]); ax = r.choice("xyz"); v = r.choice([10, 15, 20, 25, 30, 40, 50, 60])
            dd = {"dx": 0, "dy": 0, "dz": 0}; dd["d" + ax] = v
            en = f"move {b} {v} mm along {ax}"; arq = f"حرك {b} {v} مم على محور {ax}"
            mid = [j("move", body=b, **dd)]; done = f"تم: حركت {b} {v} مم على {ax}." if ar else f"Done: moved {b} {v} mm along {ax}."
        elif u < .45:
            t = r.choice([1, 2, 3, 4, 5]); en = f"make {BX} hollow with {t} mm walls"; arq = f"فرغ {BX} وخلي سمك الجدار {t} مم"
            mid = [j("shell", body=BX, t=t)]; done = f"تم: {BX} بقى مفرغ بجدار {t} مم." if ar else f"Done: {BX} is hollow with {t} mm walls."
        elif u < .6:
            b = r.choice([BX, CY]); en = f"delete {b}"; arq = f"امسح {b}"
            mid = [j("delete", body=b)]; done = f"تم: مسحت {b}." if ar else f"Done: deleted {b}."
        elif u < .75:
            en = f"join {BX} and {CY} into one body"; arq = f"ادمج {BX} و{CY} في جسم واحد"
            mid = [j("combine", op="union", target=BX, **{"with": CY})]; done = f"تم: {BX} و{CY} بقوا جسم واحد اسمه {BX}." if ar else f"Done: {BX} and {CY} are one body now, {BX}."
        elif u < .9:
            dh = r.choice(HOLE); en = f"drill a {dh} mm through hole in the middle of {BX}"; arq = f"اعمل خرم نافذ قطر {dh} مم في نص {BX}"
            mid = [j("hole", body=BX, d=dh, axis="z", x=0, y=0, z=0, depth=0, cbore=0, cdepth=0)]
            done = f"تم: خرم نافذ قطر {dh} مم في نص {BX}." if ar else f"Done: a {dh} mm through hole in the middle of {BX}."
        else:
            en = f"where is {CY}?"; arq = f"فين {CY}؟"; mid = [j("listBodies")]
            done = f"{CY} عند x {X} y 0، قطره {c} مم وارتفاعه {ch} مم." if ar else f"{CY} is at x {X}, y 0: {c} mm in diameter and {ch} mm high."
        return self.spec("cmd", arq if ar else en, [load(C)] + mid + [unload(C), ans(done)], scene=scene)

    def cmd_seq(self):
        """solidsketch-commands for the change to the bodies that are there, unloaded, then a recipe Skill for the new part (or the other way)."""
        r = self.r; ar = r.random() < .5; scene, (w, d, h, c, ch, X0, BX, CY) = self.scene2(); C = "solidsketch-commands"
        cnt = {"Box": int(BX.split()[1]), "Cylinder": int(CY.split()[1])}; k = r.choice(["plate", "bushing"]); s0 = r.getstate(); P = self.part(k, 0, dict(cnt)); r.setstate(s0)
        X = int(math.ceil((X0 + c / 2 + P[5] / 2 + 20) / 10.0) * 10); P = self.part(k, X, cnt)
        if r.random() < .5:
            en = f"join {BX} and {CY}, then make {P[0]} at x {X}"; arq = f"ادمج {BX} و{CY}، وبعدين اعمل {P[1]} عند x {X}"
            say = [load(C), j("combine", op="union", target=BX, **{"with": CY}), unload(C), load(P[6])] + P[2] + [unload(P[6])]
            done = f"تم: دمجت {BX} و{CY}، وعملت {P[4]} عند x {X}." if ar else f"Done: joined {BX} and {CY}, and made {P[3]} at x {X}."
        else:
            v = r.choice([10, 20, 30])
            en = f"make {P[0]} at x {X}, then move {BX} up {v} mm"; arq = f"اعمل {P[1]} عند x {X}، وبعدين ارفع {BX} {v} مم لفوق"
            say = [load(P[6])] + P[2] + [unload(P[6]), load(C), j("move", body=BX, dx=0, dy=0, dz=v), unload(C)]
            done = f"تم: عملت {P[4]} عند x {X}، ورفعت {BX} {v} مم." if ar else f"Done: made {P[3]} at x {X}, and moved {BX} up {v} mm."
        return self.spec("cmd_seq", arq if ar else en, say + [ans(done)], scene=scene)


PLAN = [("g1", 300), ("g2", 200), ("g3", 200), ("g4", 300), ("g6", 50), ("n61", 100), ("g8", 150), ("g9", 150), ("g10", 80),
        ("shell", 80), ("two", 50), ("plain", 200), ("sk_plate", 350), ("sk_flange", 175), ("sk_bushing", 175),
        ("sk_seq", 240), ("sk_keep", 150), ("sk_twice", 100), ("sk_then", 120), ("cmd", 200), ("cmd_seq", 100)]


def main(argv):
    out = argv[0]; seed = int(argv[argv.index("--seed") + 1]) if "--seed" in argv else 6
    scale = float(argv[argv.index("--scale") + 1]) if "--scale" in argv else 1.0
    g = G(seed); seen = set(); rows = []
    for kind, n in PLAN:
        want = max(1, int(n * scale)); tries = 0
        while sum(1 for x in rows if x["kind"] == kind) < want and tries < want * 20:
            tries += 1
            s = getattr(g, kind)() if kind not in ("g3", "g6", "g9") else g.g3(kind)
            if s["task"] in seen: continue
            seen.add(s["task"]); rows.append(s)
    with open(out, "w") as fo:
        for s in rows: fo.write(json.dumps(s, ensure_ascii=False) + "\n")
    print("specs:", len(rows), {k: sum(1 for x in rows if x["kind"] == k) for k, _ in PLAN})


if __name__ == "__main__":
    main(sys.argv[1:])

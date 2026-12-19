#!/usr/bin/env python3
"""Stage 7 (owner 2026-12-19): gold specs from OUTSIDE sources only, not Zero-to-CAD and not the stage 6 factory
(stage6/specs.py, whose sizes are random picks from a fixed grid). Every size in a request is a real catalogue value:
  - tools/train/stage7/sources/*.csv: copied from cq_warehouse (github.com/gumyr/cq_warehouse, commit a57bb7a, Apache-2.0,
    LICENSE copied next to them): ISO 4014/4017 hex bolts, ISO 4032/4033/4035 nuts, ISO 7089/7091/7093/7094 washers,
    ISO 273 clearance holes, SKF single row bearings (deep groove, capped, angular contact, cylindrical and tapered roller).
  - CadQuery documentation examples (github.com/CadQuery/cadquery doc/examples.rst, Apache-2.0): "Plate with Hole" and
    "A Parametric Bearing Pillow Block" (their exact numbers).
  - Plate stock and edge distances follow published standard rules, not random picks: EN 10058 flat bar widths and
    thicknesses, EN 1993-1-8 edge distance e >= 1.2 d0 (we use 1.2 / 1.5 / 2.0 d0 rounded up to 0.5 mm), ISO 888 thread
    length b = 2d + 6 (L <= 125) / 2d + 12 (L <= 200) for ISO 4014, tap drill = d - P (ISO 2306 rule of thumb).
Same spec format as stage6/specs.py, recorded through the app by Stage7RowsTest.kt (rows.sh).
Usage: specs_ext.py <out.jsonl> [--seed S]"""
import csv, json, math, os, random, sys

HERE = os.path.dirname(os.path.abspath(__file__)); SRC = os.path.join(HERE, "sources")
FLAT_W = [20, 25, 30, 35, 40, 45, 50, 60, 70, 80, 90, 100, 120, 150]          # EN 10058 widths
FLAT_T = [5, 6, 8, 10, 12, 15, 20]                                            # EN 10058 thicknesses
CUT_L = [60, 80, 100, 120, 150, 160, 180, 200, 250]                            # cut lengths of the bar
CORNERS = {"+x+y": ("right back", "اليمين ورا"), "+x-y": ("right front", "اليمين قدام"),
           "-x+y": ("left back", "الشمال ورا"), "-x-y": ("left front", "الشمال قدام")}
FIT = {"Close": ("close", "ضيق"), "Normal": ("normal", "عادي"), "Loose": ("loose", "واسع")}


def f(v):
    v = round(v * 1e6) / 1e6
    return str(int(v)) if v == int(v) else ("%.3f" % v).rstrip("0").rstrip(".")


def num(v):
    v = round(float(v), 6); return int(v) if v == int(v) else v


def j(tool, **kw):
    o = {"tool": tool}; o.update({k: (num(v) if isinstance(v, (int, float)) else v) for k, v in kw.items()})
    return json.dumps(o, separators=(",", ":"), ensure_ascii=False)


def ans(t): return json.dumps({"answer": t}, ensure_ascii=False, separators=(",", ":"))
def load(n): return json.dumps({"load_skill": n}, separators=(",", ":"))
def unload(n): return json.dumps({"unload_skill": n}, separators=(",", ":"))


def rows(name):
    with open(os.path.join(SRC, name + ".csv"), encoding="utf-8") as fo:
        return [{k.strip(): (v or "").strip() for k, v in r.items()} for r in csv.DictReader(fo)]


def fl(s):
    try: return float(s)
    except ValueError: return None


def up_half(v): return math.ceil(v * 2 - 1e-9) / 2


class G:
    def __init__(self, seed):
        self.r = random.Random(seed); self.n = {}; self.out = []; self.seen = set()

    def spec(self, kind, src, task, say, scene=()):
        if task in self.seen: return
        self.seen.add(task); self.n[kind] = self.n.get(kind, 0) + 1
        self.out.append({"id": "s7-%s-%04d" % (kind, self.n[kind]), "kind": kind, "src": src, "task": task, "say": list(say),
                         "w0": [], "scene": [list(b) for b in scene], "expect": "done"})

    # ---- washers (ISO 7089 / 7091 / 7093 / 7094): a ring = recipe-bushing with no counterbore ----
    def washers(self):
        for r in rows("plain_washer_parameters"):
            for std in ("iso7089", "iso7091", "iso7093", "iso7094"):
                d1, d2, h = (fl(r.get(f"{std}:{k}", "")) for k in ("d1", "d2", "h"))
                if not (d1 and d2 and h) or h < 0.5 or d2 <= d1: continue
                s = std.upper().replace("ISO", "ISO ")
                for ar in (False, True):
                    t = (f"وردة {s} مقاس {r['Size']}: قطر خارجي {f(d2)} مم، خرم {f(d1)} مم، سمك {f(h)} مم" if ar else
                         self.r.choice([f"washer {s} {r['Size']}: outer diameter {f(d2)} mm, hole {f(d1)} mm, thickness {f(h)} mm",
                                        f"make a {r['Size']} {s} plain washer, {f(d2)} mm OD, {f(d1)} mm ID, {f(h)} mm thick"]))
                    say = [load("recipe-bushing"), j("createCylinder", d=d2, h=h, x=0, y=0, z=0),
                           j("hole", body="Cylinder 1", d=d1, axis="z", x=0, y=0, z=0, depth=0, cbore=0, cdepth=0), unload("recipe-bushing"),
                           ans(f"تم: وردة {r['Size']} قطرها {f(d2)} مم وخرمها {f(d1)} مم وسمكها {f(h)} مم." if ar
                               else f"Done: an {r['Size']} washer, {f(d2)} mm across with a {f(d1)} mm hole, {f(h)} mm thick.")]
                    self.spec("washer", "cq_warehouse plain_washer_parameters " + std, t, say)

    # ---- bearings (SKF tables): the outer envelope as a ring ----
    def bearings(self):
        fams = [("single_row_deep_groove_ball_bearing_parameters", "B", ("deep groove ball bearing", "رولمان بلي")),
                ("single_row_capped_deep_groove_ball_bearing_parameters", "B", ("sealed deep groove ball bearing", "رولمان بلي مقفول")),
                ("single_row_angular_contact_ball_bearing_parameters", "B", ("angular contact ball bearing", "رولمان بلي زاوي")),
                ("single_row_cylindrical_roller_bearing_parameters", "B", ("cylindrical roller bearing", "رولمان أسطواني")),
                ("single_row_tapered_roller_bearing_parameters", "T", ("tapered roller bearing", "رولمان مخروطي"))]
        for fn, wk, (en_n, ar_n) in fams:
            for r in rows(fn):
                d, D, B = fl(r["SKT:d"]), fl(r["SKT:D"]), fl(r["SKT:" + wk]); des = r["SKT:Designation"].strip()
                if not (d and D and B) or D <= d: continue
                for ar in (False, True):
                    t = (f"اعمل شكل خارجي لـ {ar_n} {des}: قطر خارجي {f(D)} مم، قطر داخلي {f(d)} مم، عرض {f(B)} مم" if ar else
                         self.r.choice([f"model the envelope of a {des} {en_n}: {f(D)} mm outside, {f(d)} mm bore, {f(B)} mm wide",
                                        f"{en_n} {des} as a plain ring: OD {f(D)} mm, bore {f(d)} mm, width {f(B)} mm"]))
                    say = [load("recipe-bushing"), j("createCylinder", d=D, h=B, x=0, y=0, z=0),
                           j("hole", body="Cylinder 1", d=d, axis="z", x=0, y=0, z=0, depth=0, cbore=0, cdepth=0), unload("recipe-bushing"),
                           ans(f"تم: شكل {des} الخارجي، حلقة قطرها {f(D)} مم وخرمها {f(d)} مم وعرضها {f(B)} مم." if ar
                               else f"Done: the {des} envelope, a ring {f(D)} mm across with a {f(d)} mm bore, {f(B)} mm wide.")]
                    self.spec("bearing", fn, t, say)

    # ---- hex bolts ISO 4017 (b = L) and ISO 4014 (b from ISO 888), nuts ISO 4032 / 4033 / 4035, bolt + nut ----
    def bolt_table(self):
        lens = {r["Screw_Type"]: [float(x) for x in r["Nominal_Sizes"].split(",")] for r in rows("nominal_screw_lengths")}
        out = []
        for r in rows("hex_head_parameters"):
            d, p = (float(x) for x in r["Size"][1:].split("-"))
            if d < 3 or d > 30: continue
            for std in ("iso4017", "iso4014"):
                k, s, lo, hi = (fl(r.get(f"{std}:{x}", "")) for x in ("k", "s", "short", "long"))
                if not (k and s and lo and hi): continue
                ok = [L for L in lens[std] if lo <= L <= hi]
                for L in self.r.sample(ok, min(4, len(ok))):
                    b = L if std == "iso4017" else (2 * d + 6 if L <= 125 else 2 * d + 12)
                    if b >= L and std == "iso4014": continue
                    out.append((r["Size"], d, p, L, b, s, k, std))
        return out

    def bolt_say(self, d, p, L, b, s, k, z=0):
        return j("hexBolt", d=d, pitch=p, L=L, b=b, s=s, k=k, endChamfer=p, headChamfer=30, x=0, y=0, z=z)

    def bolts(self):
        for (sz, d, p, L, b, s, k, std) in self.bolt_table():
            ar = self.r.random() < .5; S = std.upper().replace("ISO", "ISO ")
            t = (f"مسمار سداسي {S} M{f(d)} × {f(p)} × {f(L)}: طول القلاووظ {f(b)}، عرض الراس بين الوشين {f(s)}، ارتفاع الراس {f(k)}، شطفة الطرف {f(p)} مم وشطفة الراس 30°" if ar else
                 f"hex bolt {S} M{f(d)} x {f(p)} x {f(L)}: thread length {f(b)}, across flats {f(s)}, head height {f(k)}, end chamfer {f(p)} mm, head chamfer 30°")
            say = [self.bolt_say(d, p, L, b, s, k),
                   ans(f"تم: مسمار M{f(d)} × {f(L)} مم بقلاووظ {f(b)} مم وراس {f(s)} مم." if ar else f"Done: an M{f(d)} x {f(L)} bolt, {f(b)} mm of thread, {f(s)} mm head.")]
            self.spec("bolt", "cq_warehouse hex_head_parameters " + std, t, say)

    def nut_table(self):
        out = []
        for r in rows("hex_nut_parameters"):
            d, p = (float(x) for x in r["Size"][1:].split("-"))
            if d < 3 or d > 36: continue
            for std in ("iso4032", "iso4033", "iso4035"):
                m, s = fl(r.get(f"{std}:m", "")), fl(r.get(f"{std}:s", ""))
                if m and s: out.append((r["Size"], d, p, s, m, round(d - p, 2), std))
        return out

    def nuts(self):
        for (sz, d, p, s, m, hole, std) in self.nut_table():
            for ar in (False, True):
                S = std.upper().replace("ISO", "ISO ")
                t = (f"صامولة سداسية {S} M{f(d)} × {f(p)}: عرض بين الوشين {f(s)}، ارتفاع {f(m)}، خرم {f(hole)} مم، شطفة 30°" if ar else
                     f"hex nut {S} M{f(d)} x {f(p)}: across flats {f(s)}, height {f(m)}, hole {f(hole)} mm, 30° chamfer")
                say = [j("hexNut", d=d, pitch=p, s=s, m=m, hole=hole, chamfer=30, x=0, y=0, z=0),
                       ans(f"تم: صامولة M{f(d)} عرضها {f(s)} مم وارتفاعها {f(m)} مم، لسه من غير قلاووظ." if ar
                           else f"Done: an M{f(d)} nut, {f(s)} mm across flats and {f(m)} mm high, not threaded yet.")]
                self.spec("nut", "cq_warehouse hex_nut_parameters " + std, t, say)

    def bolt_nut(self):
        nuts = {(n[1], n[6]): n for n in self.nut_table()}
        for (sz, d, p, L, b, s, k, std) in self.bolt_table():
            n = nuts.get((d, "iso4032"))
            if not n or n[4] + 2 >= L: continue
            _, _, _, ns, m, hole, _ = n; z = max(0, int(L - m - max(2, round(2 * p))))
            ar = self.r.random() < .5
            t = (f"مسمار M{f(d)} × {f(p)} × {f(L)} (طول القلاووظ {f(b)}، s {f(s)}، k {f(k)}، شطفة الطرف {f(p)}، شطفة الراس 30°) وعليه صامولة ISO 4032 (s {f(ns)}، m {f(m)}، خرم {f(hole)}، شطفة 30°) عند z {z}، والصامولة متقلوظة على المسمار" if ar else
                 f"bolt M{f(d)} x {f(p)} x {f(L)} (thread {f(b)}, s {f(s)}, k {f(k)}, end chamfer {f(p)}, head chamfer 30°) with an ISO 4032 nut (s {f(ns)}, m {f(m)}, hole {f(hole)}, chamfer 30°) at z {z}, the nut threaded onto the bolt")
            say = [self.bolt_say(d, p, L, b, s, k), j("hexNut", d=d, pitch=p, s=ns, m=m, hole=hole, chamfer=30, x=0, y=0, z=z),
                   j("subtractKeep", target="Nut 1", **{"with": "Bolt 1"}),
                   ans(f"تم: مسمار M{f(d)} × {f(L)} وعليه صامولة عند z {z} متقلوظة عليه." if ar else f"Done: an M{f(d)} x {f(L)} bolt with its nut at z {z}, threaded onto it.")]
            self.spec("bolt_nut", "cq_warehouse hex_head + hex_nut", t, say)

    # ---- plates drilled for bolts: ISO 273 clearance holes, EN 1993-1-8 edge distances, EN 10058 bar ----
    def clear(self):
        out = []
        for r in rows("clearance_hole_sizes"):
            if not r["Size"].startswith("M"): continue
            d = fl(r["Size"][1:])
            if d is None or d < 3 or d > 20: continue
            for fit in FIT: out.append((r["Size"], fit, float(r[fit])))
        return out

    def plate_for(self, d0):
        r = self.r
        for _ in range(60):
            e = up_half(r.choice([1.2, 1.5, 2.0]) * d0); w, l, t = r.choice(FLAT_W), r.choice(CUT_L), r.choice(FLAT_T)
            if w >= 2 * e + d0 + 4 and l > w and t <= w / 2: return l, w, t, e
        return None

    def plates(self):
        for (sz, fit, d0) in self.clear():
            for mode in ("all", "one", "pts", "blk", "all", "pts", "blk"):
                p = self.plate_for(d0)
                if not p: continue
                l, w, t, e = p; ar = self.r.random() < .5; fe, fa = FIT[fit]
                hole_en = f"{f(d0)} mm ({sz} {fe} clearance, ISO 273)"; hole_ar = f"{f(d0)} مم (خرم خلوص {fa} لـ {sz}، ISO 273)"
                if mode in ("all", "one"):
                    c = "all" if mode == "all" else self.r.choice(list(CORNERS))
                    where_en = "in each corner" if c == "all" else f"in the {CORNERS[c][0]} corner"
                    where_ar = "في كل ركن" if c == "all" else f"في الركن {CORNERS[c][1]}"
                    t_ = (f"لوح {l} × {w} × {t} مم فيه خرم {hole_ar} {where_ar}، على بعد {f(e)} مم من الحروف" if ar else
                          f"plate {l} x {w} x {t} mm with a {hole_en} hole {where_en}, {f(e)} mm from the edges")
                    mid = [j("cornerHole", body="Box 1", d=d0, corner=c, ex=e, ey=e, depth=0, cbore=0, cdepth=0)]; nh = 4 if c == "all" else 1
                    first = j("createBox", w=l, d=w, h=t, x=0, y=0, z=0); kind = "plate_corner"
                elif mode == "pts":
                    px, py = l / 2 - e, w / 2 - e
                    pts = self.r.choice([[(-px, 0), (px, 0)], [(-px, -py), (px, -py), (px, py), (-px, py)], [(-px, py), (px, -py)]])
                    pe = " and ".join(f"x {f(x)} y {f(y)}" for x, y in pts); pa = " و".join(f"x {f(x)} y {f(y)}" for x, y in pts)
                    t_ = (f"لوح {l} × {w} × {t} مم في نص نقطة الأصل، فيه خروم نافذة {hole_ar} عند {pa}" if ar else
                          f"plate {l} x {w} x {t} mm centred on the origin, with {hole_en} through holes at {pe}")
                    mid = [j("hole", body="Box 1", d=d0, axis="z", x=x, y=y, z=0, depth=0, cbore=0, cdepth=0) for x, y in pts]; nh = len(pts)
                    first = j("createBox", w=l, d=w, h=t, x=0, y=0, z=0); kind = "plate_points"
                else:   # a drawing: extents from the corner, holes at drawing coordinates, no recipe (createBlock + hole are in the tool list)
                    pts = self.r.choice([[(e, e), (l - e, w - e)], [(e, w / 2), (l - e, w / 2)], [(e, e), (l - e, e), (l - e, w - e), (e, w - e)]])
                    pe = ", ".join(f"({f(x)}, {f(y)})" for x, y in pts)
                    t_ = (f"لوح مرسوم من x 0 لـ {l}، y 0 لـ {w}، z 0 لـ {t}، فيه خروم نافذة {hole_ar} عند {pe}" if ar else
                          f"plate drawn from x 0 to {l}, y 0 to {w}, z 0 to {t}, with {hole_en} through holes at {pe}")
                    say = [j("createBlock", x0=0, x1=l, y0=0, y1=w, z0=0, z1=t)] + \
                          [j("hole", body="Box 1", d=d0, axis="z", x=x, y=y, z=0, depth=0, cbore=0, cdepth=0) for x, y in pts] + \
                          [ans(f"تم: لوح {l} × {w} × {t} مم فيه {len(pts)} خروم قطر {f(d0)} مم." if ar else f"Done: a {l} x {w} x {t} mm plate with {len(pts)} holes of {f(d0)} mm.")]
                    # dropped: the app refuses createBlock from drawing extents as the first create (README 6); drawn anyway so the seed gives the recorded specs
                    continue
                done = (f"تم: لوح {l} × {w} × {t} مم فيه {nh} خروم قطر {f(d0)} مم." if nh > 1 else f"تم: لوح {l} × {w} × {t} مم فيه خرم قطر {f(d0)} مم.") if ar else \
                       (f"Done: a {l} x {w} x {t} mm plate with {nh} holes of {f(d0)} mm." if nh > 1 else f"Done: a {l} x {w} x {t} mm plate with one {f(d0)} mm hole.")
                self.spec(kind, "cq_warehouse clearance_hole_sizes + EN 10058 + EN 1993-1-8", t_, [load("recipe-plate"), first] + mid + [unload("recipe-plate"), ans(done)])

    # ---- CadQuery documentation examples, their exact numbers ----
    def cadquery(self):
        for ar in (False, True):
            t = "لوح 80 × 60 × 10 مم فيه خرم نافذ قطر 22 مم في النص" if ar else "plate 80 x 60 x 10 mm with a 22 mm through hole in the centre"
            self.spec("cq_example", "CadQuery examples: Plate with Hole", t,
                      [load("recipe-plate"), j("createBox", w=80, d=60, h=10, x=0, y=0, z=0),
                       j("hole", body="Box 1", d=22, axis="z", x=0, y=0, z=0, depth=0, cbore=0, cdepth=0), unload("recipe-plate"),
                       ans("تم: لوح 80 × 60 × 10 مم فيه خرم قطر 22 مم في النص." if ar else "Done: an 80 x 60 x 10 mm plate with a 22 mm hole in the centre.")])
            t = ("كرسي رولمان: بلوك 30 × 40 × 10 مم فيه خرم 22 مم في النص، و4 خروم قطر 2.4 مم بـ counterbore قطر 4.4 مم وعمق 2.1 مم في الأركان على بعد 4 مم من الحروف" if ar else
                 "bearing pillow block: block 30 x 40 x 10 mm, 22 mm hole in the middle, and four 2.4 mm holes with 4.4 mm counterbores 2.1 mm deep in the corners, 4 mm from the edges")
            self.spec("cq_example", "CadQuery examples: A Parametric Bearing Pillow Block", t,
                      [load("recipe-plate"), j("createBox", w=30, d=40, h=10, x=0, y=0, z=0),
                       j("hole", body="Box 1", d=22, axis="z", x=0, y=0, z=0, depth=0, cbore=0, cdepth=0),
                       j("cornerHole", body="Box 1", d=2.4, corner="all", ex=4, ey=4, depth=0, cbore=4.4, cdepth=2.1), unload("recipe-plate"),
                       ans("تم: كرسي رولمان 30 × 40 × 10 مم فيه خرم 22 مم و4 خروم 2.4 مم بـ counterbore." if ar
                           else "Done: a 30 x 40 x 10 mm pillow block with a 22 mm bore and four 2.4 mm counterbored holes.")])


def main(argv):
    out = argv[0]; seed = int(argv[argv.index("--seed") + 1]) if "--seed" in argv else 7
    g = G(seed)
    for step in (g.washers, g.bearings, g.bolts, g.nuts, g.bolt_nut, g.plates, g.cadquery): step()
    with open(out, "w", encoding="utf-8") as fo:
        for s in g.out: fo.write(json.dumps(s, ensure_ascii=False) + "\n")
    print("specs:", len(g.out), g.n)


if __name__ == "__main__":
    main(sys.argv[1:])

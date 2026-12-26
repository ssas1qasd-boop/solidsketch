#!/usr/bin/env python3
"""Stage 6 (owner 2026-12-26): gold specs for the scene tools (smooth, fieldLine, groove, ringGroove, opening, mountain,
material, studioView, lens), same format as specs.py. The LAST English and the LAST Arabic phrasing of every case are kept
for the test questions (--test) and never used for training. Usage: specs_scene.py <out.jsonl> [--per N] [--test] [--seed S]"""
import json, random, sys
from specs import GRID, f, j, ans

r = random.Random(0); TEST = False


def pick(en, ar):
    a = r.random() < .5; l = ar if a else en
    return a, (l[-1] if TEST else r.choice(l[:-1]))


def box():
    w = r.choice(GRID); d = r.choice(GRID); h = r.choice([20, 24, 30, 36, 40, 48, 50, 60])
    name = "Box 1"
    return name, w, d, h, [[name, -w / 2, -d / 2, 0, w / 2, d / 2, h]]


def n(v): return int(v) if v == int(v) else round(v, 3)
def pts(l): return "، ".join("(%s)" % ",".join(f(c) for c in p) for p in l)
def pe(l): return ", ".join("(%s)" % ", ".join(f(c) for c in p) for p in l)
def done(ar, en, a): return ans(("تم: " + a) if ar else ("Done: " + en))


def smooth():
    b, w, d, h, sc = box(); pc = r.choice([20, 30, 40, 50, 60, 70, 80]); lv = r.choice([1, 2, 3])
    u = r.random()
    if u < .34:
        ar, t = pick([f"smooth {b}", f"round off the whole shape of {b}", f"make {b} smoother", f"soften every corner of the shape of {b}"],
                     [f"نعّم {b}", f"اعمل تنعيم لـ {b}", f"خلي شكل {b} ناعم", f"عايز {b} يبقى انسيابي"])
        pc, lv = 50, 2
    elif u < .67:
        ar, t = pick([f"smooth {b} by {pc}%", f"smooth {b}, strength {pc} percent", f"apply {pc}% smoothing to {b}"],
                     [f"نعّم {b} بنسبة {pc}%", f"تنعيم {pc} في المية لـ {b}", f"عايز {b} متنعم بقوة {pc}%"])
        lv = 2
    else:
        ar, t = pick([f"smooth {b} by {pc}% at level {lv}", f"smoothing level {lv}, {pc}% on {b}", f"{b}: smooth {pc}%, level {lv}"],
                     [f"نعّم {b} بنسبة {pc}% مستوى {lv}", f"تنعيم مستوى {lv} بنسبة {pc}% على {b}", f"{b} تنعيم {pc}% ومستوى {lv}"])
    return t, sc, [j("smooth", body=b, amount=n(pc / 100), level=lv), done(ar, f"{b} is smoothed {pc}%.", f"{b} اتنعّم بنسبة {pc}%.")]


def fieldLine():
    x = r.choice([20, 30, 40, 50, 60]); z = r.choice([30, 40, 50]); top = z + r.choice([10, 20, 30]); th = r.choice([1, 2, 3, 4])
    p = [[-x, 0, z], [0, 0, top], [x, 0, z]]
    if r.random() < .4: p = [[0, -x, z], [0, 0, top], [0, x, z], [0, x + 20, z - 10]]
    threads, spread, arrow = 2, 0, False; e = a = ""
    u = r.random()
    if u < .3: arrow = True; e = " with an arrow"; a = " بسهم"
    elif u < .6:
        threads = r.choice([0, 3, 4, 5, 6]); spread = r.choice([2, 3, 4, 5, 6])
        e = f", {threads} extra threads spread {spread} mm"; a = f" ومعاه {threads} خيوط متفرقة {spread} مم"
    ar, t = pick([f"draw a field line through {pe(p)}, {th} mm thick{e}", f"add a glowing line, thickness {th} mm, through the points {pe(p)}{e}",
                  f"field line of thickness {th} passing {pe(p)}{e}", f"I want a magnetic field line {th} mm thick along {pe(p)}{e}"],
                 [f"ارسم خط مجال يمر بالنقط {pts(p)} تخانته {th} مم{a}", f"ضيف خط متوهج سمكه {th} مم على النقط {pts(p)}{a}",
                  f"خط مجال سمك {th} من خلال {pts(p)}{a}", f"عايز خط مجال مغناطيسي تخين {th} مم ماشي على {pts(p)}{a}"])
    return t, [], [j("fieldLine", points=p, thickness=th, threads=threads, spread=spread, arrow=arrow),
                   done(ar, "the field line is drawn.", "خط المجال اترسم.")]


def groove():
    b, w, d, h, sc = box(); gw = r.choice([1, 2, 3, 4, 5]); x = int(w * .3); y = int(d * .3)
    u = r.random()
    if u < .5:
        along = r.choice("xy"); v = x if along == "x" else y
        p = [[-v, 0, h], [v, 0, h]] if along == "x" else [[0, -v, h], [0, v, h]]
        ar, t = pick([f"cut a {gw} mm groove on the top of {b} from {along} {-v} to {along} {v}", f"groove {gw} wide along {along} on top of {b}, {along} from {-v} to {v}",
                      f"engrave a seam {gw} mm wide on {b}'s top face between {along}={-v} and {along}={v}", f"I need a straight channel, width {gw}, on top of {b}, running {along} {-v} to {v}"],
                     [f"اعمل مجرى عرضه {gw} مم على وش {b} من {along} {-v} لحد {along} {v}", f"احفر خط عرض {gw} على سطح {b} في اتجاه {along} من {-v} إلى {v}",
                      f"عايز مجرى {gw} مم فوق {b} بين {along}={-v} و {along}={v}", f"شق قناة مستقيمة عرضها {gw} في أعلى {b} من {-v} لـ {v} على {along}"])
        closed = False
    else:
        p = [[-x, -y, h], [x, -y, h], [x, y, h], [-x, y, h]]; closed = True
        ar, t = pick([f"cut a {gw} mm rectangular groove {2 * x} x {2 * y} in the middle of the top of {b}", f"panel line {gw} wide on top of {b}: a centred {2 * x} by {2 * y} rectangle",
                      f"engrave a closed seam, {2 * x} x {2 * y}, width {gw}, centred on {b}'s top", f"draw a {gw} mm groove frame of {2 * x} x {2 * y} on the top of {b}"],
                     [f"اعمل مجرى مستطيل {2 * x} × {2 * y} بعرض {gw} مم في نص وش {b}", f"خط لوح عرضه {gw} على سطح {b} على شكل مستطيل {2 * x} في {2 * y} في النص",
                      f"احفر إطار {2 * x} × {2 * y} عرض {gw} في منتصف أعلى {b}", f"عايز برواز محفور {2 * x} في {2 * y} تخانته {gw} فوق {b}"])
    return t, sc, [j("groove", body=b, path=p, width=gw, closed=closed), done(ar, f"the groove is cut on {b}.", f"المجرى اتعمل على {b}.")]


def ringGroove():
    b, w, d, h, sc = box(); gw = r.choice([1, 2, 3, 4, 5]); ax = r.choice("xyz")
    size = {"x": w, "y": d, "z": h}[ax]; at = r.choice([0, int(size * .25), -int(size * .25)]) if ax != "z" else int(h / 2)
    ar, t = pick([f"cut a {gw} mm groove all around {b} at {ax} = {at}", f"ring groove {gw} wide round {b} where {ax} is {at}",
                  f"put a belt-like groove of width {gw} on {b} at {ax}={at}", f"I want {b} scored all the way round at {ax} = {at}, {gw} mm wide"],
                 [f"اعمل مجرى حوالين {b} كله عند {ax} = {at} بعرض {gw} مم", f"حزّ دايري عرضه {gw} حوالين {b} عند {ax}={at}",
                  f"مجرى لافف على {b} عند {ax} = {at} عرض {gw}", f"عايز خط محفور يلف على {b} كله عند {ax}={at} تخانته {gw} مم"])
    return t, sc, [j("ringGroove", body=b, axis=ax, at=at, width=gw), done(ar, f"the groove goes all round {b}.", f"المجرى لف حوالين {b}.")]


def opening():
    b, w, d, h, sc = box(); ow = int(w * r.choice([.3, .4, .5])); od = int(d * r.choice([.3, .4, .5])); dep = r.choice([2, 3, 4, 5, 6, 8])
    x, y = ow / 2, od / 2; p = [[n(-x), n(-y), h], [n(x), n(-y), h], [n(x), n(y), h], [n(-x), n(y), h]]
    slope = r.choice([.1, .1, .2, .3, .5]); e = a = ""
    if slope != .1: e = f", wall slope {f(slope)}"; a = f" وميل الحواف {f(slope)}"
    if r.random() < .7:
        ar, t = pick([f"cut a window {ow} x {od} mm, {dep} mm deep, in the middle of the top of {b}{e}", f"add a vent opening {ow} by {od}, depth {dep}, centred on top of {b}{e}",
                      f"sink a hatch of {ow} x {od} by {dep} mm into the top centre of {b}{e}", f"I need a {ow} x {od} recess, {dep} deep, at the centre of {b}'s top{e}"],
                     [f"اعمل شباك {ow} × {od} مم بعمق {dep} مم في نص وش {b}{a}", f"ضيف فتحة تهوية {ow} في {od} عمقها {dep} في وسط أعلى {b}{a}",
                      f"فتحة {ow} × {od} غاطسة {dep} مم في منتصف سطح {b}{a}", f"عايز تجويف {ow} في {od} بعمق {dep} في نص {b} من فوق{a}"])
        m = done(ar, f"the opening is {dep} mm deep.", f"الفتحة بعمق {dep} مم.")
    else:
        ar, t = pick([f"raise a pad {ow} x {od} mm, {dep} mm high, in the middle of the top of {b}{e}", f"add a raised hatch cover {ow} by {od}, {dep} high, centred on {b}{e}",
                      f"put a {ow} x {od} platform {dep} mm proud on the top centre of {b}{e}", f"I want a bump plate {ow} x {od} standing {dep} mm above the middle of {b}{e}"],
                     [f"اعمل لوح بارز {ow} × {od} مم ارتفاعه {dep} مم في نص وش {b}{a}", f"ضيف غطا بارز {ow} في {od} طالع {dep} في وسط {b}{a}",
                      f"قاعدة {ow} × {od} مرتفعة {dep} مم في منتصف سطح {b}{a}", f"عايز بروز مسطح {ow} في {od} عالي {dep} في نص {b} من فوق{a}"])
        m = done(ar, f"the pad is raised {dep} mm.", f"اللوح بارز {dep} مم."); dep = -dep
    return t, sc, [j("opening", body=b, outline=p, depth=dep, slope=slope), m]


def mountain():
    w = r.choice([80, 90, 100, 110, 120, 140, 160]); d = r.choice([60, 70, 80, 90, 100]); h = r.choice([5, 8, 10, 12]); b = "Box 1"
    sc = [[b, -w / 2, -d / 2, 0, w / 2, d / 2, h]]
    x = int(w * .3); mh = r.choice([10, 15, 20, 25, 30]); mw = r.choice([20, 30, 40, 50]); rough, e, a = .35, "", ""
    u = r.random()
    if u < .2: rough, e, a = .1, ", smooth slopes", "، وسفوحه ناعمة"
    elif u < .4: rough, e, a = .7, ", very rocky", "، وصخري جدا"
    if r.random() < .5:
        p = [[-x, 0, mh], [x, 0, mh]]
        ar, t = pick([f"make a mountain on {b} with a ridge from x {-x} to x {x}, {mh} mm high and {mw} mm wide{e}",
                      f"raise a mountain ridge on top of {b}, {mh} high, {mw} wide, from x={-x} to x={x}{e}",
                      f"on {b} build a ridge {2 * x} long along x, height {mh}, width {mw}{e}", f"I want terrain on {b}: one ridge x {-x}..{x}, {mh} tall, {mw} broad{e}"],
                     [f"اعمل جبل على {b} قمته من x {-x} لحد x {x} ارتفاعه {mh} مم وعرضه {mw} مم{a}", f"ارفع سلسلة جبل فوق {b} ارتفاع {mh} وعرض {mw} من x={-x} إلى x={x}{a}",
                      f"على {b} اعمل جبل طوله {2 * x} في اتجاه x وارتفاعه {mh} وعرضه {mw}{a}", f"عايز تضاريس على {b}: قمة واحدة من {-x} لـ {x}، علوها {mh} وعرضها {mw}{a}"])
    else:
        h2 = r.choice([v for v in [10, 15, 20, 25, 30] if v != mh]); p = [[-x, 0, mh], [0, 0, h2], [x, 0, mh]]
        ar, t = pick([f"mountain on {b}: ridge points {pe([[c[0], c[1]] for c in p])} with heights {mh}, {h2}, {mh}, width {mw}{e}",
                      f"make a mountain on {b} through {pe(p)} (x, y, height), {mw} mm wide{e}",
                      f"build a peak line on {b} with x,y,height = {pe(p)} and width {mw}{e}", f"terrain ridge on {b}, points with their heights {pe(p)}, {mw} wide{e}"],
                     [f"جبل على {b}: نقط القمة {pts([[c[0], c[1]] for c in p])} وارتفاعاتها {mh}، {h2}، {mh} وعرضه {mw}{a}", f"اعمل جبل على {b} يمر بـ {pts(p)} (x, y, الارتفاع) وعرضه {mw} مم{a}",
                      f"خط قمم على {b} بالقيم x,y,ارتفاع = {pts(p)} وعرض {mw}{a}", f"تضاريس على {b} بالنقط وارتفاعها {pts(p)} بعرض {mw}{a}"])
    return t, sc, [j("mountain", body=b, ridge=p, width=mw, rough=rough), done(ar, f"the mountain is on {b}.", f"الجبل اتعمل على {b}.")]


def material():
    b, w, d, h, sc = box(); m = r.choice(["glow", "graphite", "blueGlass"])
    words = {"glow": (["glow", "glowing", "light-emitting"], ["متوهج", "مضيء", "بينور"]), "graphite": (["graphite", "graphite-coloured", "dark graphite"], ["جرافيت", "خامة جرافيت", "رمادي جرافيت"]),
             "blueGlass": (["blue glass", "blue-glass", "tinted blue glass"], ["زجاج أزرق", "قزاز أزرق", "زجاجي أزرق"])}[m]
    e = r.choice(words[0]); a = r.choice(words[1])
    ar, t = pick([f"make {b} {e}", f"set the material of {b} to {e}", f"give {b} a {e} look", f"change {b} so it is {e}"],
                 [f"خلي {b} {a}", f"غير خامة {b} إلى {a}", f"ادي {b} شكل {a}", f"عايز {b} يبقى {a}"])
    return t, sc, [j("material", body=b, mat=m), done(ar, f"{b} is now {words[0][0]}.", f"{b} بقى {words[1][0]}.")]


def studioView():
    on = r.random() < .65; b, w, d, h, sc = box()
    if on:
        ar, t = pick(["turn on studio view", "show me the studio view", "switch to the studio view", "show all edges on a dark background", "I want the dark background with every edge"],
                     ["شغل عرض الاستوديو", "وريني وضع الاستوديو", "حوّل لعرض الاستوديو", "اعرض كل الحواف على خلفية غامقة", "عايز الخلفية السودا وكل الخطوط ظاهرة"])
    else:
        ar, t = pick(["turn off studio view", "leave the studio view", "switch the studio view off", "back to the normal view from studio", "I am done with the dark studio background"],
                     ["اقفل عرض الاستوديو", "اخرج من وضع الاستوديو", "الغي الاستوديو", "رجّع العرض العادي بدل الاستوديو", "مش عايز خلفية الاستوديو الغامقة"])
    return t, sc, [j("studioView", on=on), done(ar, f"studio view is {'on' if on else 'off'}.", "عرض الاستوديو " + ("اشتغل." if on else "اتقفل."))]


def lens():
    k = r.choice(["normal", "wide", "veryWide"]); b, w, d, h, sc = box()
    en = {"normal": ["use the normal lens", "set the camera back to a normal lens", "normal camera angle please", "switch the lens to normal", "I want the ordinary lens again"],
          "wide": ["use a wide lens", "set the camera to wide angle", "wide-angle view please", "switch the lens to wide", "I want a wider camera lens"],
          "veryWide": ["use a very wide lens", "set the camera to ultra wide", "very wide angle view please", "switch the lens to very wide", "I want the widest camera lens"]}[k]
    arw = {"normal": ["استخدم العدسة العادية", "رجّع الكاميرا للعدسة العادية", "زاوية كاميرا عادية", "حوّل العدسة لعادية", "عايز العدسة الطبيعية تاني"],
           "wide": ["استخدم عدسة واسعة", "خلي الكاميرا زاوية واسعة", "عرض بعدسة واسعة", "حوّل العدسة لواسعة", "عايز عدسة أوسع"],
           "veryWide": ["استخدم عدسة واسعة جدا", "خلي الكاميرا زاوية واسعة قوي", "عرض بعدسة واسعة جدا", "حوّل العدسة لواسعة جدا", "عايز أوسع عدسة للكاميرا"]}[k]
    ar, t = pick(en, arw)
    return t, sc, [j("lens", kind=k), done(ar, f"the lens is {'very wide' if k == 'veryWide' else k}.", "العدسة بقت " + {"normal": "عادية.", "wide": "واسعة.", "veryWide": "واسعة جدا."}[k])]


CASES = [smooth, fieldLine, groove, ringGroove, opening, mountain, material, studioView, lens]


def build(per, test, seed):
    global r, TEST
    r = random.Random(seed); TEST = test; out = []; seen = set()
    for fn in CASES:
        k = 0
        for _ in range(per * 30):
            if k >= per: break
            t, sc, say = fn()
            key = (t, json.dumps(sc))
            if key in seen: continue
            seen.add(key); k += 1
            out.append({"id": "s6-%s%s-%04d" % (fn.__name__, "T" if test else "", k), "kind": fn.__name__, "task": t, "say": say, "w0": [], "scene": sc, "expect": "done"})
    return out


if __name__ == "__main__":
    a = sys.argv; arg = lambda k, d: int(a[a.index(k) + 1]) if k in a else d
    test = "--test" in a
    rows = build(arg("--per", 30 if test else 200), test, arg("--seed", 99 if test else 6))
    open(a[1], "w", encoding="utf-8").write("".join(json.dumps(x, ensure_ascii=False) + "\n" for x in rows))
    import collections; print("scene specs", len(rows), dict(collections.Counter(x["kind"] for x in rows)))

import glob, os, math
from reportlab.pdfgen import canvas
from reportlab.lib.pagesizes import A4
from reportlab.lib.units import mm
from reportlab.lib import colors
from reportlab.lib.utils import simpleSplit
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont

F = os.path.dirname(glob.glob('/usr/share/fonts/**/FiraSans-Regular.ttf', recursive=True)[0]) + '/'
for n, f in [('Fira', 'FiraSans-Regular'), ('Fira-SB', 'FiraSans-SemiBold'), ('Fira-B', 'FiraSans-Bold')]:
    pdfmetrics.registerFont(TTFont(n, F + f + '.ttf'))
W, H = A4; L = 18 * mm; R = W - 18 * mm
BLUE = colors.HexColor('#2F6FDF'); INK = colors.HexColor('#1D2330'); GREY = colors.HexColor('#5B6475')
DIM = colors.HexColor('#B4462A'); CL = colors.HexColor('#3C7D3C'); LINE = colors.HexColor('#D5DAE2')
HATCH = colors.HexColor('#C9D3E3')
c = canvas.Canvas('Bolt_M12_drawing.pdf', pagesize=A4)
c.setTitle('Bolt M12 x 80 + Nut M12 · drawing BN-M12-01')
page = [0]

def head(title, sub):
    page[0] += 1
    c.setFillColor(BLUE); c.rect(0, H - 8 * mm, W, 8 * mm, fill=1, stroke=0)
    c.setFont('Fira-SB', 9.5); c.drawString(L, H - 16 * mm, f'Drawing BN-M12-01 · Sheet {page[0]} · {sub}')
    c.setFillColor(INK); c.setFont('Fira-B', 17); c.drawString(L, H - 27 * mm, title)
    c.setFont('Fira', 8.5); c.setFillColor(GREY)
    c.drawString(L, 12 * mm, 'SolidSketch · Bolt M12 × 80 with nut'); c.drawRightString(R, 12 * mm, str(page[0]))

def panel(x, y, w, h, label):
    c.setStrokeColor(LINE); c.setLineWidth(0.8); c.roundRect(x, y, w, h, 3 * mm)
    c.setFillColor(INK); c.setFont('Fira-SB', 11); c.drawString(x + 5 * mm, y + h - 8 * mm, label)

class V:  # a view: model mm -> page points
    def __init__(s, ox, oy, sc): s.ox, s.oy, s.sc = ox, oy, sc
    def p(s, x, y): return s.ox + x * s.sc * mm, s.oy + y * s.sc * mm
    def line(s, x1, y1, x2, y2, w=1.1, col=INK, dash=None):
        c.setStrokeColor(col); c.setLineWidth(w); c.setDash(*(dash or ([], 0)))
        a, b = s.p(x1, y1); d, e = s.p(x2, y2); c.line(a, b, d, e); c.setDash([], 0)
    def poly(s, pts, w=1.1, col=INK, fill=None, close=True):
        pa = c.beginPath(); a = s.p(*pts[0]); pa.moveTo(*a)
        for q in pts[1:]: pa.lineTo(*s.p(*q))
        if close: pa.close()
        c.setStrokeColor(col); c.setLineWidth(w)
        if fill: c.setFillColor(fill)
        c.drawPath(pa, stroke=1, fill=1 if fill else 0)
    def circle(s, x, y, r, w=1.1, col=INK, dash=None):
        c.setStrokeColor(col); c.setLineWidth(w); c.setDash(*(dash or ([], 0)))
        a, b = s.p(x, y); c.circle(a, b, r * s.sc * mm); c.setDash([], 0)
    def center(s, x1, y1, x2, y2): s.line(x1, y1, x2, y2, 0.5, CL, ([6, 2, 1, 2], 0))
    def text(s, x, y, t, size=8.5, col=DIM, align='c', font='Fira'):
        a, b = s.p(x, y); c.setFillColor(col); c.setFont(font, size)
        {'c': c.drawCentredString, 'l': c.drawString, 'r': c.drawRightString}[align](a, b, t)
    def arrow(s, x, y, ang, size=2.2):
        a, b = s.p(x, y); k = size * mm / 1.0
        p1 = (a + k * math.cos(ang + 0.32), b + k * math.sin(ang + 0.32))
        p2 = (a + k * math.cos(ang - 0.32), b + k * math.sin(ang - 0.32))
        pa = c.beginPath(); pa.moveTo(a, b); pa.lineTo(*p1); pa.lineTo(*p2); pa.close()
        c.setFillColor(DIM); c.setStrokeColor(DIM); c.drawPath(pa, fill=1, stroke=0)
    def hdim(s, x1, x2, y, t, ext_from=None):
        if ext_from is not None:
            for xx in (x1, x2): s.line(xx, ext_from, xx, y + (0.8 if y > ext_from else -0.8) / s.sc * 2, 0.4, DIM)
        s.line(x1, y, x2, y, 0.5, DIM); s.arrow(x1, y, 0); s.arrow(x2, y, math.pi)
        s.text((x1 + x2) / 2, y + 1.2 / s.sc * 1.5, t)
    def vdim(s, x, y1, y2, t, ext_from=None, side='l'):
        if ext_from is not None:
            for yy in (y1, y2): s.line(ext_from, yy, x + (-0.8 if x < ext_from else 0.8) / s.sc * 2, yy, 0.4, DIM)
        s.line(x, y1, x, y2, 0.5, DIM); s.arrow(x, y1, math.pi / 2); s.arrow(x, y2, -math.pi / 2)
        a, b = s.p(x, (y1 + y2) / 2); c.saveState(); c.translate(a - 1.6 * mm, b); c.rotate(90)
        c.setFillColor(DIM); c.setFont('Fira', 8.5); c.drawCentredString(0, 0, t); c.restoreState()
    def leader(s, x, y, tx, ty, t, align='l'):
        s.line(x, y, tx, ty, 0.5, DIM); s.arrow(x, y, math.atan2(ty - y, tx - x))
        s.line(tx, ty, tx + (8 if align == 'l' else -8) / s.sc, ty, 0.5, DIM)
        s.text(tx + (1 if align == 'l' else -1) / s.sc, ty + 0.8 / s.sc, t, align=align)
    def hatch(s, x1, y1, x2, y2, step=1.0):
        c.saveState(); pa = c.beginPath(); a = s.p(x1, y1); b = s.p(x2, y2)
        pa.rect(a[0], a[1], b[0] - a[0], b[1] - a[1]); c.clipPath(pa, stroke=0)
        c.setStrokeColor(colors.HexColor('#7D8BA3')); c.setLineWidth(0.4)
        span = (x2 - x1) + (y2 - y1); t = -abs(y2 - y1)
        while t < span:
            s.line(x1 + t, y1, x1 + t + (y2 - y1), y2, 0.4, colors.HexColor('#7D8BA3')); t += step
        c.restoreState()

AF, AC = 19.0, 2 * 19 / math.sqrt(3)  # 21.94
RC = AC / 2

def bolt_front(v, show_nut=False):
    # head (across corners shown), axis along +x, head top at x=-8
    v.poly([(-8, -RC + 0.0), (0, -RC), (0, RC), (-8, RC)], fill=colors.white)
    for yy in (RC / 2, -RC / 2): v.line(-8, yy, 0, yy, 1.0)
    for sgn in (1, -1):  # 30 deg chamfer traces at the head top
        v.line(-8, sgn * 9.5, -7.15, sgn * RC, 0.9)
    # shank
    v.poly([(0, 6), (78.5, 6), (80, 4.5), (80, -4.5), (78.5, -6), (0, -6)], fill=colors.white)
    v.line(78.5, 6, 78.5, -6, 0.6)
    v.line(20, 6, 20, -6, 1.1)  # thread end
    for yy in (5, -5): v.line(20, yy, 79.0, yy, 0.5)  # minor dia (thin)
    if show_nut:
        v.poly([(40, -RC), (47, -RC), (47, RC), (40, RC)], fill=colors.HexColor('#F3E9F7'))
        for yy in (RC / 2, -RC / 2): v.line(40, yy, 47, yy, 1.0)
        for sgn in (1, -1):
            v.line(40, sgn * 9.5, 40.85, sgn * RC, 0.9); v.line(47, sgn * 9.5, 46.15, sgn * RC, 0.9)
    v.center(-12, 0, 85, 0)

# ---------------- Sheet 1: title + assembly ----------------
head('Bolt M12 × 80 with nut M12', 'Title block and assembly')
c.setFont('Fira', 9.5); c.setFillColor(GREY)
for i, s in enumerate(['Hexagon head bolt M12 × 1.75 × 80 (thread length 60) and hexagon nut M12, modelled in SolidSketch in 10 steps.',
                       'The nut is threaded by subtracting the bolt (real threads). All dimensions in mm. Axis of the bolt = Z; z = 0 is the',
                       'bearing face of the head (head top at z = −8, bolt end at z = 80).']):
    c.drawString(L, H - 34 * mm - i * 12, s)
# title block
y0 = H - 92 * mm; panel(L, y0, R - L, 40 * mm, 'Title block')
cells = [('DWG NO.', 'BN-M12-01'), ('SCALE', '1.5:1 (screen)'), ('UNITS', 'mm'), ('MATERIAL', 'Steel 8.8 / nut 8'),
         ('PROJECTION', '1st angle'), ('THREAD', 'M12 × 1.75 RH'), ('TOLERANCE', 'ISO 2768-m'), ('REV', 'A')]
for i, (k, val) in enumerate(cells):
    x = L + 5 * mm + (i % 4) * 43 * mm; y = y0 + 22 * mm - (i // 4) * 13 * mm
    c.setFillColor(GREY); c.setFont('Fira', 7.5); c.drawString(x, y + 5 * mm, k)
    c.setFillColor(INK); c.setFont('Fira-SB', 10.5); c.drawString(x, y, val)
# assembly view
y1 = y0 - 105 * mm; panel(L, y1, R - L, 100 * mm, 'Assembly · front view (nut at z = 40)')
v = V(L + 22 * mm, y1 + 48 * mm, 1.45)
bolt_front(v, show_nut=True)
v.hdim(-8, 80, -RC - 7, '88 (overall)', ext_from=-RC)
v.hdim(0, 40, RC + 6, '40', ext_from=RC)
v.hdim(40, 47, RC + 12, '7', ext_from=RC)
v.text(-4, RC + 2, '1', 10, INK, font='Fira-B'); v.text(60, 9, '1 · Bolt', 8.5, INK, align='l')
v.text(43.5, -RC - 3, '2', 10, INK, font='Fira-B')
# parts list
y2 = y1 - 52 * mm; panel(L, y2, R - L, 47 * mm, 'Parts list')
hdr = ['N', 'Part', 'Size', 'Material', 'Qty', 'Volume mm³']
rows = [['1', 'Hexagon head bolt', 'M12 × 1.75 × 80, b = 60, s = 19, k = 8', 'Steel 8.8', '1', '10,789.5'],
        ['2', 'Hexagon nut', 'M12 × 1.75, s = 19, m = 7', 'Steel 8', '1', '1,464.6']]
xs = [5, 13, 50, 118, 138, 150]
c.setFont('Fira-SB', 9); c.setFillColor(GREY)
for xx, t in zip(xs, hdr): c.drawString(L + xx * mm, y2 + 30 * mm, t)
c.setFont('Fira', 9.5); c.setFillColor(INK)
for j, r in enumerate(rows):
    for xx, t in zip(xs, r): c.drawString(L + xx * mm, y2 + (21 - j * 9) * mm, t)
c.showPage()

# ---------------- Sheet 2: bolt front view ----------------
head('Part 1 · Bolt M12 × 80', 'Front view')
y1 = H - 150 * mm; panel(L, y1, R - L, 115 * mm, 'Front view (elevation)')
v = V(L + 22 * mm, y1 + 55 * mm, 1.5)
bolt_front(v)
v.hdim(0, 80, -RC - 6, '80', ext_from=-6)
v.hdim(-8, 0, -RC - 6, 'k 8', ext_from=-RC)
v.hdim(20, 80, RC + 6, 'b 60 (thread length)', ext_from=6)
v.vdim(10, -6, 6, 'Ø12')
v.vdim(-14, -RC, RC, '(21.94)', ext_from=-8)
v.leader(70, 6, 60, RC + 0.5, 'M12 × 1.75 RH', 'r')
v.leader(79.3, -5.3, 84, -RC - 2, '1.5 × 45°', 'l')
v.leader(-7.6, 10.2, -2, RC + 9, '30° chamfer from Ø19', 'l')
c.setFont('Fira', 9.5); c.setFillColor(GREY)
notes = ['Thread drawn the usual way: thick line = major diameter Ø12, thin line = minor diameter Ø10 (root of this model).',
         'The thread runs from the bolt end back 60 mm (z = 20 to 80). The shank from z = 0 to 20 stays plain Ø12.',
         'Across corners (21.94) is a reference dimension: it follows from s = 19.']
for i, s in enumerate(notes): c.drawString(L, y1 - 8 * mm - i * 12, s)
c.showPage()

# ---------------- Sheet 3: view A + detail B ----------------
head('Part 1 · Bolt: head and thread', 'View A and detail B')
y1 = H - 125 * mm; panel(L, y1, (R - L) / 2 - 3 * mm, 90 * mm, 'View A (from the head top)')
v = V(L + (R - L) / 4 - 1.5 * mm, y1 + 40 * mm, 2.2)
hexp = [(RC * math.cos(math.radians(a)), RC * math.sin(math.radians(a))) for a in range(0, 360, 60)]
v.poly(hexp, fill=colors.white); v.circle(0, 0, 9.5, 0.6); v.circle(0, 0, 6, 0.6, dash=([3, 2], 0))
v.center(-14, 0, 14, 0); v.center(0, -12, 0, 12)
v.vdim(RC + 3, -9.5, 9.5, 's 19 (AF)', ext_from=RC / 2)
v.hdim(-RC, RC, -13.5, '(21.94) AC', ext_from=0)
v.leader(-6.7, 6.7, -12, 14, 'Ø19 (chamfer start)', 'l')
x2 = L + (R - L) / 2 + 3 * mm
panel(x2, y1, (R - L) / 2 - 3 * mm, 90 * mm, 'Detail B · thread profile (enlarged)')
v = V(x2 + 6 * mm, y1 + 28 * mm, 13)
P, D, half = 1.75, 1.0, 1.0 * math.tan(math.radians(30))  # half width at the crest = 0.577
pts = [(0, 1.6)]; x = 0.3
prof = [(0, D)]
xg = 0.3
for k in range(3):
    prof += [(xg, D), (xg + half, 0), (xg + 2 * half, D)]; xg += P
prof += [(xg, D), (xg, -1.2), (0, -1.2)]
v.poly(prof, 1.1, fill=colors.HexColor('#DCE6F7'))
v.line(-0.3, D, xg + 0.3, D, 0.4, CL, ([4, 2], 0)); v.line(-0.3, 0, xg + 0.3, 0, 0.4, CL, ([4, 2], 0))
v.text(xg + 0.15, D + 0.08, 'Ø12', 7.5, CL, 'l'); v.text(xg + 0.15, 0.08, 'Ø10', 7.5, CL, 'l')
v.hdim(0.3 + half, 0.3 + half + P, D + 1.35, 'P 1.75')
v.vdim(-0.25, 0, D, '1.0')
v.text(0.3 + P + half, D - 0.45, '60°', 8.5)
v.hdim(0.3 + 2 * half, 0.3 + P, D + 0.55, '0.6')
v.text(2.5, -0.9, 'bolt core', 7.5, GREY)
c.setFont('Fira', 9.5); c.setFillColor(GREY)
notes = ['Thread M12 × 1.75, right hand, symmetric 60° V. Pitch 1.75, depth 1.0 (Ø12 to Ø10), crest flat 0.6 (1.75 − 2 × 0.577).',
         'The cutting profile in the model is the same V drawn 1.6 high (0.6 above Ø12 as run-out), swept by a helical revolve:',
         'height −60 from the bolt end, 60 / 1.75 = 34.3 turns.',
         'Head: s = 19 across flats, k = 8; the top edge has a 30° chamfer that starts on Ø19 and runs out at the corners.']
for i, s in enumerate(notes): c.drawString(L, y1 - 8 * mm - i * 12, s)
c.showPage()

# ---------------- Sheet 4: nut ----------------
head('Part 2 · Nut M12', 'End view and section A-A')
y1 = H - 125 * mm; w2 = (R - L) / 2 - 3 * mm
panel(L, y1, w2, 90 * mm, 'End view')
v = V(L + w2 / 2, y1 + 40 * mm, 2.2)
v.poly(hexp, fill=colors.white); v.circle(0, 0, 9.5, 0.6); v.circle(0, 0, 5.05, 1.1)
c.setStrokeColor(INK); c.setLineWidth(0.5); a, b = v.p(0, 0); c.arc(a - 6 * 2.2 * mm, b - 6 * 2.2 * mm, a + 6 * 2.2 * mm, b + 6 * 2.2 * mm, 10, 270)
v.center(-14, 0, 14, 0); v.center(0, -12, 0, 12)
v.line(0, -13.5, 0, -12.2, 1.4); v.line(0, 12.2, 0, 13.5, 1.4); v.text(1.2, 12.6, 'A', 9, INK, 'l', 'Fira-B'); v.text(1.2, -13.4, 'A', 9, INK, 'l', 'Fira-B')
v.vdim(RC + 3, -9.5, 9.5, 's 19', ext_from=RC / 2)
v.leader(3.6, -3.6, 9, -14, 'M12 × 1.75', 'l')
panel(L + w2 + 6 * mm, y1, w2, 90 * mm, 'Section A-A (across corners)')
v = V(L + w2 + 6 * mm + w2 / 2 - 7 * 2.2 * mm / 2, y1 + 40 * mm, 2.2)
for sgn in (1, -1):
    outline = [(0, sgn * 5.05), (0, sgn * 9.5), (0.85, sgn * RC), (6.15, sgn * RC), (7, sgn * 9.5), (7, sgn * 5.05)]
    v.poly(outline, 1.1, fill=HATCH)
    v.line(0, sgn * 6, 7, sgn * 6, 0.5)
v.center(-3, 0, 10, 0)
v.hdim(0, 7, -RC - 4, 'm 7', ext_from=-RC)
v.vdim(-3, -5.05, 5.05, 'Ø10.1')
v.vdim(10.5, -RC, RC, '(21.94)', ext_from=7)
v.leader(0.4, 10.2, -4, RC + 4, '30° from Ø19, both faces', 'l')
c.setFont('Fira', 9.5); c.setFillColor(GREY)
notes = ['Nut: s = 19 across flats, m = 7. Drill Ø10.1 through, then threaded M12 × 1.75 by subtracting the bolt (keep originals),',
         'so the internal thread is the exact mate of the bolt thread. Both faces have the 30° chamfer from Ø19.',
         'Hatched = material (section across corners). Thin line = the thread major diameter Ø12 inside the nut.']
for i, s in enumerate(notes): c.drawString(L, y1 - 8 * mm - i * 12, s)
c.showPage()

# ---------------- Sheet 5: additional data + check ----------------
head('Additional data and check values', 'Additional data')
rows = [('Axis and origin', 'Bolt axis = Z. z = 0 on the head bearing face; head top z = −8; bolt end z = 80. The head and the nut have a flat at ±Y (s = 19 along Y, corners along X).'),
        ('Head', 'Regular hexagon s = 19 (across corners 21.94), height k = 8, from z = −8 to 0. 30° chamfer on the top edge, starting on Ø19 at z = −8, reaching the corners at z ≈ −7.15.'),
        ('Shank', 'Ø12 from z = 0 to 80. End chamfer 1.5 × 45° (Ø12 at z = 78.5 to Ø9 at z = 80).'),
        ('Thread', 'M12 × 1.75 RH, length 60 from the end (z = 20 to 80). Symmetric 60° V, depth 1.0, root Ø10.0, crest flat 0.6. Built as a helical revolve of the V (drawn 1.6 high) with height −60 = 34.3 turns, subtracted.'),
        ('Nut', 'Hexagon s = 19, m = 7, from z = 40 to 47 (built 10 mm out, then moved to 40). Hole Ø10.1, 30° chamfer from Ø19 on both faces, threaded by subtracting the bolt with "keep originals".'),
        ('Check values', '2 bodies. Bolt: bounding box 21.94 × 19 × 88, volume 10,789.5 mm³ (≈ 84.7 g steel). Nut: 21.94 × 19 × 7, volume 1,464.6 mm³ (≈ 11.5 g). Measured on bolt-m12.ss.'),
        ('Source', 'The recording bolt.mp4 (steps 1 to 10, 2:13) and the model bolt-m12.ss saved by SolidSketch Android, 17 Nov 2026.')]
y = H - 36 * mm
for t, d in rows:
    lines = simpleSplit(d, 'Fira', 9.6, R - L - 40 * mm); hh = max(9 * mm, len(lines) * 9.6 * 1.4 + 4 * mm)
    c.setStrokeColor(LINE); c.line(L, y - hh + 2 * mm, R, y - hh + 2 * mm)
    c.setFillColor(INK); c.setFont('Fira-SB', 10); c.drawString(L, y - 3 * mm, t)
    c.setFont('Fira', 9.6); yy = y - 3 * mm
    for s in lines: c.drawString(L + 40 * mm, yy, s); yy -= 9.6 * 1.4
    y -= hh
c.showPage()

# ---------------- Sheet 6: build steps with shape -> commands ----------------
head('The 10 build steps (shape → sketch → operation)', 'Build steps')
steps = [('01', 'Head: hexagon prism s 19 × 8', 'Polygon, 6 sides, s 19, on the Top plane at the origin', 'Extrude 8 (z −8 to 0)'),
         ('02', 'Shank: cylinder Ø12 × 80', 'Circle Ø12 on the head face (z = 0), centred', 'Extrude 80, union'),
         ('03', 'End chamfer 1.5', 'none (select the end edge)', 'Chamfer 1.5'),
         ('04', 'Head chamfer 30°', 'Triangle on Side: base 2.4 on the head top, 30° side, corner at Ø19', 'Revolve 360° about Z, subtract'),
         ('05', 'Thread profile', 'V on Side: 60° symmetric, 1.6 high, tip on Ø10, pitch 1.75', 'none yet'),
         ('06', 'Thread M12 × 1.75 RH', 'the V of step 05', 'Helical revolve, height −60, 34.3 turns, subtract'),
         ('07', 'Check', 'none', 'Section view: the thread profile'),
         ('08', 'Nut: hexagon prism with hole', 'Offset plane 10 out: Polygon 6 sides s 19 + Circle Ø10.1', 'Extrude 7, then move to z = 40'),
         ('09', 'Nut chamfers 30°, both faces', 'One triangle, mirrored (2 regions)', 'Revolve 360°, subtract'),
         ('10', 'Nut thread', 'none', 'Subtract the bolt from the nut, keep originals')]
xs = [0, 10, 52, 120]; hdr = ['Step', 'Shape (from the drawing)', 'Sketch', 'Operation']
y = H - 38 * mm; c.setFont('Fira-SB', 9); c.setFillColor(GREY)
for xx, t in zip(xs, hdr): c.drawString(L + xx * mm, y, t)
y -= 4 * mm
for st in steps:
    cols = [simpleSplit(t, 'Fira', 9, wdt * mm) for t, wdt in zip(st, [9, 40, 66, 54])]
    hh = max(len(cl) for cl in cols) * 9 * 1.35 + 3 * mm
    c.setStrokeColor(LINE); c.line(L, y, R, y)
    for xx, cl in zip(xs, cols):
        yy = y - 4 * mm; c.setFillColor(INK); c.setFont('Fira', 9)
        for s in cl: c.drawString(L + xx * mm, yy, s); yy -= 9 * 1.35
    y -= hh
c.setFont('Fira', 9); c.setFillColor(GREY)
c.drawString(L, y - 6 * mm, 'Values in steps 04, 05 and 08 as typed in the recording; the result is the geometry of sheets 2 to 5.')
c.save()
print('ok')

"""SKILLS-LOOP ladder (owner 2026-12-03): small drawings, one feature more each, before the bolt. Writes NN_name.pdf (what the
model gets) and NN_name.json (ground truth for the checker only, never shown to the model). Truth volumes come from
formulas / numeric integration here, independent of sscore. Run: python3 tests/ai/ladder/gen_ladder.py (needs reportlab)."""
import json, math, os
from reportlab.pdfgen import canvas
from reportlab.lib.pagesizes import A4
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont

HERE = os.path.dirname(os.path.abspath(__file__))
pdfmetrics.registerFont(TTFont('DV', '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'))
pdfmetrics.registerFont(TTFont('DVB', '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'))
W, H = A4


def hex_area(s): return math.sqrt(3) / 2 * s * s


def hex_disk(s, R):
    """Area of a regular hexagon (across flats s) and a concentric disk of radius R."""
    a, c = s / 2, s / math.sqrt(3)
    if R <= a: return math.pi * R * R
    if R >= c: return hex_area(s)
    return math.pi * R * R - 6 * (R * R * math.acos(a / R) - a * math.sqrt(R * R - a * a))


def hex_chamfered(s, h, deg, faces, n=4000):
    """Volume of a hexagon prism with a cone chamfer starting on Ø s at `faces` of its two faces (deg to the face)."""
    v = 0.0
    for i in range(n):
        z = (i + 0.5) * h / n
        R = 1e9
        if faces >= 1: R = min(R, s / 2 + z / math.tan(math.radians(deg)))
        if faces >= 2: R = min(R, s / 2 + (h - z) / math.tan(math.radians(deg)))
        v += hex_disk(s, R) * h / n
    return v


def cyl(d, h): return math.pi * d * d / 4 * h


def end_chamfer(d, c):  # the volume a c x 45° chamfer removes from a round end
    R, r = d / 2, d / 2 - c
    return math.pi * R * R * c - math.pi * c / 3 * (R * R + R * r + r * r)


AC19 = 19 / math.cos(math.radians(30))
LADDER = [
    ("01_box", "Block 80 × 50 × 20", ["Rectangular block, length 80 (X), width 50 (Y), height 20 (Z).",
        "Base on z = 0, centred on the origin."], "Block 80 × 50 × 20", [("80", "50", "20")],
     [{"bbox": [80, 50, 20], "z": [0, 20], "volume": 80 * 50 * 20}]),
    ("02_plate_hole", "Plate 100 × 60 × 10 with a hole Ø20", ["Plate 100 (X) × 60 (Y) × 10 (Z), base on z = 0, centred on the origin.",
        "One through hole Ø20 at the centre of the plate."], "Plate 100 × 60 × 10, hole Ø20 through", [],
     [{"bbox": [100, 60, 10], "z": [0, 10], "volume": 100 * 60 * 10 - cyl(20, 10)}]),
    ("03_cylinder", "Round bar Ø40 × 60", ["Cylinder Ø40, length 60 along Z, base on z = 0, axis through the origin."],
     "Round bar Ø40 × 60", [], [{"bbox": [40, 40, 60], "z": [0, 60], "volume": cyl(40, 60)}]),
    ("04_tube", "Tube Ø40 / Ø30 × 50", ["Tube: outside Ø40, inside Ø30 (wall 5), length 50 along Z, base on z = 0, axis through the origin."],
     "Tube Ø40 × Ø30 × 50", [], [{"bbox": [40, 40, 50], "z": [0, 50], "volume": cyl(40, 50) - cyl(30, 50)}]),
    ("05_hex_prism", "Hexagon prism s 24 × 10", ["Regular hexagon prism, across flats s = 24, height 10 along Z, base on z = 0, axis Z.",
        "Flats at ±Y (s along Y), corners along X."], "Hexagon bar s = 24, h = 10", [],
     [{"bbox": [24 / math.cos(math.radians(30)), 24, 10], "z": [0, 10], "volume": hex_area(24) * 10}]),
    ("06_hex_shank", "Hexagon head s 19 × 8 with shank Ø12 × 80", ["Head: hexagon s = 19, height k = 8, from z = −8 to 0 (corners along X).",
        "Shank: Ø12, length 80, from z = 0 to 80 on the same axis. One body (head and shank joined). No chamfers, no thread."],
     "Head s = 19, k = 8 + shank Ø12 × 80", [],
     [{"bbox": [AC19, 19, 88], "z": [-8, 80], "volume": hex_area(19) * 8 + cyl(12, 80)}]),
    ("07_shank_chamfer", "Shank Ø12 × 80 with end chamfer 1.5 × 45°", ["Round shank Ø12, length 80 along Z, from z = 0 to 80, axis through the origin.",
        "The top end (z = 80) has a chamfer 1.5 × 45° (Ø12 to Ø9)."], "Shank Ø12 × 80, chamfer 1.5 × 45° at the top", [],
     [{"bbox": [12, 12, 80], "z": [0, 80], "volume": cyl(12, 80) - end_chamfer(12, 1.5)}]),
    ("08_head_chamfer", "Hexagon head s 19 × 8, chamfer 30°", ["Hexagon s = 19 across flats, height 8, from z = 0 to 8, axis Z, corners along X.",
        "The top face (z = 8) has a 30° chamfer that starts on Ø19 and runs out at the corners."], "Hexagon head s = 19, k = 8, 30° chamfer from Ø19 on top", [],
     [{"bbox": [AC19, 19, 8], "z": [0, 8], "volume": hex_chamfered(19, 8, 30, 1)}]),
    ("09_nut_blank", "Nut blank s 19 × 7, hole Ø10.1, chamfers 30°", ["Hexagon s = 19, height m = 7, from z = 0 to 7, axis Z, corners along X.",
        "Drilled Ø10.1 through. Both faces have a 30° chamfer from Ø19. No thread."], "Nut blank s = 19, m = 7, hole Ø10.1, 30° both faces", [],
     [{"bbox": [AC19, 19, 7], "z": [0, 7], "volume": hex_chamfered(19, 7, 30, 2) - cyl(10.1, 7)}]),
]


def sheet(c, name, title, notes, plist):
    c.setFont('DVB', 15); c.drawString(18 * mm, H - 25 * mm, title)
    c.setFont('DV', 9); c.drawString(18 * mm, H - 32 * mm, f"Drawing {name.upper()} · Sheet 1 · All dimensions in mm · Z up")
    y = H - 45 * mm
    for t in notes:
        c.drawString(18 * mm, y, t); y -= 6 * mm
    c.setFont('DVB', 10); c.drawString(18 * mm, y - 6 * mm, "Parts list")
    c.setFont('DV', 9); c.drawString(18 * mm, y - 13 * mm, "N   Part / size"); c.drawString(18 * mm, y - 19 * mm, "1   " + plist)
    # a simple front view: the outline as a box with the title dims (the numbers are in the text above)
    c.rect(60 * mm, 60 * mm, 90 * mm, 60 * mm); c.drawCentredString(105 * mm, 55 * mm, "Front view (schematic)")
    c.showPage()


for name, title, notes, plist, _, truth in LADDER:
    c = canvas.Canvas(os.path.join(HERE, name + ".pdf"), pagesize=A4, invariant=1); c.setTitle(title)
    sheet(c, name, title, notes, plist); c.save()
    json.dump({"drawing": title, "units": "mm", "bodies": len(truth), "check": truth, "tolerance_pc": 0.5},
              open(os.path.join(HERE, name + ".json"), "w"), indent=1)
# step 10: the owner's bolt drawing and truth
json.dump({"drawing": "Bolt M12 × 1.75 × 80 + nut M12 (tests/ai/bolt)", "pdf": "../bolt/Bolt_M12_drawing.pdf", "units": "mm", "bodies": 2,
           "check": [{"bbox": [21.94, 19, 88], "z": [-8, 80], "volume": 10789.5, "thread": True},
                     {"bbox": [21.94, 19, 7], "z": [40, 47], "volume": 1464.6}], "tolerance_pc": 0.5},
          open(os.path.join(HERE, "10_bolt.json"), "w"), indent=1)
print("ok", len(LADDER) + 1)

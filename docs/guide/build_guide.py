#!/usr/bin/env python3
"""Builds docs/guide/SolidSketch_User_Guide.pdf from guide_text.py and the emulator shots (plan gm).

Always from scratch: the intermediate folder docs/guide/build/ is deleted first.
Usage:  python3 docs/guide/build_guide.py            build the PDF
        python3 docs/guide/build_guide.py --check    only check that every <b>label</b> exists in the app
"""
import os, re, shutil, sys
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
import guide_text as T  # noqa: E402

SHOTS = os.path.join(HERE, "shots")
EXTRA = os.path.join(HERE, "extra")
BUILD = os.path.join(HERE, "build")
OUT = os.path.join(HERE, "SolidSketch_User_Guide.pdf")
APP = os.path.join(ROOT, "app/src/debug/java/com/solidsketchapp/app")
GATE_HTML = os.path.join(ROOT, "reference/solidsketch_v27.html")
CROP_TOP, CROP_BOTTOM = 130, 135   # Android status bar and navigation bar (1080 x 2400 screenshots)


def labels():
    for c in [T.HOW["intro"]] + [s[2] for s in T.HOW["steps"]]:
        yield "How it works", c
    for _, feats in T.CHAPTERS:
        if feats == "CRANK":
            for c in [T.CRANK["intro"], T.CRANK["note"], T.CRANK["rule"]] + T.CRANK["check"]:
                yield "crank", c
            for n, (_, lines) in T.CRANK["steps"].items():
                for c in lines:
                    yield f"crank {n}", c
            continue
        for f in feats:
            for c in [f["intro"], f["tip"]] + f["steps"]:
                yield f["id"], c


def check():
    src = ""
    for dp, _, fs in os.walk(APP):
        for n in fs:
            if n.endswith(".kt"):
                src += open(os.path.join(dp, n), encoding="utf-8").read()
    with open(GATE_HTML, encoding="utf-8", errors="replace") as fh:
        gate = "".join(next(fh) for _ in range(247))
    bad = []
    for fid, text in labels():
        for lab in re.findall(r"<b>(.*?)</b>", text):
            l = lab.replace("&amp;", "&")
            ok = f'"{l}' in src or f'{l}"' in src or f"'{l}'" in gate or f">{l}<" in gate or l in ("✓",)
            if not ok and re.fullmatch(r"\d+ Sides", l): ok = '" Sides"' in src or 'Sides"' in src
            if not ok and re.fullmatch(r".+: (on|off|On|Off)", l): ok = '"' + l.rsplit(" ", 1)[0] + " " in src
            if not ok: bad.append((fid, l))
    for fid, l in bad:
        print(f"LABEL NOT FOUND in the app: {fid}: {l}")
    print(f"label check: {len(bad)} not found")
    return not bad


def picks():
    p = {}
    fn = os.path.join(HERE, "picks.txt")
    if os.path.exists(fn):
        for line in open(fn):
            line = line.split("#")[0].split()
            if len(line) >= 2:
                p[line[0]] = line[1]
    return p


# ---- Project chapter: the drawing CS-4L60 and the 27 step frames (owner's video, web v27) ----
REF = os.path.join(HERE, "reference")
DRW = os.path.join(REF, "crankshaft", "drawing")
VIDEO = os.path.join(REF, "crankshaft_v27_web_720p.mp4")
# Each sheet whole, as it is on screen. (title, source, crop box); source "drawing_NNs.jpg" (1080 x 2340 frame) or "video@<s>"
# (720 x 1560 frame of the video, used where no given frame shows the sheet whole; scaled x 1.5). Boxes found by the white card
# edges; the "Drawing CS-4L60 · n / 11" badge (a video overlay) lies outside every box except the Parts list, where it is
# painted out with the card's own top row.
SHEETS = [
    ("Title block", "drawing_00s.jpg", (0, 177, 1080, 952)),
    ("Front view", "file:front_view_full.png", None),  # the whole view, from the owner's drawing file (the video cuts it)
    ("Section A-A · web profile", "drawing_08s.jpg", (40, 502, 1040, 1812)),
    ("Section B-B · keyway", "video@7.5+34", (28, 460, 692, 1243)),
    ("View C · flange end", "video@11.5+42", (28, 611, 692, 1330)),
    ("Throw phasing", "drawing_16s.jpg", (40, 455, 1040, 1600)),
    ("Key specifications", "video@21.0+20", (28, 487, 692, 1431)),
    ("Axial positions", "drawing_24s.jpg", (40, 452, 1040, 1953)),
    ("Parts list", "drawing_27s.jpg", (40, 118, 1040, 1076)),
]
STEP_BOX = (0, 112, 1080, 2156)   # below the phone status bar, above the "DEV · license skipped" badge (y 2157 to 2201)


def video_frame(spec):
    """spec "<t0>+<n>": frame n (from 1) of the video decoded at 30 frames a second from second t0 (the moment the sheet is
    whole on screen; found by its card edges)."""
    import subprocess
    t0, n = spec.split("+")
    out = os.path.join(BUILD, f"video_{t0}_{n}.png")
    if not os.path.exists(out):
        tmp = os.path.join(BUILD, f"vtmp_{t0}")
        os.makedirs(tmp, exist_ok=True)
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-ss", t0, "-i", VIDEO, "-t", "1.6", "-vf", "fps=30",
                        os.path.join(tmp, "x%03d.png")], check=True)
        shutil.copy(os.path.join(tmp, f"x{int(n):03d}.png"), out)
        shutil.rmtree(tmp)
    return out


def drawing_sheets():
    """The sheets of the drawing CS-4L60, cropped whole: [(title, path)]."""
    res = []
    for k, (title, src, box) in enumerate(SHEETS):
        if src.startswith("file:"):
            im = Image.open(os.path.join(DRW, src[5:])).convert("RGB")
        elif src.startswith("video@"):
            im = Image.open(video_frame(src[6:])).convert("RGB").crop(box)
            im = im.resize((im.width * 3 // 2, im.height * 3 // 2), Image.LANCZOS)
        else:
            im = Image.open(os.path.join(DRW, src)).convert("RGB")
            if src == "drawing_27s.jpg":  # the badge over the card's top right: repaint rows 112..176 from x 400 (card / border)
                px = im.load()
                for y in range(112, 178):
                    for x in range(536, 1052):
                        px[x, y] = px[400, y] if x < 1030 else px[x, 400]
            im = im.crop(box)
        out = os.path.join(BUILD, f"sheet{k:02d}.jpg")
        im.save(out, quality=92)
        res.append((title, out))
    return res


def step_picture(n, v, banner=True):
    src = os.path.join(REF, "crankshaft", "steps", f"step{int(n):02d}_{v}.jpg")
    im = Image.open(src).convert("RGB")
    # the video's "NN / 27" banner: a dark grey card from y about 252; cut the picture just below it (the title is in the text).
    # A frame without it (26b: the Save dialog dims the screen) keeps the plain crop below the status bar.
    top = STEP_BOX[1]
    if banner:  # rows 200..800 where at least half of 52 sampled columns are the banner's dark neutral grey
        import numpy as np
        a = np.asarray(im).astype(int)[200:800, 20:1060:20]
        mx = a.max(2)
        rows = np.nonzero((((mx < 75) & (mx - a.min(2) < 22)).mean(1)) >= 0.5)[0]
        if len(rows):
            top = int(rows[-1]) + 200 + 10
    im = im.crop((STEP_BOX[0], top, STEP_BOX[2], STEP_BOX[3]))
    im = im.resize((900, round(im.height * 900 / im.width)), Image.LANCZOS)  # about 185 dpi at the 124 mm picture width
    out = os.path.join(BUILD, f"crank{int(n):02d}{v}.jpg")
    im.save(out, quality=85)
    return out


def prepare(fid, variant, mark):
    """The cropped picture (status and navigation bars cut), with a circle where a finger taps; path or None."""
    if fid == "li-lock":
        src = os.path.join(EXTRA, "li-lock.png")
        im = Image.open(src).convert("RGB")
    else:
        src = os.path.join(SHOTS, f"{fid}-{variant}.jpg")
        if not os.path.exists(src):
            src = src[:-4] + ".png"
        if not os.path.exists(src):
            return None
        im = Image.open(src).convert("RGB")
        if mark:
            mf = os.path.join(SHOTS, f"{fid}-{variant}.mark")
            if os.path.exists(mf):
                m = open(mf).read().split()
                if len(m) == 3:
                    x, y = int(m[1]), int(m[2])
                    d = ImageDraw.Draw(im)
                    for r, w, col in ((62, 14, (255, 255, 255)), (62, 8, (255, 122, 0))):
                        d.ellipse((x - r, y - r, x + r, y + r), outline=col, width=w)
        im = im.crop((0, CROP_TOP, im.width, im.height - CROP_BOTTOM))
    out = os.path.join(BUILD, f"{fid}.jpg")
    if im.width > 760:  # about 330 dpi at the 52 mm picture width: sharp in print, a small PDF
        im = im.resize((760, round(im.height * 760 / im.width)), Image.LANCZOS)
    im.save(out, quality=88)
    return out


def build():
    from reportlab.lib.pagesizes import A4, landscape
    from reportlab.lib.units import mm
    from reportlab.lib import colors
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.ttfonts import TTFont
    from reportlab.platypus import (BaseDocTemplate, Frame, PageTemplate, Paragraph, Spacer, Image as RLImage, Table,
                                    TableStyle, PageBreak, KeepTogether, NextPageTemplate)

    shutil.rmtree(BUILD, ignore_errors=True)
    os.makedirs(BUILD)
    if os.path.exists(OUT):
        os.remove(OUT)
    fd = "/usr/share/fonts/truetype/dejavu/"
    pdfmetrics.registerFont(TTFont("DV", fd + "DejaVuSans.ttf"))
    pdfmetrics.registerFont(TTFont("DVB", fd + "DejaVuSans-Bold.ttf"))
    pdfmetrics.registerFontFamily("DV", normal="DV", bold="DVB", italic="DV", boldItalic="DVB")
    pdfmetrics.registerFont(TTFont("DVS", fd + "DejaVuSerif.ttf"))  # the only one here with ⤢ (Fit all)
    def fx(t): return t.replace("⤢", '<font name="DVS">⤢</font>')
    BLUE = colors.HexColor("#2F6FEB"); INK = colors.HexColor("#1B1F27"); MUTED = colors.HexColor("#5B6270")
    TIPBG = colors.HexColor("#EEF3FD")
    st = dict(
        h1=ParagraphStyle("h1", fontName="DVB", fontSize=24, leading=29, textColor=INK, spaceAfter=4 * mm),
        h2=ParagraphStyle("h2", fontName="DVB", fontSize=15, leading=19, textColor=INK, spaceAfter=2 * mm),
        body=ParagraphStyle("b", fontName="DV", fontSize=10, leading=14.2, textColor=INK, spaceAfter=1.5 * mm),
        step=ParagraphStyle("s", fontName="DV", fontSize=10, leading=14.2, textColor=INK, leftIndent=5 * mm,
                            firstLineIndent=-5 * mm, spaceAfter=1.4 * mm),
        tip=ParagraphStyle("t", fontName="DV", fontSize=9.5, leading=13.5, textColor=INK),
        cap=ParagraphStyle("c", fontName="DV", fontSize=9, leading=12.5, textColor=INK),
        capb=ParagraphStyle("cb", fontName="DVB", fontSize=10, leading=13, textColor=BLUE, spaceAfter=1 * mm),
        toc=ParagraphStyle("toc", fontName="DV", fontSize=11.5, leading=19, textColor=INK),
        small=ParagraphStyle("sm", fontName="DV", fontSize=8.5, leading=11, textColor=MUTED),
    )
    P = picks()
    W, H = A4
    M = 17 * mm

    def deco(c, doc):
        W, H = c._pagesize  # A4 portrait or landscape
        c.saveState()
        c.setFillColor(BLUE); c.rect(0, H - 6 * mm, W, 6 * mm, fill=1, stroke=0)
        c.setFont("DV", 8.5); c.setFillColor(MUTED)
        c.drawString(M, 9 * mm, getattr(doc, "foot", "SolidSketch · User Guide"))
        c.drawRightString(W - M, 9 * mm, str(doc.page))
        c.restoreState()

    def cover(c, doc):
        c.saveState()
        c.setFillColor(BLUE); c.rect(0, H - 95 * mm, W, 95 * mm, fill=1, stroke=0)
        c.setFillColor(colors.white); c.setFont("DVB", 40); c.drawString(M, H - 48 * mm, T.TITLE)
        c.setFont("DV", 22); c.drawString(M, H - 62 * mm, T.SUBTITLE)
        c.setFont("DV", 11); c.drawString(M, H - 75 * mm, "Touch-first 3D CAD for Android · app version 26-sky-fin2-ai1")
        c.restoreState()

    doc = BaseDocTemplate(OUT, pagesize=A4, leftMargin=M, rightMargin=M, topMargin=15 * mm, bottomMargin=16 * mm,
                          title="SolidSketch User Guide", author="SolidSketch")
    fr = Frame(M, 16 * mm, W - 2 * M, H - 31 * mm, id="f", leftPadding=0, rightPadding=0, topPadding=0, bottomPadding=0)
    frc = Frame(M, 16 * mm, W - 2 * M, H - 115 * mm, id="fc", leftPadding=0, rightPadding=0, topPadding=0, bottomPadding=0)
    LW, LH = landscape(A4)
    frl = Frame(M, 16 * mm, LW - 2 * M, LH - 31 * mm, id="fl", leftPadding=0, rightPadding=0, topPadding=0, bottomPadding=0)
    doc.addPageTemplates([PageTemplate("cover", [frc], onPage=cover), PageTemplate("main", [fr], onPage=deco),
                          PageTemplate("land", [frl], onPage=deco, pagesize=landscape(A4))])

    def pic(fid, width, mark=True):
        path = prepare(fid, P.get(fid, "a"), mark)
        if not path:
            missing.append(fid)
            return Paragraph(f"(picture {fid} missing)", st["small"])
        w, h = Image.open(path).size
        img = RLImage(path, width=width, height=width * h / w)
        t = Table([[img]], style=TableStyle([("BOX", (0, 0), (-1, -1), 0.6, colors.HexColor("#C9CED8")),
                                              ("LEFTPADDING", (0, 0), (-1, -1), 0), ("RIGHTPADDING", (0, 0), (-1, -1), 0),
                                              ("TOPPADDING", (0, 0), (-1, -1), 0), ("BOTTOMPADDING", (0, 0), (-1, -1), 0)]))
        return t

    missing = []
    story = [NextPageTemplate("main")]
    # cover: the finished part
    story += [Spacer(1, 6 * mm), Table([[pic("hw-result", 78 * mm, mark=False)]], colWidths=[W - 2 * M],
                                       style=TableStyle([("ALIGN", (0, 0), (-1, -1), "CENTER")])), PageBreak()]
    # contents
    story += [Paragraph("Contents", st["h1"]), Paragraph("How it works", st["toc"])]
    for i, (name, feats) in enumerate(T.CHAPTERS, 1):
        if feats == "CRANK":
            story.append(Paragraph(f"<b>{i}. {name}</b> — the drawing CS-4L60, the 27 steps, the check", st["toc"])); continue
        story.append(Paragraph(f"<b>{i}. {name}</b> — " + ", ".join(f["title"].replace("&", "&amp;") for f in feats), st["toc"]))
    story.append(PageBreak())
    # How it works: three screenshots
    story += [Paragraph("How it works", st["h1"]), Paragraph(T.HOW["intro"], st["body"]), Spacer(1, 4 * mm)]
    cw = (W - 2 * M - 8 * mm) / 3
    row1 = [pic(fid, cw - 2 * mm, mark=(fid == "hw-command")) for fid, _, _ in T.HOW["steps"]]
    row2 = [[Paragraph(t, st["capb"]), Paragraph(x, st["cap"])] for _, t, x in T.HOW["steps"]]
    story.append(Table([row1, row2], colWidths=[cw + 4 * mm / 1.5] * 3,
                       style=TableStyle([("VALIGN", (0, 0), (-1, -1), "TOP"), ("ALIGN", (0, 0), (-1, 0), "CENTER"),
                                         ("TOPPADDING", (0, 1), (-1, 1), 3 * mm)])))
    story.append(PageBreak())
    # chapters: two features per page, picture left, text right
    imgw = 52 * mm
    tw = W - 2 * M - imgw - 7 * mm
    sheets = drawing_sheets()

    def sheet_flow(title, path, maxw, maxh):
        w, h = Image.open(path).size
        k = min(maxw / w, maxh / h)
        img = RLImage(path, width=w * k, height=h * k)
        box = Table([[img]], style=TableStyle([("BOX", (0, 0), (-1, -1), 0.6, colors.HexColor("#C9CED8")),
                                               ("LEFTPADDING", (0, 0), (-1, -1), 0), ("RIGHTPADDING", (0, 0), (-1, -1), 0),
                                               ("TOPPADDING", (0, 0), (-1, -1), 0), ("BOTTOMPADDING", (0, 0), (-1, -1), 0)]))
        return KeepTogether([Paragraph(f"Drawing CS-4L60 · {title}", st["capb"]), box, Spacer(1, 6 * mm)])

    def wide_or_sheet(title, path, maxw, maxh, back):
        """A sheet wider than 1.5 : 1 (the front view) gets a landscape page of its own, full width; the rest stay on portrait pages."""
        w, h = Image.open(path).size
        if w / h <= 1.5:
            return [sheet_flow(title, path, maxw, maxh)]
        lw, lh = landscape(A4)
        return [NextPageTemplate("land"), PageBreak(), sheet_flow(title, path, lw - 2 * M, lh - 50 * mm),
                NextPageTemplate(back), PageBreak()]

    def crank_story(i, name):
        C = T.CRANK
        out = [Paragraph(f"{i}. {name}", st["h1"]), Paragraph(C["intro"], st["body"]), Paragraph(C["note"], st["body"]),
               Paragraph(C["rule"], st["body"]), Spacer(1, 3 * mm)]
        out += [Paragraph("The drawing CS-4L60", st["h2"]),
                Paragraph("All dimensions in mm. The same drawing is also a separate file: Crankshaft_CS-4L60_drawing.pdf.", st["body"])]
        for title, path in sheets:
            out += wide_or_sheet(title, path, W - 2 * M, 200 * mm, "main")
        out.append(PageBreak())
        out.append(Paragraph("The 27 steps", st["h2"]))
        import json
        meta = {d["step"]: d for d in json.load(open(os.path.join(REF, "crankshaft", "steps.json")))}
        def boxed(path, iw):
            w, h = Image.open(path).size
            return Table([[RLImage(path, width=iw, height=iw * h / w)]],
                         style=TableStyle([("BOX", (0, 0), (-1, -1), 0.6, colors.HexColor("#C9CED8")),
                                           ("LEFTPADDING", (0, 0), (-1, -1), 0), ("RIGHTPADDING", (0, 0), (-1, -1), 0),
                                           ("TOPPADDING", (0, 0), (-1, -1), 0), ("BOTTOMPADDING", (0, 0), (-1, -1), 0)]))

        def head(n):
            v, lines = C["steps"][n]
            return [Paragraph(f'<font color="#E0912B">{n:02d} / 27</font>&nbsp; {meta[n]["title"]}', st["h2"])] + \
                   [Paragraph(f"<b>{k}.</b>&nbsp;&nbsp;{fx(t)}", st["step"]) for k, t in enumerate(lines, 1)]

        # one step per page: the text, then the picture 124 mm wide (twice the old 62); two short steps in a row share a page,
        # side by side, 86 mm each (twice the old 44)
        n = 1
        first = True
        while n <= 27:
            if not first:
                out.append(PageBreak())
            first = False
            if n in C["short"] and n + 1 in C["short"]:
                cw = (W - 2 * M - 6 * mm) / 2
                cols = [head(k) + [Spacer(1, 2 * mm), boxed(step_picture(k, C["steps"][k][0]), 86 * mm)] for k in (n, n + 1)]
                out.append(Table([cols], colWidths=[cw + 6 * mm, cw],
                                 style=TableStyle([("VALIGN", (0, 0), (-1, -1), "TOP"), ("LEFTPADDING", (0, 0), (-1, -1), 0),
                                                   ("RIGHTPADDING", (0, 0), (-1, -1), 0)])))
                n += 2
                continue
            pic2 = Table([[boxed(step_picture(n, C["steps"][n][0]), 124 * mm)]], colWidths=[W - 2 * M],
                         style=TableStyle([("ALIGN", (0, 0), (-1, -1), "CENTER")]))
            out += head(n) + [Spacer(1, 3 * mm), pic2]
            n += 1
        out.append(PageBreak())
        n, v = C["check_frame"]
        path = step_picture(n, v, banner=False)  # the result card fills the frame: no step banner to cut
        w, h = Image.open(path).size
        iw = 52 * mm
        chk = [Paragraph("The check", st["h2"])] + [Paragraph(f"✓&nbsp;&nbsp;{fx(t)}", st["step"]) for t in C["check"]]
        out += [KeepTogether([Table([[Table([[RLImage(path, width=iw, height=iw * h / w)]]), chk]], colWidths=[iw + 7 * mm, W - 2 * M - iw - 7 * mm],
                                    style=TableStyle([("VALIGN", (0, 0), (-1, -1), "TOP"), ("LEFTPADDING", (0, 0), (-1, -1), 0)]))]),
                PageBreak()]
        return out

    for i, (name, feats) in enumerate(T.CHAPTERS, 1):
        if feats == "CRANK":
            story += crank_story(i, name)
            continue
        story.append(Paragraph(f"{i}. {name}", st["h1"]))
        for k, f in enumerate(feats):
            text = [Paragraph(f["title"].replace("&", "&amp;"), st["h2"]), Paragraph(f["intro"], st["body"])]
            text += [Paragraph(f"<b>{n}.</b>&nbsp;&nbsp;{s}", st["step"]) for n, s in enumerate(f["steps"], 1)]
            tip = Table([[Paragraph("<b>Tip</b>&nbsp;&nbsp;" + fx(f["tip"]), st["tip"])]], colWidths=[tw],
                        style=TableStyle([("BACKGROUND", (0, 0), (-1, -1), TIPBG), ("LEFTPADDING", (0, 0), (-1, -1), 3 * mm),
                                          ("RIGHTPADDING", (0, 0), (-1, -1), 3 * mm), ("TOPPADDING", (0, 0), (-1, -1), 2.2 * mm),
                                          ("BOTTOMPADDING", (0, 0), (-1, -1), 2.6 * mm)]))
            text += [Spacer(1, 2 * mm), tip]
            block = Table([[pic(f["id"], imgw, mark=f.get("mark", True)), text]], colWidths=[imgw + 7 * mm, tw],
                          style=TableStyle([("VALIGN", (0, 0), (-1, -1), "TOP"), ("LEFTPADDING", (0, 0), (-1, -1), 0),
                                            ("RIGHTPADDING", (0, 0), (-1, -1), 0)]))
            story += [KeepTogether([block]), Spacer(1, 7 * mm)]
        story.append(PageBreak())
    doc.build(story)
    # the drawing on its own: Crankshaft_CS-4L60_drawing.pdf (one sheet per page, A4)
    dpdf = os.path.join(HERE, "Crankshaft_CS-4L60_drawing.pdf")
    if os.path.exists(dpdf):
        os.remove(dpdf)
    d2 = BaseDocTemplate(dpdf, pagesize=A4, leftMargin=M, rightMargin=M, topMargin=15 * mm, bottomMargin=16 * mm,
                         title="Crankshaft CS-4L60 drawing", author="SolidSketch")
    d2.foot = "Crankshaft CS-4L60 · working drawing"
    d2.addPageTemplates([PageTemplate("d", [Frame(M, 16 * mm, W - 2 * M, H - 31 * mm, id="d", leftPadding=0, rightPadding=0,
                                                   topPadding=0, bottomPadding=0)], onPage=deco),
                         PageTemplate("land", [frl], onPage=deco, pagesize=landscape(A4))])
    ds = [Paragraph("4-Cylinder Engine Crankshaft — CS-4L60", st["h1"]),
          Paragraph("Working drawing used in the SolidSketch user guide (chapter \"Project: a crankshaft in 27 steps\"). All dimensions in mm.", st["body"])]
    for k, (title, path) in enumerate(sheets):
        ds += wide_or_sheet(title, path, W - 2 * M, 215 * mm, "d")
    d2.build(ds)
    print(f"built {dpdf}")
    print(f"built {OUT}; missing pictures: {', '.join(missing) or 'none'}")


if __name__ == "__main__":
    ok = check()
    if "--check" not in sys.argv:
        build()
    sys.exit(0 if ok else 1)

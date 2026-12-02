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
    from reportlab.lib.pagesizes import A4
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
        c.saveState()
        c.setFillColor(BLUE); c.rect(0, H - 6 * mm, W, 6 * mm, fill=1, stroke=0)
        c.setFont("DV", 8.5); c.setFillColor(MUTED)
        c.drawString(M, 9 * mm, "SolidSketch · User Guide")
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
    doc.addPageTemplates([PageTemplate("cover", [frc], onPage=cover), PageTemplate("main", [fr], onPage=deco)])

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
    for i, (name, feats) in enumerate(T.CHAPTERS, 1):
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
    print(f"built {OUT}; missing pictures: {', '.join(missing) or 'none'}")


if __name__ == "__main__":
    ok = check()
    if "--check" not in sys.argv:
        build()
    sys.exit(0 if ok else 1)

"""The page text of a PDF as AiPdf.textBlock writes it on the phone ("p<page> (x,y): text", PDF points, origin top-left),
one line per text line (poppler's pdftotext -bbox-layout; Android 15's PdfRenderer.Page.getTextContents gives lines too).
Also renders page 1 to <out>.png (longest side 1024, as AiPdf.PAGE_PX). Usage: python3 -I pdf_text.py in.pdf out_prefix"""
import re, subprocess, sys, html

pdf, out = sys.argv[1], sys.argv[2]
xml = subprocess.run(["pdftotext", "-bbox-layout", pdf, "-"], capture_output=True, text=True, check=True).stdout
lines = []
for pi, page in enumerate(re.findall(r"<page.*?</page>", xml, re.S)):
    for ln in re.findall(r'<line xMin="([\d.]+)" yMin="([\d.]+)"[^>]*>(.*?)</line>', page, re.S):
        words = [html.unescape(w) for w in re.findall(r">([^<]*)</word>", ln[2])]
        if words: lines.append(f"p{pi + 1} ({int(float(ln[0]))},{int(float(ln[1]))}): {' '.join(words)}")
open(out + ".txt", "w", encoding="utf-8").write("\n".join(lines) + "\n")
subprocess.run(["pdftoppm", "-png", "-singlefile", "-f", "1", "-l", "1", "-scale-to", "1024", pdf, out], check=True)

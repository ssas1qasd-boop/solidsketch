"""One CSV of the 1000 LoRA-role questions (owner 2026-12-16 04:02: the same set on Kaggle before compression, then on the APK).
Usage: role_qfile.py <dir with bNN.jsonl + expect.json> <out.csv>"""
import csv, glob, json, os, sys
d, out = sys.argv[1], sys.argv[2]
exp = json.load(open(os.path.join(d, "expect.json"), encoding="utf-8"))
with open(out, "w", newline="", encoding="utf-8") as f:
    w = csv.writer(f); w.writerow(["id", "batch", "role", "lang", "source", "prompt", "expected"])
    for b in sorted(glob.glob(os.path.join(d, "b*.jsonl"))):
        for l in open(b, encoding="utf-8"):
            q = json.loads(l); e = exp[q["id"]]
            w.writerow([q["id"], os.path.basename(b)[1:3], q["role"], e.get("lang", ""), e.get("source", ""), q["prompt"], e["gold"]])
print("rows", sum(1 for _ in open(out, encoding="utf-8")))

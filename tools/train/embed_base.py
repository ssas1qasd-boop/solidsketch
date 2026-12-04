#!/usr/bin/env python3
"""push.sh: puts the saved base score (tools/train/eval_base.json, from a finished run) into the kernel script as
BASE = "<gzip+base64 JSON>", so the kernel reuses it instead of scoring the base model again (owner 2026-12-04).
Usage: python3 tools/train/embed_base.py eval_base.json build/kaggle/kernel-X/train.py"""
import base64, gzip, sys

src, kt = sys.argv[1], sys.argv[2]
blob = base64.b64encode(gzip.compress(open(src, "rb").read())).decode()
s = open(kt, encoding="utf-8").read()
assert s.count('\nBASE = ""\n') == 1, "no BASE line in the kernel script"
open(kt, "w", encoding="utf-8").write(s.replace('\nBASE = ""\n', f'\nBASE = "{blob}"\n'))
print(f"base score embedded ({len(blob)} chars)")

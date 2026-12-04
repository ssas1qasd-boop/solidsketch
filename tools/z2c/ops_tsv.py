#!/usr/bin/env python3
"""id8 <tab> ops for each gate sample (<gate>/z2c/<id8>/features.json), for tools/z2c/turns_summary.py.
Usage: python3 tools/z2c/ops_tsv.py <gate dir> > ops.tsv"""
import glob, json, os, sys

for f in sorted(glob.glob(os.path.join(sys.argv[1], "z2c", "*", "features.json"))):
    z = next((x for x in json.load(open(f, encoding="utf-8"))["features"] if x.get("type") == "z2c"), {})
    print(os.path.basename(os.path.dirname(f)) + "\t" + ",".join(z.get("ops", [])))

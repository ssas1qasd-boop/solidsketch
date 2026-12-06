#!/usr/bin/env python3
"""Review item #5: adds z2c_eval (the Zero-to-CAD 100: indices, row hashes, sig) to a manifest built before build.py
wrote it, from the dev row hashes alone. Same result as build.py; running it again changes nothing.
Usage: z2c_manifest.py [manifest.json]"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from frozen import z2c_entry, MANIFEST

p = sys.argv[1] if len(sys.argv) > 1 else MANIFEST
m = json.load(open(p, encoding="utf-8")); e = z2c_entry(m)
if m.get("z2c_eval") not in (None, e): print("PROBLEM: the manifest has another z2c_eval"); sys.exit(1)
m["z2c_eval"] = e; json.dump(m, open(p, "w"), indent=1)
print(f"z2c_eval: {e['n']} turns, dev rows {e['indices'][0]}-{e['indices'][-1]}, sig {e['sig'][:12]}")

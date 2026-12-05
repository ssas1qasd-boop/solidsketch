#!/usr/bin/env python3
"""Owner 2026-12-05: the Zero-to-CAD samples whose map revolves (a "revolve" call with at least 3 profile points), from the
gated samples in z2c-turns artifacts (<in>/<shard>/build/z2c/keep/gate2/z2c/<id>/), copied to <out>/<id> for
AiMistakeFactoryTest.synthetic, at most n, sorted by id (the same set every run). Never an exam sample.
Usage: python3 tools/train/revolve_samples.py <in> <out> <n>"""
import glob, json, os, shutil, sys


def revolves(map_path):
    for l in open(map_path, encoding="utf-8"):
        try: c = json.loads(l).get("call") or {}
        except Exception: continue
        if c.get("tool") == "revolve" and len(c.get("profile") or []) >= 3: return True
    return False


def main(src, out, n):
    dirs = sorted({os.path.dirname(p) for p in glob.glob(f"{src}/**/gate2/z2c/*/map.jsonl", recursive=True)})
    if any("z2c-exam" in d for d in dirs): sys.exit("PROBLEM: exam gate: a z2c-exam sample")
    picked = [d for d in dirs if os.path.exists(f"{d}/drawing.pdf") and revolves(f"{d}/map.jsonl")][:n]
    os.makedirs(out, exist_ok=True)
    for d in picked: shutil.copytree(d, os.path.join(out, os.path.basename(d)), dirs_exist_ok=True)
    print(f"revolve samples: {len(picked)} of {len(dirs)} gated Zero-to-CAD samples")
    return 0 if picked else 1


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) != 3: print(__doc__); sys.exit(2)
    sys.exit(main(a[0], a[1], int(a[2])))

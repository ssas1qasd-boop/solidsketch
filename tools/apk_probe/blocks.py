#!/usr/bin/env python3
"""Zip64 probe: compares two signed APKs part by part (entries, signing block pairs, central directory, EOCD) and prints
where they differ (ours vs stock apksigner). Test only."""
import hashlib, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "train", "export"))
import apk_sign64 as s
a, b = sys.argv[1], sys.argv[2]
za, zb = s.zip_sections(a), s.zip_sections(b)
def part(z, off, n): return hashlib.sha256(s._at(z.f, off, n)).hexdigest()[:12]
print("entries", "same" if part(za, 0, za.entries_end) == part(zb, 0, zb.entries_end) else f"DIFF ({za.entries_end} vs {zb.entries_end})")
pa, pb = s.block_pairs(a, za), s.block_pairs(b, zb)
print("block ids", [hex(i) for i, _ in pa], "vs", [hex(i) for i, _ in pb])
for (i, x), (j, y) in zip(pa, pb): print(f"  pair {hex(i)}/{hex(j)}: len {len(x)}/{len(y)} {'same' if x == y else 'DIFF at ' + str(next((k for k in range(min(len(x), len(y))) if x[k] != y[k]), min(len(x), len(y))))}")
print("cd", "same" if part(za, za.cd_off, za.cd_size) == part(zb, zb.cd_off, zb.cd_size) else "DIFF")
print("tail", "same" if part(za, za.cd_off + za.cd_size, za.size - za.cd_off - za.cd_size) == part(zb, zb.cd_off + zb.cd_size, zb.size - zb.cd_off - zb.cd_size) else "DIFF")
print("ours verify:", s.verify(a)); print("stock verify by ours:", s.verify(b))

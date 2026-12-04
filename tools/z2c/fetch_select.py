#!/usr/bin/env python3
"""Zero-to-CAD 1M (huggingface 0x3/Zero-To-CAD-1m, Apache-2.0; docs/LICENSES.md): picks the samples for conversion, by
script, never committed. Reads only the code columns of each parquet (HTTP range reads, about 2 MB per file instead of
~110 MB of images), from the train split until every operation has its quota, and the exam from the test split (never
trained on). Out: <out>/select.jsonl (uuid, split, file, ops, code) and <out>/select.md. Safe to run again: writes
.part files, then renames; <out>/.done last.
Usage: python3 -I tools/z2c/fetch_select.py [out_dir] [total] [exam] [per_op]"""
import json, os, re, sys, urllib.request
import fsspec, pyarrow.parquet as pq

OUT = sys.argv[1] if len(sys.argv) > 1 else "build/z2c"
TOTAL = int(sys.argv[2]) if len(sys.argv) > 2 else 15000
EXAM = int(sys.argv[3]) if len(sys.argv) > 3 else 1000
PER_OP = int(sys.argv[4]) if len(sys.argv) > 4 else 700   # the plan wants at least 500 of each that build; conversion loses some
# owner 2026-12-04: more of the operations that pass less often (sweep ~17 %, loft ~42 % of those picked pass the gate):
# Z2C_QUOTA="sweep=3200,loft=1400" overrides PER_OP for those operations
QUOTA = {k: int(v) for k, v in (x.split("=") for x in os.environ.get("Z2C_QUOTA", "").split(",") if x)}
REPO = "0x3/Zero-To-CAD-1m"
OPS = {"revolve": r"\.revolve\(", "loft": r"\.loft\(", "sweep": r"\.sweep\(", "shell": r"\.shell\(",
       "fillet/chamfer": r"\.(fillet|chamfer)\(", "patterns": r"\.(polarArray|rarray|mirror)\(|for \w+ in range",
       "holes/threads": r"\.(hole|cboreHole|cskHole)\(|thread|helix"}


def ops_of(code):
    return [k for k, rx in OPS.items() if re.search(rx, code)] or ["extrude"]


def files(split):
    api = json.load(urllib.request.urlopen(f"https://huggingface.co/api/datasets/{REPO}"))
    return sorted(s["rfilename"] for s in api["siblings"] if s["rfilename"].startswith(f"data/{split}/"))


def rows(name):
    fs = fsspec.filesystem("https", block_size=1 << 20)
    with fs.open(f"https://huggingface.co/datasets/{REPO}/resolve/main/{name}", "rb") as f:
        t = pq.ParquetFile(f).read(columns=["uuid", "cadquery_file"])
    for u, c in zip(t.column("uuid").to_pylist(), t.column("cadquery_file").to_pylist()):
        yield u, (c.decode("utf-8", "replace") if isinstance(c, bytes) else c)


def main():
    os.makedirs(OUT, exist_ok=True)
    if os.path.exists(os.path.join(OUT, ".done")): print("already selected:", OUT); return
    part = os.path.join(OUT, "select.jsonl.part"); w = open(part, "w", encoding="utf-8")
    exam = 0
    for name in files("test"):
        for u, c in rows(name):
            if exam >= EXAM: break
            w.write(json.dumps({"uuid": u, "split": "exam", "file": name, "ops": ops_of(c), "code": c}) + "\n"); exam += 1
        if exam >= EXAM: break
    have = {k: 0 for k in list(OPS) + ["extrude"]}; n = 0; read = 0
    want = {k: QUOTA.get(k, PER_OP) for k in OPS}
    extrude_cap = max(0, TOTAL - sum(want.values()))   # the rest plain extrudes, so the special ops are not drowned
    for name in files("train"):
        for u, c in rows(name):
            if n >= TOTAL: break
            read += 1; o = ops_of(c)
            full = all(have[k] >= want[k] for k in OPS)   # every quota met: the rest is taken as it comes
            need = full or any(have[k] < want[k] for k in o if k != "extrude") or (o == ["extrude"] and have["extrude"] < extrude_cap)
            if not need: continue
            for k in o: have[k] += 1
            w.write(json.dumps({"uuid": u, "split": "train", "file": name, "ops": o, "code": c}) + "\n"); n += 1
        print(f"{name}: read {read}, kept {n}", {k: v for k, v in have.items()}, flush=True)
        if n >= TOTAL: break
    w.close(); os.replace(part, os.path.join(OUT, "select.jsonl"))
    with open(os.path.join(OUT, "select.md"), "w") as m:
        m.write(f"| Operation | Picked (train) |\n|---|---|\n" + "".join(f"| {k} | {v} |\n" for k, v in have.items()))
        m.write(f"\nTrain picked {n} of {read} read; exam {exam} (test split, never trained on).\n")
    open(os.path.join(OUT, ".done"), "w").write("ok\n")
    print(open(os.path.join(OUT, "select.md")).read())


if __name__ == "__main__":
    main()

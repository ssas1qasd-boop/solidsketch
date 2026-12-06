#!/usr/bin/env python3
"""Review 2026-12-06 (stage 4 prep): builds the frozen dev and test sets and their manifest.
  dev  = the 150 held-out factory turns every stage is scored on (version 1's eval.jsonl, random.Random(1).shuffle, first
         150: the rows train.py uses) + about 150 Zero-to-CAD turns of samples never trained (hash bucket "dev");
  test = about 200 turns of samples used nowhere: factory samples numbered from --test-from (230: built by
         scripts/ai_factory.sh 260; never in training, which used 000-199, nor in the chat test, 200-229), Zero-to-CAD
         samples never trained (hash bucket "test"), and 10 fix turns of each new mistake kind from those samples.
Zero-to-CAD samples come from the reserved quarter only (frozen.reserved: never trained by any stage, built or not).
Never trained = the sample has no row in any --trained file (every train.jsonl ever uploaded) and no prompt of it is there.
Checks (PROBLEM, exit 1): dev, test and the chat test (tests/ai/spot/chat.txt) share no sample; no dev/test sample or prompt
is in a training file; each part has at least 80 % of its size. The 150 held-out turns found in a training file are kept
and marked "leak" (a WARNING; --strict-held makes it a PROBLEM).
Writes <out>/dev.jsonl, <out>/test.jsonl (rows: messages, kind, sample, domain, set) and <out>/manifest.json (ids, hashes,
counts; tools/train/evalsets/manifest.json is the committed copy). Same inputs = same sets (sha256 order, no randomness).
Usage: build.py <out> --v1-eval eval.jsonl --turns DIR... --trained train.jsonl... [--chat chat.txt] [--test-from 230]
       [--dev-z2c 150] [--test-factory 80] [--test-z2c 70] [--test-new 10]"""
import collections, json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from frozen import z2c_entry, NEW_KINDS, sid, h, prompt_hash, row_hash, domain, file_sha, reserved, z2c_bucket, to_app
import random

QUOTA = (("right", 0.6), ("task", 0.2), ("fix", 0.2))   # a part's turns by kind group; a short group gives its rest on


def group(kind): return "fix" if kind.startswith("fix:") else kind


def opt(argv, name, default=None, many=False):
    if name not in argv: return default
    i = argv.index(name); vals = []
    for a in argv[i + 1:]:
        if a.startswith("--"): break
        vals.append(a)
    return vals if many else vals[0]


def turns(dirs):
    """Every turn of the turns dirs (turns.jsonl + systems.json, AiMistakeFactoryTest / z2c-turns layout) as a row."""
    out = []
    for d in dirs:
        systems = json.load(open(os.path.join(d, "systems.json"), encoding="utf-8"))
        for l in open(os.path.join(d, "turns.jsonl"), encoding="utf-8"):
            if not l.strip(): continue
            t = json.loads(l)
            if "z2c-exam" in t.get("sample", ""): continue
            out.append({"messages": [{"role": "system", "content": systems[t["sys"]]}, {"role": "user", "content": t["prompt"]},
                                     {"role": "assistant", "content": t["answer"]}], "kind": t["kind"], "sample": t["sample"]})
    return out


def number(s):
    tail = sid(s).rsplit("-", 1)[-1]
    return int(tail) if tail.isdigit() else None


def pick(rows, n, quota=QUOTA, per_sample=2):
    """n rows, kind groups by quota, at most per_sample per sample, in sha256 order (no randomness)."""
    rows = sorted(rows, key=row_hash); by = collections.defaultdict(list)
    for r in rows: by[group(r["kind"])].append(r)
    want = {g: int(round(n * q)) for g, q in quota}; out = []; used = collections.Counter(); seen = set()
    def take(g, k):
        got = 0
        for r in by.get(g, []):
            if got >= k: break
            key = row_hash(r)
            if key in seen or used[sid(r["sample"])] >= per_sample: continue
            out.append(r); seen.add(key); used[sid(r["sample"])] += 1; got += 1
        return got
    short = 0
    for g, _ in quota: short += want[g] - take(g, want[g])
    for g, _ in quota:
        if short <= 0: break
        short -= take(g, short)
    return out[:n]


def main(argv):
    out = argv[0]; v1 = opt(argv, "--v1-eval"); tdirs = opt(argv, "--turns", [], True); trained = opt(argv, "--trained", [], True)
    chat = opt(argv, "--chat", os.path.join(os.path.dirname(__file__), "..", "..", "..", "tests", "ai", "spot", "chat.txt"))
    test_from = int(opt(argv, "--test-from", "230")); n_dz = int(opt(argv, "--dev-z2c", "150"))
    n_tf = int(opt(argv, "--test-factory", "80")); n_tz = int(opt(argv, "--test-z2c", "70")); n_new = int(opt(argv, "--test-new", "10"))
    problems = []; warnings = []
    tr_rows = [json.loads(l) for p in trained for l in open(p, encoding="utf-8") if l.strip()]
    by_file = {p: ({sid(json.loads(l).get("sample")) for l in open(p, encoding="utf-8") if l.strip()},
                   {prompt_hash(json.loads(l)) for l in open(p, encoding="utf-8") if l.strip()}) for p in trained}
    tr_samples = {sid(r.get("sample")) for r in tr_rows if r.get("sample")}; tr_prompts = {prompt_hash(r) for r in tr_rows}
    chat_ids = {l.strip() for l in open(chat, encoding="utf-8") if l.strip()}
    chat_dc = [number(x) for x in chat_ids if x.startswith("deepcad-")]
    dc_from = max(chat_dc) + 1 if chat_dc else test_from
    # dev part 1: the 150 held-out factory turns, exactly as train.py takes them
    ev = [json.loads(l) for l in open(v1, encoding="utf-8") if l.strip()]; random.Random(1).shuffle(ev); dev_f = [to_app(r) for r in ev[:150]]
    # run 47607261373: 18 of the 150 were in a training file. They stay in dev (the 150 are every stage's yardstick), each
    # marked "leak" with where it was found, so tables.py shows the score with and without them; --strict-held makes it
    # a PROBLEM again. The details go to the manifest (held_out_leak) and the log.
    leak_rows = []
    for i, r in enumerate(dev_f):
        where = [f"{os.path.basename(os.path.dirname(p)) or p}:{'sample' if sid(r.get('sample')) in s else 'prompt'}"
                 for p, (s, pr) in by_file.items() if sid(r.get("sample")) in s or prompt_hash(r) in pr]
        if where: dev_f[i] = dict(r, leak=where); leak_rows.append({"i": i, "sample": sid(r.get("sample")), "kind": r.get("kind"), "found": where,
                                                         "prompt_hash": prompt_hash(r)})
    if leak_rows:
        msg = f"{len(leak_rows)} of the 150 held-out turns are in a training file: " + "; ".join(
            f"{x['sample']} {x['kind']} ({', '.join(x['found'])})" for x in leak_rows[:20])
        (problems if "--strict-held" in argv else warnings).append(msg)
    all_turns = turns(tdirs)
    never = [r for r in all_turns if sid(r["sample"]) not in tr_samples and prompt_hash(r) not in tr_prompts
             and sid(r["sample"]) not in chat_ids]
    dev_ids = {sid(r.get("sample")) for r in dev_f}
    never = [r for r in never if sid(r["sample"]) not in dev_ids]
    # only the reserved quarter of Zero-to-CAD (frozen.reserved): stage 4 may train on the rest before these sets exist
    z2c = [r for r in never if sid(r["sample"]).startswith("z2c-") and reserved(r["sample"])]
    bucket = lambda r: z2c_bucket(r["sample"])
    def factory_test(r):
        s = sid(r["sample"]); k = number(s)
        if s.startswith("z2c-") or k is None: return False
        return k >= (dc_from if s.startswith("deepcad-") else test_from)
    dev_z = pick([r for r in z2c if bucket(r) == "dev" and r["kind"] not in NEW_KINDS], n_dz)
    tf_pool = [r for r in never if factory_test(r)]
    tz_pool = [r for r in z2c if bucket(r) == "test"]
    test_f = pick([r for r in tf_pool if r["kind"] not in NEW_KINDS], n_tf)
    test_z = pick([r for r in tz_pool if r["kind"] not in NEW_KINDS], n_tz)
    test_n = []
    for k in NEW_KINDS:
        got = pick([r for r in tf_pool + tz_pool if r["kind"] == k], n_new, quota=(("fix", 1.0),))
        if len(got) < 0.8 * n_new: problems.append(f"test: only {len(got)} of {n_new} turns of {k}")
        test_n += got
    for name, got, want in (("dev Zero-to-CAD", dev_z, n_dz), ("test factory", test_f, n_tf), ("test Zero-to-CAD", test_z, n_tz)):
        if len(got) < 0.8 * want: problems.append(f"{name}: only {len(got)} of {want} turns")
    dev = [dict(r, domain=domain(r), set="dev") for r in dev_f + dev_z]
    test = [dict(r, domain=domain(r), set="test") for r in test_f + test_z + test_n]
    ds, ts = {sid(r["sample"]) for r in dev}, {sid(r["sample"]) for r in test}
    for a, b, what in ((ds, ts, "dev and test"), (ds - dev_ids, chat_ids, "dev Zero-to-CAD and the chat test"),
                       (dev_ids, chat_ids, "the 150 held-out turns and the chat test"), (ts, chat_ids, "test and the chat test"),
                       (ts, tr_samples, "test and training"), (ds - dev_ids, tr_samples, "dev Zero-to-CAD and training")):
        if a & b: problems.append(f"{what} share {len(a & b)} samples (e.g. {sorted(a & b)[0]})")
    if {prompt_hash(r) for r in test} & tr_prompts: problems.append("a test prompt is in a training file")
    os.makedirs(out, exist_ok=True)
    man = {"version": 1, "note": "frozen eval sets (review 2026-12-06): ids and sha256 only; rows in the private Kaggle dataset solidsketch-evalsets",
           "test_from": test_from, "deepcad_test_from": dc_from, "chat_sha256": file_sha(chat), "chat_samples": len(chat_ids),
           "trained_files": len(trained), "trained_rows": len(tr_rows), "sets": {}}
    for name, rows in (("dev", dev), ("test", test)):
        p = os.path.join(out, f"{name}.jsonl")
        with open(p, "w", encoding="utf-8") as w:
            for r in rows: w.write(json.dumps(r, ensure_ascii=False) + "\n")
        man["sets"][name] = {"file": f"{name}.jsonl", "sha256": file_sha(p), "n": len(rows),
                             "by_domain": dict(collections.Counter(r["domain"] for r in rows)),
                             "by_kind": dict(collections.Counter(r["kind"] for r in rows)),
                             "samples": sorted({sid(r["sample"]) for r in rows}),
                             "prompt_hashes": sorted({prompt_hash(r) for r in rows}), "row_hashes": [row_hash(r) for r in rows]}
    man["problems"] = problems; man["warnings"] = warnings; man["held_out_leak"] = leak_rows
    leaked = {x["i"] for x in leak_rows}; clean = [i for i in range(len(dev_f)) if i not in leaked]
    man["held_out_clean"] = {"note": "the held-out turns never in a training file: report every stage on these too (evalsets/clean.py)",
                             "n": len(clean), "indices": clean, "row_hashes": [row_hash(dev_f[i]) for i in clean]}
    if man["sets"]["dev"]["by_domain"].get("z2c", 0) >= 100: man["z2c_eval"] = z2c_entry(man)
    else: problems.append("dev: fewer than 100 Zero-to-CAD rows for the z2c_eval column"); man["problems"] = problems
    json.dump(man, open(os.path.join(out, "manifest.json"), "w"), indent=1)
    for name in ("dev", "test"): print(name, man["sets"][name]["n"], man["sets"][name]["by_domain"])
    print("held-out clean (never in training):", man["held_out_clean"]["n"], "of", len(dev_f))
    for p in warnings: print("WARNING:", p)
    for p in problems: print("PROBLEM:", p)
    return 1 if problems else 0


if __name__ == "__main__":
    a = sys.argv[1:]
    if not a or "--v1-eval" not in a: print(__doc__); sys.exit(2)
    sys.exit(main(a))

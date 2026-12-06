#!/usr/bin/env python3
"""Review 2026-12-06: how much the NPU build (static a16w8 + Qualcomm AOT) loses against the CPU build of the same
weights, on the same held-out turns. Each side is either an answers file or a .litertlm run here:
  - answers file (.json): score_export.py's out file, or any {"rows": [{"got": ..., "want": ...}]} in eval order; the phone's
    answers come this way (the NPU file cannot run on x86);
  - .litertlm: answered here on CPU with greedy decoding (score_export.litert_asker), e.g. the quantized bundle before the
    AOT compile (npu-work/quantized.litertlm) when this LiteRT-LM build can run it.
Prints exact match for both, the share of turns where both give the same answer, per kind, and a verdict:
NPU exact >= CPU exact - tolerance (default max(2, 3 % of n)) passes (exit 0), else exit 5. Writes <out>.json.
Usage: npu_vs_cpu.py <eval.jsonl> <cpu.json|cpu.litertlm> <npu.json|npu.litertlm> <out.json> [n] [--tol k]
The eval rows are taken in file order (a dev/test set file of tools/train/evalsets/build.py, or score_export's held-out 150)."""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from score_export import same
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from app_format import to_app, prompt_messages, answer_text


def kind(r): return (r.get("kind") or "?").split(":")[0] if not (r.get("kind") or "").startswith("fix:") else r["kind"]


def answers(src, ev, asker_of):
    if src.endswith(".json"):
        rows = json.load(open(src, encoding="utf-8"))["rows"]
        if len(rows) < len(ev) or any(rows[i]["want"] != answer_text(ev[i]) for i in range(len(ev))):
            raise SystemExit(f"PROBLEM: {src} does not answer these {len(ev)} turns in this order")
        return [rows[i]["got"] for i in range(len(ev))]
    ask = asker_of(src); return [ask(prompt_messages(r)) for r in ev]


def compare(ev, cpu, npu, tol=None):
    n = len(ev); tol = max(2, round(0.03 * n)) if tol is None else tol
    want = [answer_text(r) for r in ev]
    c = [same(g, w) for g, w in zip(cpu, want)]; p = [same(g, w) for g, w in zip(npu, want)]
    agree = sum(same(a, b) for a, b in zip(cpu, npu))
    by = {}
    for r, x, y in zip(ev, c, p):
        k = by.setdefault(kind(r), [0, 0, 0]); k[0] += x; k[1] += y; k[2] += 1
    rc = 0 if sum(p) >= sum(c) - tol else 5
    msg = (f"CPU {sum(c)}/{n}, NPU {sum(p)}/{n}, same answer {agree}/{n}; "
           + ("OK" if rc == 0 else f"STOP: the NPU build loses more than {tol}"))
    return rc, {"n": n, "cpu": sum(c), "npu": sum(p), "agree": agree, "tol": tol, "by_kind": by, "verdict": msg,
                "lost": [i for i in range(n) if c[i] and not p[i]], "gained": [i for i in range(n) if p[i] and not c[i]]}


def main(argv, asker_of=None):
    tol = None
    if "--tol" in argv: i = argv.index("--tol"); tol = int(argv[i + 1]); argv = argv[:i] + argv[i + 2:]
    evp, cs, ns, out = argv[:4]; n = int(argv[4]) if len(argv) > 4 else None
    ev = [to_app(json.loads(l)) for l in open(evp, encoding="utf-8") if l.strip()][:n]
    if asker_of is None:
        from score_export import litert_asker as asker_of
    rc, res = compare(ev, answers(cs, ev, asker_of), answers(ns, ev, asker_of), tol)
    json.dump(res, open(out, "w", encoding="utf-8"), indent=1); print(res["verdict"])
    for k, (x, y, m) in sorted(res["by_kind"].items()): print(f"  {k}: CPU {x}/{m}, NPU {y}/{m}")
    return rc


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

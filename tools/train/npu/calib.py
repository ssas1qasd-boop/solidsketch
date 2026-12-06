#!/usr/bin/env python3
"""Owner 2026-12-05: the calibration set for the NPU quantization comes from training turns only, never from the 150
held-out turns, the 240 test samples or any exam set. Picks N rows from the training datasets' train.jsonl and refuses
the set (PROBLEM, exit 1) when a row matches:
  - a held-out turn (any eval.jsonl row, same prompt), or any turn of a held-out sample (its drawing name);
  - one of the 240 test samples (tests/ai/spot/chat.txt: F-PLATE-200 ... and DC-<id> for DeepCAD, from truth.json);
  - an exam set: CS-4L60 (the marker, or a line of an exam-answer skill: SKILL.md with exclude: ... CS-4L60),
    Zero-to-CAD exam (z2c-exam) or NIST;
  - a frozen dev/test set sample or prompt (tools/train/evalsets/manifest.json, review 2026-12-06).
Usage: python3 tools/train/npu/calib.py <out.jsonl> <n> <train.jsonl>... --eval <eval.jsonl>... [--seed 1]
       python3 tools/train/npu/calib.py --scan <train.jsonl>... --eval <eval.jsonl>...   (counts per reason in whole files)"""
import glob, json, os, random, re, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from app_format import full_prompt, to_app
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "evalsets"))
from frozen import Frozen

DRAWING = re.compile(r"Drawing ((?:F-[A-Z_]+-\d+)|(?:DC-[0-9]+-[0-9]+))")
EXAMS = ("CS-4L60", "z2c-exam", "NIST")


def text(r): return "\n".join(m.get("content", "") for m in r["messages"])
def user(r): return full_prompt(r)   # the prompt as one text in either row format (owner 2026-12-06 06:21)


def test_names(chat, files):
    """Drawing names of the test samples: F-PLATE-200 for the factory, DC-0039-00396784 for DeepCAD."""
    out = set()
    for s in (l.strip() for l in open(chat, encoding="utf-8") if l.strip()):
        fam, num = s.rsplit("-", 1)
        if fam == "deepcad":
            d = json.load(open(os.path.join(files, f"{s}.truth.json"), encoding="utf-8"))["drawing"]
            out.add("DC-" + d.rsplit(" ", 1)[1])
        else: out.add(f"F-{fam.upper()}-{num}")
    return out


class Forbidden:
    def __init__(self, evals, chat, files, skills, frozen=None):
        self.frozen = Frozen(frozen) if frozen else Frozen()
        rows = [json.loads(l) for p in evals for l in open(p, encoding="utf-8") if l.strip()]
        self.eval_prompts = {user(r) for r in rows}
        self.eval_names = {m for r in rows for m in DRAWING.findall(user(r))}
        self.test_names = test_names(chat, files)
        self.exam_lines = {}   # line -> the exam-answer skill it comes from
        for p in glob.glob(os.path.join(skills, "*", "SKILL.md")):
            t = open(p, encoding="utf-8").read()
            if re.search(r"^exclude:.*CS-4L60", t, re.M):
                body = t.split("---", 2)[-1]
                for l in body.splitlines():
                    if len(l.strip()) >= 40: self.exam_lines.setdefault(l.strip(), os.path.basename(os.path.dirname(p)))

    def why(self, r):
        u, t = user(r), text(r)
        if u in self.eval_prompts: return "held-out turn"
        fz = self.frozen.why(r)
        if fz: return fz
        names = set(DRAWING.findall(t))
        if names & self.eval_names: return "held-out sample " + ", ".join(sorted(names & self.eval_names))
        if names & self.test_names: return "test sample " + ", ".join(sorted(names & self.test_names))
        for m in EXAMS:
            if m in t: return "exam marker " + m
        for l, sk in self.exam_lines.items():
            if l in t: return f"CS-4L60 exam-answer text ({sk})"
        return None

    def problems(self, rows):
        return [f"row {i}: {w}" for i, r in enumerate(rows) for w in [self.why(r)] if w]


def pick(sources, n, seed):
    rows = [r for s in sources for r in s]; random.Random(seed).shuffle(rows); return rows[:n]


def scan(argv, ctx_of):
    k = argv.index("--eval"); trains, evals = argv[1:k], argv[k + 1:]; ctx = ctx_of(evals)
    for p in trains:
        c = {}
        for l in open(p, encoding="utf-8"):
            if l.strip():
                w = ctx.why(json.loads(l)) or "clean"; w = w.split(" F-")[0].split(" DC-")[0].split(" set sample")[0]; c[w] = c.get(w, 0) + 1
        print(p, dict(sorted(c.items(), key=lambda x: -x[1])))
    print(ctx.frozen.note())
    return 0


def main(argv):
    root = os.path.join(os.path.dirname(__file__), "..", "..", "..")
    ctx_of = lambda evals: Forbidden(evals, f"{root}/tests/ai/spot/chat.txt", f"{root}/tests/ai/spot/files",
                                     f"{root}/app/src/debug/assets/ai/skills", os.environ.get("SS_FROZEN_MANIFEST"))
    if argv and argv[0] == "--scan": return scan(argv, ctx_of)
    seed = int(argv[argv.index("--seed") + 1]) if "--seed" in argv else 1
    if "--seed" in argv: i = argv.index("--seed"); argv = argv[:i] + argv[i + 2:]
    k = argv.index("--eval"); out, n, trains, evals = argv[0], int(argv[1]), argv[2:k], argv[k + 1:]
    ctx = ctx_of(evals)
    src = [[json.loads(l) for l in open(p, encoding="utf-8") if l.strip()] for p in trains]
    # leaky rows are dropped before the pick; the picked set is then checked again as a whole (the gate)
    clean = [[r for r in s if not ctx.why(r)] for s in src]
    dropped = sum(map(len, src)) - sum(map(len, clean))
    rows = pick(clean, n, seed); bad = ctx.problems(rows)
    print(f"calibration: {len(rows)} rows from {sum(map(len, src))} training rows ({dropped} refused before the pick); "
          f"{len(ctx.eval_prompts)} held-out prompts, {len(ctx.eval_names)} held-out samples, {len(ctx.test_names)} test "
          f"samples, {len(ctx.exam_lines)} CS-4L60 exam lines checked")
    if bad or len(rows) < n:
        print("PROBLEM: calibration gate:", bad[:5] or f"only {len(rows)} of {n} rows"); return 1
    with open(out, "w", encoding="utf-8") as f:
        # the app's prompt format: the system message, then the user message (owner 2026-12-06 06:21)
        for r in rows: f.write(json.dumps({"messages": [m for m in to_app(r)["messages"] if m.get("role") in ("system", "user")]}, ensure_ascii=False) + "\n")
    print("calibration gate: OK"); return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

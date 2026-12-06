#!/usr/bin/env python3
"""Owner 2026-12-06 16:40 Cairo (preview only): a few NEW user-guide questions (stage 4's how-to rows: src=howto in
solidsketch-ai-train-s4/train.jsonl, never trained in stages 1-2) asked to exported .litertlm files on CPU, the way the app
asks (system message + user text, greedy, 256 tokens; score_export.litert_asker). Prints question / expected / answers.
Usage: stage2_preview.py <s4 train.jsonl> <n> name=model.litertlm [name=model.litertlm ...] [--md out.md]"""
import hashlib, json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from app_format import prompt_messages, answer_text


def same(a, b):
    try: return json.loads(a) == json.loads(b)
    except Exception: return str(a).strip() == str(b).strip()


def pick(rows, n):
    """n how-to rows, English and Arabic alternating, in sha256 order of the question."""
    h = [r for r in rows if r.get("src") == "howto"]
    key = lambda r: hashlib.sha256(r["messages"][-2]["content"].encode()).hexdigest()
    en = sorted([r for r in h if prompt_messages(r)[-1]["content"].isascii()], key=key)
    ar = sorted([r for r in h if not prompt_messages(r)[-1]["content"].isascii()], key=key)
    out = []
    for a, b in zip(en, ar): out += [a, b]
    return out[:n]


def run(rows, askers):
    res = []
    for r in rows:
        pm = prompt_messages(r); want = answer_text(r)
        res.append({"question": pm[-1]["content"], "section": r.get("sample"), "expected": want,
                    "answers": {name: (lambda g: {"got": g, "exact": same(g, want)})(ask(pm)) for name, ask in askers.items()}})
    return res


def markdown(res):
    names = list(res[0]["answers"]) if res else []
    cut = lambda s: str(s).replace("|", "/").replace("\n", " ")[:220]
    md = ["| question | expected | " + " | ".join(names) + " |", "|---|---|" + "---|" * len(names)]
    for r in res:
        md.append(f"| {cut(r['question'])} | {cut(r['expected'])} | " + " | ".join(("OK " if r["answers"][k]["exact"] else "") + cut(r["answers"][k]["got"]) for k in names) + " |")
    return "\n".join(md)


def main(argv):
    md_out = None
    if "--md" in argv: i = argv.index("--md"); md_out = argv[i + 1]; argv = argv[:i] + argv[i + 2:]
    rows = [json.loads(l) for l in open(argv[0], encoding="utf-8") if l.strip()]; n = int(argv[1])
    from score_export import litert_asker
    askers = {a.split("=", 1)[0]: litert_asker(a.split("=", 1)[1]) for a in argv[2:]}
    res = run(pick(rows, n), askers); md = markdown(res); print(md)
    if md_out: open(md_out, "w", encoding="utf-8").write(md + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

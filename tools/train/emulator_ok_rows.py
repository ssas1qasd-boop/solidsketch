#!/usr/bin/env python3
"""Owner 2026-12-07 ~03:20 (emulator_ok, option c): rows from the real model's CORRECT emulator answers on NEW look-alike
chat samples (emulator_ok_samples.py). A sample counts when its measure matches its truth.json (body count, sorted box
± 0.05 mm, volume ± 0.5 %, the spot check's rule); then every model turn of its request (gemma_server log ai-turns.txt:
the session's system, the user text sent, the answer) becomes a row {sample, messages, ok: true, kind}. Chat-test ids are
never used. Request k of a run = sessions r<k>-... (the steps' order).
Usage: emulator_ok_rows.py <truth dir> <out.jsonl> <emulator-out dir>... [--chat chat.txt]"""
import collections, json, os, re, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "evalsets"))
from frozen import CHAT, sid, sample_number, EMULATOR_OK_FROM

B = re.compile(r"(\S+ \d+) bbox ([\d.]+) x ([\d.]+) x ([\d.]+) z (-?[\d.]+)\.\.(-?[\d.]+) volume ([\d.]+)")


def correct(truth, detail):
    got = [(sorted(map(float, m.group(2, 3, 4))), float(m.group(7))) for m in B.finditer(detail or "")]
    want = truth["check"]
    if len(got) != len(want): return False
    free = list(got)
    for w in want:
        wb = sorted(w["bbox"]); hit = next((g for g in free if all(abs(a - b) <= 0.05 for a, b in zip(g[0], wb)) and abs(g[1] - w["volume"]) <= 0.005 * w["volume"]), None)
        if hit is None: return False
        free.remove(hit)
    return True


def rows(dirs, truth_dir, chat=CHAT):
    taken = {l.strip() for l in open(chat, encoding="utf-8") if l.strip()} if chat and os.path.exists(chat) else set()
    out = []
    for d in dirs:
        order, measure = [], {}
        for line in open(os.path.join(d, "steps.md"), encoding="utf-8", errors="replace"):
            c = [x.strip() for x in line.split("|")]
            if len(c) < 6: continue
            m = re.match(r"C (\S+) (chat|measure)$", c[2])
            if not m: continue
            if m.group(2) == "chat": order.append(m.group(1))
            else: measure[m.group(1)] = c[5]
        sess = collections.defaultdict(list); system = {}
        p = os.path.join(d, "ai-turns.txt")
        for l in (open(p, encoding="utf-8", errors="replace") if os.path.exists(p) else []):
            try: x = json.loads(l)
            except Exception: continue
            k = re.match(r"r(\d+)-", str(x.get("id", "")))
            if not k: continue
            if "open" in x: system[x["id"]] = x["open"]
            elif "answer" in x: sess[int(k.group(1))].append(dict(x, system=system.get(x["id"], "")))
        for k, s in enumerate(order, 1):
            s = sid(s); n = sample_number(s)
            if s in taken or n is None or n < EMULATOR_OK_FROM: continue
            tp = os.path.join(truth_dir, f"{s}.truth.json")
            if not os.path.exists(tp) or not correct(json.load(open(tp)), measure.get(s, "")): continue
            for t in sess.get(k, []):
                out.append({"sample": s, "ok": True, "kind": "emulator_ok",
                            "messages": [{"role": "system", "content": t["system"]}, {"role": "user", "content": t["sent"]}, {"role": "assistant", "content": t["answer"]}]})
    return out


if __name__ == "__main__":
    a = sys.argv[1:]; chat = a[a.index("--chat") + 1] if "--chat" in a else CHAT
    a = [x for i, x in enumerate(a) if x != "--chat" and (i == 0 or a[i - 1] != "--chat")]
    r = rows(a[2:], a[0], chat)
    with open(a[1], "w", encoding="utf-8") as f:
        for x in r: f.write(json.dumps(x, ensure_ascii=False) + "\n")
    print(len(r), "emulator_ok rows from", len({x["sample"] for x in r}), "correct new samples")

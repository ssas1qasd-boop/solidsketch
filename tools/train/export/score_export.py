#!/usr/bin/env python3
"""Owner 2026-12-05: after every export (trained, final, quantized) the exported .litertlm itself answers 20 of the 150
held-out turns on CPU. It must be close to the training score on the same 20 (eval.json of the stage: about 127/150 ->
about 17/20); near the base score (0) means the training was lost in the export: STOP.
The 150 are rebuilt as train.py does (version 1's eval.jsonl, random.Random(1).shuffle, first 150) and checked against
the stage's eval.json answers; the 20 are the first 20 of them. Greedy decoding (top_k 1), 256 output tokens as in train.py.
Review 2026-12-06: n is 100 by default (SS_EXPORT_N or the 5th argument; was 20) and the margins grow with it:
close = max(3, 5 % of n), near the base = max(2, 10 % of n) (thresholds()).
Usage: python3 score_export.py <model.litertlm> <eval.jsonl> <stage eval.json> <out.json> [n]
Exit: 0 ok, 4 near the base (training lost), 5 not close to the training score, 3 held-out set mismatch."""
import json, math, os, random, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from app_format import to_app, prompt_messages, answer_text

N_HELD = 150; CLOSE = 3; NEAR_BASE = 2   # pass: got >= trained - CLOSE; stop: got <= base + NEAR_BASE


def same(a, b):
    try: return json.loads(a) == json.loads(b)
    except Exception: return a.strip() == b.strip()


def held_out(eval_rows):
    ev = list(eval_rows); random.Random(1).shuffle(ev); return [to_app(r) for r in ev[:N_HELD]]   # app format (owner 06:21)


def expected(ev, stage, n):
    """Training and base scores on the first n held-out turns, from the stage's eval.json; the set must match."""
    tr, ba = stage["trained"]["rows"], stage["base"]["rows"]
    if len(tr) < n or any(tr[i]["want"] != answer_text(ev[i]) for i in range(n)):
        raise SystemExit(3)
    return sum(same(tr[i]["got"], tr[i]["want"]) for i in range(n)), sum(same(ba[i]["got"], ba[i]["want"]) for i in range(n))


def thresholds(n):
    """(close, near the base) for n turns: 20 -> (3, 2) as before, 100 -> (5, 10)."""
    return max(CLOSE, math.ceil(0.05 * n)), max(NEAR_BASE, n // 10)


def verdict(got, trained, base, n=20):
    CLOSE, NEAR_BASE = thresholds(n)
    if got <= base + NEAR_BASE: return 4, f"STOP: {got} is near the base ({base}): the training was lost in the export"
    if got < trained - CLOSE: return 5, f"STOP: {got} is not close to the training score ({trained})"
    return 0, f"OK: close to the training score ({trained}), far from the base ({base})"


def answer_all(ask, ev):
    return [ask(prompt_messages(r)) for r in ev]


def litert_asker(path):
    import litert_lm
    e = litert_lm.Engine(path, max_num_tokens=4096)
    def ask(msgs):
        """As the app asks (AiService.kt): the system prompt as the conversation's system message, then the user text."""
        sy = next((m["content"] for m in msgs if m["role"] == "system"), None); us = [m["content"] for m in msgs if m["role"] == "user"][-1]
        kw = {"system_message": sy} if sy else {}
        c = e.create_conversation(sampler_config=litert_lm.SamplerConfig(top_k=1, temperature=0.0), **kw)
        r = c.send_message(us, max_output_tokens=256)
        return "".join(getattr(x, "text", "") for x in r.contents).strip()
    return ask


def main(argv, asker=litert_asker):
    model, evp, stagep, out = argv[:4]; n = int(argv[4]) if len(argv) > 4 else int(os.environ.get("SS_EXPORT_N") or 100)
    ev = held_out(json.loads(l) for l in open(evp, encoding="utf-8") if l.strip())[:n]
    stage = json.load(open(stagep, encoding="utf-8"))
    try: trained, base = expected(ev, stage, n)
    except SystemExit:
        print("PROBLEM: the held-out turns do not match the stage's eval.json"); return 3
    t0 = time.time(); got_txt = answer_all(asker(model), ev)
    got = sum(same(g, answer_text(r)) for g, r in zip(got_txt, ev))
    rc, msg = verdict(got, trained, base, n)
    print(f"exported file on {n} held-out turns: {got}/{n} (training {trained}/{n}, base {base}/{n}) in "
          f"{(time.time() - t0) / 60:.1f} min. {msg}")
    json.dump({"n": n, "exported": got, "trained": trained, "base": base, "rc": rc, "verdict": msg,
               "rows": [{"got": g, "want": answer_text(r)} for g, r in zip(got_txt, ev)]},
              open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    return rc


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

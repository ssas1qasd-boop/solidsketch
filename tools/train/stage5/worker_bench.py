#!/usr/bin/env python3
"""Stage 5 worker-model study (docs/ai/STAGE5.md section 4): a small model (FunctionGemma 270M, Gemma 3 1B ...) on the
frozen worker test set (200 tool-language tasks, 20 per command), through LiteRT-LM on the CPU, with the coordinator's
own tool definitions (worker_system.txt = AiAgent.SYSTEM_PROMPT) and, optionally, the app's grammar (grammar.txt).
A task passes when the first answer is the gold tool call (same tool and keys; numbers within 1 % or 0.01).
Then parallelism: (a) one engine, N conversations sent at the same time from N threads; (b) N engine copies, one
conversation each. For both: wall time against one after another, and the process RSS.
Writes <out>.json and prints BENCH lines. Usage:
  worker_bench.py --model m.litertlm --name fg270m --tasks worker_test.jsonl --out bench-fg270m [--grammar] [--n 200] [--par 4]"""
import json, math, os, re, sys, threading, time

HERE = os.path.dirname(os.path.abspath(__file__))
BODIES = ('Bodies: "Body 1": 80.0 x 80.0 x 10.0 mm at x 0.0, y 0.0, z 0.0..10.0, volume 64000.0 mm3; '
          '"Body 2": 20.0 x 20.0 x 30.0 mm at x 0.0, y 0.0, z 10.0..40.0, volume 12000.0 mm3 [last]')


def close(a, b):
    if isinstance(a, bool) or isinstance(b, bool): return a == b
    if isinstance(a, (int, float)) and isinstance(b, (int, float)): return abs(a - b) <= max(0.01, 0.01 * abs(b))
    if isinstance(a, list) and isinstance(b, list): return len(a) == len(b) and all(close(x, y) for x, y in zip(a, b))
    if isinstance(a, dict) and isinstance(b, dict): return set(a) == set(b) and all(close(a[k], b[k]) for k in b)
    return str(a).strip().lower() == str(b).strip().lower()


def first_json(text):
    s = text.find("{"); e = text.rfind("}")
    if s < 0 or e <= s: return None
    try: return json.loads(text[s:e + 1])
    except Exception: return None


def passed(answer, gold):
    got = first_json(answer); want = json.loads(gold)
    return got is not None and got.get("tool") == want["tool"] and close(got, want)


def lenient(answer, gold):
    """The same call written another way: in a code fence, or as {"tool": X, "arguments": {...}} / {"name": X, ...}."""
    got = first_json(answer.replace("```json", "").replace("```", ""))
    if got is None: return False
    if "arguments" in got and isinstance(got["arguments"], dict):
        got = dict({"tool": got.get("tool") or got.get("name")}, **got["arguments"])
    if "name" in got and "tool" not in got: got["tool"] = got.pop("name")
    want = json.loads(gold)
    return got.get("tool") == want["tool"] and close(got, want)


def rss_mb():
    try:
        for l in open("/proc/self/status"):
            if l.startswith("VmRSS:"): return int(l.split()[1]) // 1024
    except Exception: pass
    return -1


def run(engine_factory, tasks, system, regex, par):
    """[system]: one text for every task, or a dict command -> text (each tool's own compact definition)."""
    sys_of = (lambda t: system[t["command"]]) if isinstance(system, dict) else (lambda t: system)
    """Pass rate per command and timing with one engine; then (a) / (b) parallelism. engine_factory() -> an engine with
    create_conversation(system) -> conv with send(text, regex) -> text (thin wrapper, so tests use a fake)."""
    eng = engine_factory(); rss1 = rss_mb()
    per = {}; rows = []; t_all = time.time()
    for t in tasks:
        c = eng.create_conversation(sys_of(t)); t0 = time.time()
        a = c.send(BODIES + "\nTask: " + t["task"], regex); ms = int((time.time() - t0) * 1000); c.close()
        ok = passed(a, t["gold"]); k = per.setdefault(t["command"], [0, 0]); k[0] += ok; k[1] += 1
        rows.append({"id": t["id"], "command": t["command"], "ok": ok, "lenient": ok or lenient(a, t["gold"]), "ms": ms, "answer": a[:300]})
    seq_s = time.time() - t_all
    probe = tasks[:par * 2] if len(tasks) >= par * 2 else tasks

    def batch(engines):
        out = [None] * len(probe); th = []
        def work(i):
            e = engines[i % len(engines)]; c = e.create_conversation(sys_of(probe[i])); out[i] = c.send(BODIES + "\nTask: " + probe[i]["task"], regex); c.close()
        t0 = time.time()
        for i in range(len(probe)):
            th.append(threading.Thread(target=work, args=(i,))); th[-1].start()
            if len(th) % par == 0:
                for x in th[-par:]: x.join()
        for x in th: x.join()
        return time.time() - t0
    t0 = time.time()
    for p in probe:
        c = eng.create_conversation(sys_of(p)); c.send(BODIES + "\nTask: " + p["task"], regex); c.close()
    one_by_one = time.time() - t0
    a_s = batch([eng]); rss_a = rss_mb()
    more = [engine_factory() for _ in range(par - 1)]; rss_b = rss_mb()
    b_s = batch([eng] + more)
    return {"pass": sum(r["ok"] for r in rows), "lenient_pass": sum(r["lenient"] for r in rows), "of": len(rows), "per_command": per, "seq_s": round(seq_s, 1),
            "ms_per_task": int(1000 * seq_s / max(1, len(rows))), "rss_one_engine_mb": rss1,
            "parallel": {"tasks": len(probe), "one_by_one_s": round(one_by_one, 1),
                         "a_one_engine_par_s": round(a_s, 1), "a_speedup": round(one_by_one / max(a_s, 1e-6), 2), "a_rss_mb": rss_a,
                         "b_engines": par, "b_par_s": round(b_s, 1), "b_speedup": round(one_by_one / max(b_s, 1e-6), 2), "b_rss_mb": rss_b},
            "rows": rows}


class LiteRt:
    """The real engine (litert_lm, as tools/ai_loop/gemma_server.py uses it)."""
    def __init__(self, path, ctx=4096):
        import litert_lm
        self.lm = litert_lm; self.e = litert_lm.Engine(path, max_num_tokens=ctx)

    def create_conversation(self, system):
        lm = self.lm
        c = self.e.create_conversation(system_message=system,
            constrained_decoding_config=lm.ConstrainedDecodingConfig(True, lm.LiteRtLmConstraintProviderType.LL_GUIDANCE))

        class C:
            def send(_, text, regex):
                fmt = lm.ResponseFormat.regex(regex) if regex else None
                r = c.send_message(text, response_format=fmt, max_output_tokens=300)
                return "".join(getattr(x, "text", "") for x in r.contents)
            def close(_): c.close()
        return C()


def main(argv):
    def opt(k, d=None): return argv[argv.index(k) + 1] if k in argv else d
    tasks = [json.loads(l) for l in open(opt("--tasks"), encoding="utf-8") if l.strip()][::int(opt("--every", "1"))][:int(opt("--n", "200"))]
    # each tool's own definition, as the app's map tasks get it (AiAgent.systemFor(setOf(tool))); --full-system = all tools
    # (2,817 tokens: more than the stock FunctionGemma export's 1,024-token window, run 47730785042)
    system = open(os.path.join(HERE, "worker_system.txt"), encoding="utf-8").read() if "--full-system" in argv else \
        json.load(open(os.path.join(HERE, "worker_systems.json"), encoding="utf-8"))
    regex = open(os.path.join(HERE, "grammar.txt"), encoding="utf-8").read() if "--grammar" in argv else None
    t0 = time.time(); model = opt("--model")
    res = run(lambda: LiteRt(model), tasks, system, regex, int(opt("--par", "4")))
    res.update({"name": opt("--name"), "model": os.path.basename(model), "grammar": regex is not None, "system": "full" if "--full-system" in argv else "per tool", "total_s": round(time.time() - t0, 1),
                "size_mb": os.path.getsize(model) // (1 << 20)})
    json.dump(res, open(opt("--out") + ".json", "w"), indent=1)
    print(f"BENCH {res['name']} grammar={res['grammar']} system={res['system']} pass {res['pass']}/{res['of']} (lenient {res['lenient_pass']}) {res['ms_per_task']} ms/task rss {res['rss_one_engine_mb']} MB "
          f"size {res['size_mb']} MB par a x{res['parallel']['a_speedup']} (rss {res['parallel']['a_rss_mb']}) b x{res['parallel']['b_speedup']} (rss {res['parallel']['b_rss_mb']})")
    print("BENCH per command " + json.dumps(res["per_command"]))
    for r in res["rows"][:: max(1, len(res["rows"]) // 10)]: print("BENCH sample " + json.dumps(r, ensure_ascii=False)[:400])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

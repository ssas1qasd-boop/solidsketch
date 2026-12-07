#!/usr/bin/env python3
"""Stage 5 LoRA-per-role cost (lora_bench.sh): llama-server with the base alone, then with 4 role adapters loaded
(--lora-init-without-apply); per-request adapters ("lora": [{"id", "scale"}]). Measures RSS, time per request with no
adapter / the same adapter again / a switched adapter, and 4 parallel slots with 4 different adapters vs one adapter.
Prints LORA lines, writes --out json."""
import json, os, subprocess, sys, threading, time, urllib.request

PROMPT = "Bodies: none\nTask: make a flange 80 mm diameter 10 mm thick with 4 holes of 8 mm on a 60 mm circle\n"


def rss_mb(pid):
    try:
        for l in open(f"/proc/{pid}/status"):
            if l.startswith("VmRSS:"): return int(l.split()[1]) // 1024
    except Exception: pass
    return -1


def summarize(ms):
    ms = sorted(ms)
    return {"n": len(ms), "median_ms": ms[len(ms) // 2] if ms else -1, "mean_ms": int(sum(ms) / len(ms)) if ms else -1}


def post(port, body, timeout=600):
    r = urllib.request.Request(f"http://127.0.0.1:{port}/completion", json.dumps(body).encode(), {"Content-Type": "application/json"})
    t = time.time(); json.loads(urllib.request.urlopen(r, timeout=timeout).read()); return int((time.time() - t) * 1000)


def start(server, base, loras, port, slots):
    args = [server, "-m", base, "--port", str(port), "-c", str(2048 * slots), "-np", str(slots), "--threads", "4"]
    for l in loras: args += ["--lora", l]
    if loras: args.append("--lora-init-without-apply")
    p = subprocess.Popen(args, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True)
    t0 = time.time()
    while time.time() - t0 < 600:
        try:
            if json.loads(urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=5).read()).get("status") == "ok": break
        except Exception: time.sleep(1)
        if p.poll() is not None: raise SystemExit("server ended: " + p.stderr.read()[-800:])
    return p, int((time.time() - t0) * 1000)


def req(k, n=32):
    b = {"prompt": PROMPT, "n_predict": n, "temperature": 0, "cache_prompt": False}
    if k is not None: b["lora"] = [{"id": i, "scale": 1.0 if i == k else 0.0} for i in range(4)]
    return b


def main(argv):
    def opt(k): return argv[argv.index(k) + 1]
    server, base, name = opt("--server"), opt("--base"), opt("--name")
    loras = argv[argv.index("--loras") + 1: argv.index("--name")]
    res = {"name": name, "base_mb": os.path.getsize(base) // (1 << 20), "adapter_mb": round(os.path.getsize(loras[0]) / (1 << 20), 1)}
    p, ms = start(server, base, [], 8790, 4); res["base_load_ms"] = ms; res["rss_base_mb"] = rss_mb(p.pid)
    res["no_adapter"] = summarize([post(8790, req(None)) for _ in range(5)]); p.terminate(); p.wait()
    p, ms = start(server, base, loras, 8791, 4); res["with_adapters_load_ms"] = ms; res["rss_with_4_adapters_mb"] = rss_mb(p.pid)
    try:
        post(8791, req(0))
        res["same_adapter_again"] = summarize([post(8791, req(0)) for _ in range(5)])
        res["switched_adapter"] = summarize([post(8791, req(k % 4)) for k in range(1, 9)])

        def par(ks):
            out = []; th = [threading.Thread(target=lambda k=k: out.append(post(8791, req(k)))) for k in ks]
            t = time.time(); [x.start() for x in th]; [x.join() for x in th]; return int((time.time() - t) * 1000)
        res["parallel_4_same_adapter_ms"] = par([0, 0, 0, 0]); res["parallel_4_different_adapters_ms"] = par([0, 1, 2, 3])
        res["one_request_ms"] = res["same_adapter_again"]["median_ms"]
    except Exception as e:
        res["error"] = repr(e)[:300]
    res["rss_after_mb"] = rss_mb(p.pid); p.terminate(); p.wait()
    json.dump(res, open(opt("--out"), "w"), indent=1)
    print("LORA " + json.dumps(res))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

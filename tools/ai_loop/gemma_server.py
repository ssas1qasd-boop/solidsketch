"""SKILLS-LOOP harness, the model side: the REAL Gemma 4 E2B (CPU build gemma-4-E2B-it.litertlm, same repo as the APK's
sm8750 NPU file) behind a tiny local HTTP API, so the JVM harness (AiLoopTest) drives it with the app's own Kotlin code
(AiAgents / AiAgent / AiSkills / AiCommands.REGEX) and the app's own geometry (libsscore_jni.so).

  POST /open  {"id", "system"}                    -> {"ok":true}
  POST /send  {"id", "text", "image"?, "regex"?}  -> {"text", "ms"}
  POST /close {"id"}
  GET  /info                                      -> {"model", "ctx"}
Every turn is appended to the log file (--log). Usage:
  python -I tools/ai_loop/gemma_server.py --model /path/gemma-4-E2B-it.litertlm --port 8765 --log logs/ai_loop_turns.jsonl
"""
import argparse, json, os, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import litert_lm

ap = argparse.ArgumentParser()
ap.add_argument("--model", required=True)
ap.add_argument("--port", type=int, default=8765)
ap.add_argument("--ctx", type=int, default=8192)
ap.add_argument("--log", default="")
a = ap.parse_args()
litert_lm.set_min_log_severity(litert_lm.LogSeverity.ERROR) if hasattr(litert_lm, "LogSeverity") else None
t0 = time.time()
engine = litert_lm.Engine(a.model, max_num_tokens=a.ctx, vision_backend=litert_lm.Backend.CPU() if hasattr(litert_lm.Backend, "CPU") else None,
                          cache_dir=os.makedirs(cd := os.path.join(os.path.dirname(os.path.abspath(a.log or ".")), "litert_cache"), exist_ok=True) or cd)
print(f"loaded {a.model} in {time.time() - t0:.1f} s, ctx {a.ctx}", flush=True)
lock = threading.Lock()  # one model, one turn at a time (as the phone's one NPU)
convs, systems = {}, {}


def log(rec):
    if a.log:
        with open(a.log, "a", encoding="utf-8") as f:
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")


class H(BaseHTTPRequestHandler):
    def log_message(self, *x):
        pass

    def reply(self, obj, code=200):
        b = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(b)))
        self.end_headers(); self.wfile.write(b)

    def do_GET(self):
        self.reply({"model": os.path.basename(a.model), "ctx": a.ctx})

    def do_POST(self):
        try:
            req = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
            sid = req.get("id", "")
            if self.path == "/open":
                with lock:
                    if sid in convs: convs.pop(sid).close()
                    # owner 2026-12-06 23:30: a warm map turn after a repeat (AiRemote.openHot sends top_k / top_p / temperature)
                    warm = {"sampler_config": litert_lm.SamplerConfig(top_k=int(req["top_k"]), top_p=float(req.get("top_p", 0.95)), temperature=float(req["temperature"]))} if "temperature" in req else {}
                    convs[sid] = engine.create_conversation(system_message=req["system"], **warm,
                        constrained_decoding_config=litert_lm.ConstrainedDecodingConfig(True, litert_lm.LiteRtLmConstraintProviderType.LL_GUIDANCE))
                    systems[sid] = req["system"]
                log({"t": time.time(), "id": sid, "open": req["system"]})
                return self.reply({"ok": True})
            if self.path == "/close":
                with lock:
                    c = convs.pop(sid, None)
                    if c: c.close()
                return self.reply({"ok": True})
            if self.path == "/send":
                with lock:
                    c = convs[sid]
                    fmt = litert_lm.ResponseFormat.regex(req["regex"]) if req.get("regex") else None
                    if req.get("image_b64"):  # the app on the emulator sends the picture's bytes
                        import base64, tempfile
                        f = tempfile.NamedTemporaryFile(suffix=".jpg", delete=False); f.write(base64.b64decode(req["image_b64"])); f.close()
                        req["image"] = f.name
                    if req.get("image"):
                        msg = {"role": "user", "content": [{"type": "image", "path": req["image"]}, {"type": "text", "text": req["text"]}]}
                    else:
                        msg = req["text"]
                    t = time.time()
                    r = c.send_message(msg, response_format=fmt, max_output_tokens=req.get("max", 400))
                    text = "".join(getattr(x, "text", "") for x in r.contents)
                    ms = int((time.time() - t) * 1000)
                log({"t": time.time(), "id": sid, "sent": req["text"], "image": req.get("image"), "answer": text, "ms": ms})
                return self.reply({"text": text, "ms": ms})
            self.reply({"error": "unknown path"}, 404)
        except Exception as e:  # noqa
            log({"t": time.time(), "error": repr(e)})
            self.reply({"error": repr(e)}, 500)


ThreadingHTTPServer(("127.0.0.1", a.port), H).serve_forever()

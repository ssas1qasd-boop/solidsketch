"""Owner 2026-12-16: the same 1000 role questions as the Qualcomm test (lora-1000-questions.csv, made by the NPU thread), run on
Kaggle on the model BEFORE compression: Gemma 4 E2B fp16 + the stage 4 adapter merged in + the 4 stage 5 role LoRAs (worker,
retry, judge, plan), each question with the LoRA of its role. The prompt is the app's gemma4 text as written in the file (no chat
template), greedy, 200 new tokens at most (as the device test). Pass = reply == expected (both stripped), as the role evals.
Output: /kaggle/working/q1000-results.csv (id, role, pass, prompt, expected, reply) + q1000-totals.json, written as it goes."""
import csv, glob, json, os, sys, time
import importlib.util as _iu, subprocess as _sp
# Kaggle image Dec 2026: peft needs torchao > 0.16 or none at all; the image has 0.10 (as kernel_worker.py). We use no torchao.
if _iu.find_spec("torchao") is not None: _sp.run([sys.executable, "-m", "pip", "uninstall", "-y", "-q", "torchao"], check=False)

csv.field_size_limit(10**9)
OUT = "/kaggle/working"; ROLES = ("worker", "retry", "judge", "plan")


def find_model():
    hits = [os.path.dirname(f) for f in glob.glob("/kaggle/input/**/config.json", recursive=True) if "gemma-4-e2b-it" in f]
    if not hits: raise SystemExit("STOP: no gemma-4-e2b-it input")
    return sorted(hits, key=len)[0]


def adapter_dir(kernel, sub=None):
    fs = [f for f in glob.glob("/kaggle/input/**/adapter_model.safetensors", recursive=True) if kernel in f and (sub is None or f"/{sub}/" in f)]
    fs.sort(key=lambda p: ("resume" not in p, len(p)))
    if not fs: raise SystemExit(f"STOP: no adapter for {kernel} {sub or ''}")
    return os.path.dirname(fs[0])


def questions():
    fs = [f for f in glob.glob("/kaggle/input/**/*.csv", recursive=True) if "1000" in os.path.basename(f)]
    if not fs: raise SystemExit("STOP: no questions csv")
    rows = list(csv.DictReader(open(fs[0], encoding="utf-8")))
    cols = rows[0].keys(); low = {c.lower().strip(): c for c in cols}
    pick = lambda *names: next((low[n] for n in names if n in low), None)
    ci, cr, cp = pick("id", "qid"), pick("role"), pick("prompt")
    ce = pick("expected", "gold", "expected answer", "expected_answer", "answer")
    if not (cr and cp and ce): raise SystemExit(f"STOP: columns not understood: {list(cols)}")
    print("questions file", fs[0], "rows", len(rows), "columns", list(cols), flush=True)
    return [{"id": (r[ci] if ci else str(i + 1)), "role": r[cr].strip().lower(), "prompt": r[cp], "expected": r[ce]} for i, r in enumerate(rows)]


def main():
    try: import peft  # noqa
    except ImportError: os.system("pip install -q peft")
    import torch
    from transformers import AutoTokenizer, AutoModelForCausalLM
    from peft import PeftModel
    qs = questions(); bad = [q for q in qs if q["role"] not in ROLES]
    if bad: raise SystemExit(f"STOP: unknown roles {sorted({q['role'] for q in bad})}")
    base = find_model(); tok = AutoTokenizer.from_pretrained(base)
    model = AutoModelForCausalLM.from_pretrained(base, torch_dtype=torch.float16, device_map="auto", max_memory={0: "7GiB", 1: "8GiB"})
    dm = set(str(v) for v in (getattr(model, "hf_device_map", None) or {}).values())
    if dm & {"cpu", "disk", "meta"}: raise SystemExit(f"STOP: part of the model is off the GPUs: {sorted(dm)}")
    s4 = adapter_dir("solidsketch-lora-s4"); model = PeftModel.from_pretrained(model, s4).merge_and_unload(); print("merged stage 4", s4, flush=True)
    model = PeftModel.from_pretrained(model, adapter_dir("solidsketch-s5w-stage4-e2b-worker", "adapter-worker"), adapter_name="worker")
    for r in ROLES[1:]:
        d = adapter_dir(f"solidsketch-s5w-stage4-e2b-{r}", f"adapter-{r}"); model.load_adapter(d, adapter_name=r); print("role", r, d, flush=True)
    model.eval(); dev = model.get_input_embeddings().weight.device
    bos = True; print("bos id", tok.bos_token_id, flush=True)
    tot = {r: [0, 0] for r in ROLES}; t0 = time.time()
    f = open(os.path.join(OUT, "q1000-results.csv"), "w", encoding="utf-8", newline=""); w = csv.writer(f)
    w.writerow(["id", "role", "pass", "prompt", "expected", "reply"])
    order = sorted(range(len(qs)), key=lambda i: ROLES.index(qs[i]["role"]))   # one adapter switch per role
    cur = None
    for n, i in enumerate(order):
        q = qs[i]
        if q["role"] != cur: model.set_adapter(q["role"]); cur = q["role"]
        t = tok(q["prompt"], add_special_tokens=False).input_ids
        if not q["prompt"].startswith("<bos>"): t = [tok.bos_token_id] + t   # the app prompt and the training template start with <bos> (test_app_format.py); run 1 had none
        ids = torch.tensor([t], device=dev)
        with torch.no_grad():
            out = model.generate(input_ids=ids, max_new_tokens=200, do_sample=False)
        got = tok.decode(out[0, ids.shape[1]:], skip_special_tokens=True)
        got = got.split("<turn|>")[0].strip()
        ok = got == q["expected"].strip(); tot[q["role"]][0] += ok; tot[q["role"]][1] += 1
        w.writerow([q["id"], q["role"], "pass" if ok else "fail", q["prompt"], q["expected"], got]); f.flush()
        if (n + 1) % 25 == 0:
            print(f"{n + 1}/{len(qs)} {round((time.time() - t0) / 60, 1)} min", {r: f"{a}/{b}" for r, (a, b) in tot.items()}, flush=True)
            json.dump({"done": n + 1, "of": len(qs), "totals": tot}, open(os.path.join(OUT, "q1000-totals.json"), "w"))
    f.close()
    json.dump({"done": len(qs), "of": len(qs), "totals": tot, "minutes": round((time.time() - t0) / 60, 1), "bos": bos},
              open(os.path.join(OUT, "q1000-totals.json"), "w"))
    print("TOTALS", tot, flush=True)


if __name__ == "__main__":
    main()

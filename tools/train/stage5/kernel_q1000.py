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
# stage 6 (plan 6-a.3, owner 2026-12-17): the stage 6 model (solidsketch-lora-s6b best checkpoint merged) with BOTH role sets, the
# new stage 6 LoRAs (solidsketch-s6w-<role>) and the stage 5 ones (solidsketch-s5w-stage4-e2b-<role>); choice.json keeps a
# new LoRA only when it beats its role's 1000-run number, else the stage 5 one. The push script sets STAGE = 6.
STAGE = 5; BAR = {"worker": 238, "retry": 230, "judge": 228, "plan": 249}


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
    if STAGE == 6:
        b6 = adapter_dir("solidsketch-lora-s6b", "adapter"); model = PeftModel.from_pretrained(model, b6).merge_and_unload(); print("merged stage 6", b6, flush=True)
        sets = {"new": "solidsketch-s6w-{r}", "old": "solidsketch-s5w-stage4-e2b-{r}"}
    else:
        s4 = adapter_dir("solidsketch-lora-s4"); model = PeftModel.from_pretrained(model, s4).merge_and_unload(); print("merged stage 4", s4, flush=True)
        sets = {"": "solidsketch-s5w-stage4-e2b-{r}"}
    first = True
    for tag, kn in sets.items():
        for r in ROLES:
            d = adapter_dir(kn.format(r=r), f"adapter-{r}"); name = (tag + "-" if tag else "") + r
            if first: model = PeftModel.from_pretrained(model, d, adapter_name=name); first = False
            else: model.load_adapter(d, adapter_name=name)
            print("role", name, d, flush=True)
    model.eval(); dev = model.get_input_embeddings().weight.device
    bos = True; print("bos id", tok.bos_token_id, flush=True)
    tags = list(sets); tot = {(t + "-" if t else "") + r: [0, 0] for t in tags for r in ROLES}; t0 = time.time()
    f = open(os.path.join(OUT, "q1000-results.csv"), "w", encoding="utf-8", newline=""); w = csv.writer(f)
    w.writerow(["id", "role", "set", "pass", "prompt", "expected", "reply"])
    order = [(t, i) for t in tags for i in sorted(range(len(qs)), key=lambda i: ROLES.index(qs[i]["role"]))]   # one adapter switch per role
    cur = None
    for n, (tag, i) in enumerate(order):
        q = qs[i]; name = (tag + "-" if tag else "") + q["role"]
        if name != cur: model.set_adapter(name); cur = name
        t = tok(q["prompt"], add_special_tokens=False).input_ids
        if not q["prompt"].startswith("<bos>"): t = [tok.bos_token_id] + t   # the app prompt and the training template start with <bos> (test_app_format.py); run 1 had none
        ids = torch.tensor([t], device=dev)
        with torch.no_grad():
            out = model.generate(input_ids=ids, max_new_tokens=200, do_sample=False)
        got = tok.decode(out[0, ids.shape[1]:], skip_special_tokens=True)
        got = got.split("<turn|>")[0].strip()
        ok = got == q["expected"].strip(); tot[name][0] += ok; tot[name][1] += 1
        w.writerow([q["id"], q["role"], tag, "pass" if ok else "fail", q["prompt"], q["expected"], got]); f.flush()
        if (n + 1) % 25 == 0:
            print(f"{n + 1}/{len(order)} {round((time.time() - t0) / 60, 1)} min", {r: f"{a}/{b}" for r, (a, b) in tot.items()}, flush=True)
            json.dump({"done": n + 1, "of": len(order), "totals": tot}, open(os.path.join(OUT, "q1000-totals.json"), "w"))
    f.close()
    if STAGE == 6:   # the fallback rule: a new LoRA ships only above its role's 1000-run number
        ch = {}
        for r in ROLES:
            nw, od = tot["new-" + r][0], tot["old-" + r][0]
            ch[r] = {"new_on_s6": nw, "old_on_s6": od, "bar": BAR[r], "pick": "new" if nw > BAR[r] else "old",
                     "why": f"new {nw} {'>' if nw > BAR[r] else '<='} {BAR[r]}" + ("" if od >= BAR[r] else f"; the stage 5 LoRA on the stage 6 model gets {od} < {BAR[r]}: check the stage 4 model with the stage 5 LoRAs before shipping")}
        json.dump(ch, open(os.path.join(OUT, "choice.json"), "w"), indent=1); print("CHOICE", json.dumps(ch), flush=True)
    json.dump({"done": len(order), "of": len(order), "totals": tot, "minutes": round((time.time() - t0) / 60, 1), "bos": bos},
              open(os.path.join(OUT, "q1000-totals.json"), "w"))
    print("TOTALS", tot, flush=True)


if __name__ == "__main__":
    main()

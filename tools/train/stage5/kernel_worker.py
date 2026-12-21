#!/usr/bin/env python3
"""Stage 5 worker kernel (Kaggle, one GPU kernel; docs/ai/STAGE5.md 10-11): LoRA on Gemma 3 1B (or FunctionGemma 270M)
with the multi-turn loss (only the assistant turns with weight 1 are learned). Input: a Kaggle dataset with
worker_train.jsonl (gemma3_format.py) and worker_eval.jsonl; output: adapter + progress.json + eval.json.
Settings come from the environment (S5_BASE, S5_DATA, S5_EPOCHS, S5_LR, S5_RANK, S5_MAXLEN). The multiturn block is a
copy of tools/train/stage5/multiturn.py (the test checks it). Not run yet: stage 5 trains after stage 4."""
import json, math, os, random, time
# Kaggle image Dec 2026: peft needs torchao > 0.16 or none at all; the image has 0.10 and peft fails on LoRA layers. We use no torchao.
import importlib.util as _iu, subprocess as _sp, sys as _sys
if _iu.find_spec("torchao") is not None: _sp.run([_sys.executable, "-m", "pip", "uninstall", "-y", "-q", "torchao"], check=False)
# @@MULTITURN begin


def _ids(x):
    if isinstance(x, dict) or (hasattr(x, "keys") and "input_ids" in x): x = x["input_ids"]
    if hasattr(x, "ids"): x = x.ids
    if hasattr(x, "tolist"): x = x.tolist()
    x = list(x)
    if x and not isinstance(x[0], int): x = _ids(x[0])
    return [int(i) for i in x]


def spans(tok, msgs, weights):
    """The full chat's ids and the [start, end) spans of the learned assistant turns."""
    if weights is None:
        k = next(i for i, m in enumerate(msgs) if m["role"] == "assistant")
        weights = [1 if i == k else 0 for i in range(len(msgs))]; msgs = msgs[:k + 1]
    full = _ids(tok.apply_chat_template(msgs, tokenize=True))
    out = []
    for k, m in enumerate(msgs):
        if m["role"] != "assistant" or not weights[k]: continue
        pre = _ids(tok.apply_chat_template(msgs[:k], add_generation_prompt=True, tokenize=True))
        upto = _ids(tok.apply_chat_template(msgs[:k + 1], tokenize=True))
        if upto[:len(pre)] != pre or full[:len(upto)] != upto:
            raise SystemExit("chat template: the chat does not grow by prefix at assistant turn %d" % k)
        out.append((len(pre), len(upto)))
    return full, out


def encode(tok, msgs, weights, maxlen):
    """(ids, labels) with labels 1 on the learned tokens; cut at maxlen, a span that does not fit whole is not learned."""
    full, sp = spans(tok, msgs, weights)
    ids = full[:maxlen]; lab = [0] * len(ids)
    for a, b in sp:
        if b <= len(ids):
            for i in range(a, b): lab[i] = 1
    return ids, lab
# @@MULTITURN end

BASE = os.environ.get("S5_BASE", "/kaggle/input/gemma-3/transformers/gemma-3-1b-it/1")
DATA = os.environ.get("S5_DATA", "/kaggle/input/solidsketch-ai-train-s5w")   # role mode: <dataset>/roles-<base>
OUT = os.environ.get("S5_OUT", "/kaggle/working")
EPOCHS = int(os.environ.get("S5_EPOCHS", "2")); LR = float(os.environ.get("S5_LR", "1e-4"))
INIT = os.environ.get("S5_INIT", "")   # setup B base = OUR stage 2 model: the stage 2 LoRA (kernel output) merged in first
ROLE = os.environ.get("S5_ROLE", "")   # LoRA per role (roles.py): worker | retry | judge | plan; "" = all worker rows
SPLIT = os.environ.get("S5_SPLIT_GPUS", "0") == "1"   # Gemma 4 E2B: the model split over both T4s (device_map auto)
RANK = int(os.environ.get("S5_RANK", "16")); ACC = int(os.environ.get("S5_ACC", "8"))
EVAL_BEFORE = os.environ.get("S5_EVAL_BEFORE", "0") == "1"   # also score the eval rows BEFORE training (the base / INIT model alone)
# stage 6 roles (owner 2026-12-17): the base adapter's sub-folder (the stage 6 kernel's "adapter" = its best checkpoint, not
# "resume" = the last step), the stage 5 role adapter to start from (a kernel output, "" = a new LoRA) and scored checkpoints.
INIT_SUB = os.environ.get("S5_INIT_SUB", ""); START = os.environ.get("S5_START", ""); CKPTS = int(os.environ.get("S5_CKPTS", "0"))
MAXLEN = int(os.environ.get("S5_MAXLEN", "4608"))   # worker rows: system + skills block ~3.3k tokens (2048 cut every span)


def _find(path, want):
    """Kaggle mounts inputs under several layouts (/kaggle/input/<slug>/... or deeper, e.g. models/<owner>/...): keep the path
    when it exists, else find the input whose path ends with the same last parts (model: config.json, data: the role dir,
    INIT: a dir holding adapter_model.safetensors whose path names the kernel)."""
    import glob
    if not path or os.path.exists(path): return path
    parts = [x for x in path.replace("/kaggle/input/", "").split("/") if x]
    if want == "model":
        hits = [os.path.dirname(f) for f in glob.glob("/kaggle/input/**/config.json", recursive=True) if parts[-2] in f]
    elif want == "data":
        hits = [d for d in glob.glob("/kaggle/input/**/" + parts[-1], recursive=True) if os.path.isdir(d) and parts[0] in d]
    else:
        hits = sorted({os.path.dirname(os.path.dirname(f)) if os.path.basename(os.path.dirname(f)) == "adapter" else os.path.dirname(f)
                       for f in glob.glob("/kaggle/input/**/adapter_model.safetensors", recursive=True) if parts[0] in f})
    print(f"input {want}: {path} not there; found {hits[:3]}", flush=True)
    if not hits:
        for d in sorted(glob.glob("/kaggle/input/*/*/*")): print("  input:", d, flush=True)
        raise SystemExit(f"STOP: no {want} input for {path}")
    return sorted(hits, key=len)[0]


BASE = _find(BASE, "model"); DATA = _find(DATA, "data"); INIT = _find(INIT, "init"); START = _find(START, "start")


def rows(name):
    p = os.path.join(DATA, name)
    return [json.loads(l) for l in open(p, encoding="utf-8") if l.strip()] if os.path.exists(p) else []


def examples(tok, rs):
    out = []
    for r in rs:
        ids, lab = encode(tok, r["messages"], r.get("weights"), MAXLEN)
        if any(lab): out.append((ids, lab))
    return out


def score(model, tok, ev):
    import torch
    ok = 0; res = []
    model.eval()
    with torch.no_grad():
        for r in ev:
            ms = r["messages"]; k = next(i for i, m in enumerate(ms) if m["role"] == "assistant")
            p = tok.apply_chat_template(ms[:k], add_generation_prompt=True, return_tensors="pt")
            if not torch.is_tensor(p):
                p = p["input_ids"]
            p = p.to(model.device)
            got = tok.decode(model.generate(p, max_new_tokens=200, do_sample=False)[0, p.shape[1]:], skip_special_tokens=True).strip()
            good = got == ms[k]["content"]; ok += good; res.append({"sample": r.get("sample"), "ok": good, "got": got[:300]})
    return ok, res


def main():
    try: import peft  # noqa
    except ImportError: os.system("pip install -q peft")
    import torch, torch.nn.functional as F
    from transformers import AutoTokenizer, AutoModelForCausalLM
    from peft import LoraConfig, get_peft_model
    tok = AutoTokenizer.from_pretrained(BASE)
    bf16 = torch.cuda.is_bf16_supported() and torch.cuda.get_device_capability()[0] >= 8   # T4 (7.5): fp32 weights, fp16 autocast
    dt = torch.bfloat16 if bf16 else torch.float16   # T4: fp16 weights as train.py (stage 4); fp32 (20 GB) spilled to CPU/meta and broke the INIT merge
    model = (AutoModelForCausalLM.from_pretrained(BASE, torch_dtype=dt, device_map="auto", max_memory={0: "7GiB", 1: "8GiB"}) if SPLIT
             else AutoModelForCausalLM.from_pretrained(BASE, torch_dtype=dt).cuda())
    dm = set(str(v) for v in (getattr(model, "hf_device_map", None) or {}).values())
    print("device map:", sorted(dm), "GiB per GPU:", [round(torch.cuda.memory_allocated(i) / 2**30, 1) for i in range(torch.cuda.device_count())], flush=True)
    if dm & {"cpu", "disk", "meta"}: raise SystemExit(f"STOP: part of the model is off the GPUs: {sorted(dm)}")
    if INIT:
        import glob
        from peft import PeftModel
        cands = sorted(glob.glob(os.path.join(INIT, "**", "adapter_model.safetensors"), recursive=True), key=lambda p: ("resume" not in p, p))
        if INIT_SUB: cands = [c for c in cands if f"/{INIT_SUB}/" in c]
        if not cands: raise SystemExit(f"no stage 2 adapter under {INIT}")
        model = PeftModel.from_pretrained(model, os.path.dirname(cands[0])).merge_and_unload()
        print("merged the INIT adapter", cands[0], flush=True)
    pre = (ROLE + "_") if ROLE else "worker_"
    before = None
    if EVAL_BEFORE:
        b_ok, b_res = score(model, tok, rows(pre + "eval.jsonl")); before = {"exact": b_ok, "rows": b_res}
        print(f"eval BEFORE training: {b_ok}/{len(b_res)} exact", flush=True); model.train()
    model.gradient_checkpointing_enable(gradient_checkpointing_kwargs={"use_reentrant": False}); model.enable_input_require_grads()
    if START:   # stage 6: go on from this role's stage 5 adapter (trainable), not a new LoRA
        import glob
        from peft import PeftModel
        sc = sorted(f for f in glob.glob(os.path.join(START, "**", "adapter_model.safetensors"), recursive=True) if f"adapter-{ROLE}" in f)
        if not sc: raise SystemExit(f"STOP: no adapter-{ROLE} under {START}")
        model = PeftModel.from_pretrained(model, os.path.dirname(sc[0]), is_trainable=True); print("started from", sc[0], flush=True)
    else:
        model = get_peft_model(model, LoraConfig(r=RANK, lora_alpha=2 * RANK, lora_dropout=0.05,
                                             target_modules=r"^(?!.*(?:vision|audio)).*layers\.\d+\.(?:self_attn\.(?:q|k|v|o)_proj|mlp\.(?:gate|up|down)_proj)$"))   # language model only (E2B's vision / audio towers have Gemma4ClippableLinear, peft refuses them)
    for p_ in model.parameters():
        if p_.requires_grad: p_.data = p_.data.float()   # LoRA in fp32 (GradScaler cannot unscale fp16 grads), as train.py
    train = examples(tok, rows(pre + "train.jsonl")); ev = rows(pre + "eval.jsonl")
    print(f"rows {len(rows(pre + 'train.jsonl'))}, learned examples {len(train)} (max {MAXLEN} tokens), eval {len(ev)}", flush=True)
    scaler = torch.amp.GradScaler("cuda", enabled=not bf16)
    opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=LR)
    steps = math.ceil(len(train) * EPOCHS / ACC); sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / 20) * max(0.05, 1 - s / steps))
    rnd = random.Random(5); t0 = time.time(); seen = 0; log = []
    total = len(train) * EPOCHS; ck_at = sorted({max(1, round(total * i / CKPTS)) for i in range(1, CKPTS + 1)}) if CKPTS else []
    ckpts = []; best = None; adir = os.path.join(OUT, "adapter" + ("-" + ROLE if ROLE else ""))
    for ep in range(EPOCHS):
        rnd.shuffle(train)
        for i, (ids, lab) in enumerate(train):
            # loss from the answer's own logits only (as train.py, stage 4): full logits x 262k vocab ran out of memory (v6)
            first = max(1, next(j for j, l in enumerate(lab) if l)); k = len(ids) - first + 1
            dev = model.device; x = torch.tensor([ids], device=dev)
            with torch.autocast("cuda", dtype=torch.float16, enabled=not bf16):
                logits = model(input_ids=x, logits_to_keep=k).logits[0, -k:-1]
            y = torch.tensor([t if l else -100 for t, l in zip(ids[first:], lab[first:])], device=logits.device)
            loss = F.cross_entropy(logits.float(), y, ignore_index=-100) / ACC
            scaler.scale(loss).backward(); seen += 1
            if seen % ACC == 0:
                scaler.unscale_(opt); torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0); scaler.step(opt); scaler.update(); sched.step(); opt.zero_grad()
            if seen % 50 == 0:
                log.append({"seen": seen, "loss": float(loss) * ACC, "min": round((time.time() - t0) / 60, 1)}); print(log[-1], flush=True)
            if seen in ck_at:   # stage 6: score this checkpoint on the role's eval rows, keep the best adapter (the earlier on a tie)
                c_ok, c_res = score(model, tok, ev); ckpts.append({"seen": seen, "exact": c_ok, "of": len(ev)}); print("checkpoint", ckpts[-1], flush=True)
                if best is None or c_ok > best[0]: best = (c_ok, c_res, seen); model.save_pretrained(adir)
                model.train()
    if best is None: model.save_pretrained(adir); ok, res = score(model, tok, ev)
    else: ok, res = best[0], best[1]; print("best checkpoint at", best[2], "examples:", ok, "of", len(ev), flush=True)
    json.dump({"role": ROLE or "all", "exact": ok, "of": len(ev), "before": before, "ckpts": ckpts, "rows": res}, open(os.path.join(OUT, "eval.json"), "w"), indent=1)
    json.dump({"seen": seen, "of": len(train) * EPOCHS, "examples": len(train), "minutes": round((time.time() - t0) / 60, 1), "done": True, "log": log}, open(os.path.join(OUT, "progress.json"), "w"))


if __name__ == "__main__":
    main()

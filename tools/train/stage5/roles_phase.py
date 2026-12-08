"""Stage 5 setup B (owner 2026-12-07 ~12:20 UTC): the 4 role adapters (plan / worker / retry / judge) trained in the SAME
kernel run as the full stage 3, on the stage 3 model (stage 2 + GRPO LoRA merged in memory), so the adapters fit it.
stage3.sh puts this file in place of "# @@S5ROLES@@" in grpo.py (full mode only). Role data: the private dataset
solidsketch-ai-train-s5w, roles-gemma4-e2b/<role>_{train,eval}.jsonl (the app's format, weights per message).
Smallest roles first; each role checks the time left (Kaggle's 12 h session) and is skipped, not cut, when it would
not fit; outputs: /kaggle/working/roles/<role>/ (adapter) + roles/<role>/eval.json + roles/roles.json.
The multiturn block is a copy of tools/train/stage5/multiturn.py (tests/test_stage5_roles_phase.py checks it)."""
import glob as _glob, json as _json, math as _math, os as _os, random as _random, time as _time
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

S5_ROLES = ("plan", "judge", "retry", "worker")      # smallest first
S5_EPOCHS = {"plan": 2, "judge": 2, "retry": 2, "worker": 2}
S5_SESSION_H = 11.5                                    # Kaggle GPU session 12 h, minus the save margin
S5_SEC_PER_KTOK = 1.2                                  # measured in the run (first steps), this is only the first guess


def s5_rows(name):
    hits = sorted(_glob.glob(f"/kaggle/input/**/roles-gemma4-e2b/{name}", recursive=True))
    return [_json.loads(l) for l in open(hits[0], encoding="utf-8") if l.strip()] if hits else []


def s5_train_role(model, tok, role, train_rows, eval_rows, out_dir, t0, session_h=S5_SESSION_H, maxlen=4608, rank=16, lr=1e-4,
                  acc=8, epochs=2, say=print, device=None, max_steps=None):
    """One role adapter on [model] (the merged stage 3 model); returns the model WITHOUT the adapter (unloaded) and the result."""
    import torch, torch.nn.functional as F
    from peft import LoraConfig, get_peft_model
    ex = []
    for r in train_rows:
        ids, lab = encode(tok, r["messages"], r.get("weights"), maxlen)
        if any(lab): ex.append((ids, lab))
    ntok = sum(len(i) for i, _ in ex) * epochs
    left = session_h * 3600 - (_time.time() - t0)
    need = ntok / 1000 * S5_SEC_PER_KTOK + 600
    res = {"role": role, "rows": len(train_rows), "examples": len(ex), "tokens": ntok, "need_s": int(need), "left_s": int(left)}
    if not ex or need > left:
        res["skipped"] = "no examples" if not ex else "not enough session time"; say("role", role, "skipped:", res["skipped"], res); return model, res
    pm = get_peft_model(model, LoraConfig(r=rank, lora_alpha=2 * rank, lora_dropout=0.05,
        target_modules=r"^(?!.*(vision|audio)).*\.(q_proj|k_proj|v_proj|o_proj|gate_proj|up_proj|down_proj)$"))
    for p in pm.parameters():
        if p.requires_grad: p.data = p.data.float()
    dev = device or next(pm.parameters()).device
    opt = torch.optim.AdamW([p for p in pm.parameters() if p.requires_grad], lr=lr)
    steps = _math.ceil(len(ex) * epochs / acc); sched = torch.optim.lr_scheduler.LambdaLR(opt, lambda s: min(1.0, (s + 1) / 10) * max(0.05, 1 - s / max(1, steps)))
    half = torch.cuda.is_available() and torch.cuda.get_device_capability()[0] < 8
    scaler = torch.amp.GradScaler("cuda", enabled=half)
    rnd = _random.Random(5); seen = 0; t1 = _time.time(); loss_v = 0.0
    pm.train()
    for ep in range(epochs):
        rnd.shuffle(ex)
        for ids, lab in ex:
            x = torch.tensor([ids], device=dev); y = torch.tensor([[t if l else -100 for t, l in zip(ids, lab)]], device=dev)
            with torch.autocast("cuda", dtype=torch.float16, enabled=half):
                logits = pm(input_ids=x).logits[0, :-1]
            lab_t = y[0, 1:].to(logits.device); keep = lab_t != -100   # fp32 only on supervised positions (a full-row fp32 copy OOMed on 4.5k tokens)
            loss = F.cross_entropy(logits[keep].float(), lab_t[keep]) / acc
            del logits
            scaler.scale(loss).backward(); seen += 1; loss_v = float(loss) * acc
            if seen % acc == 0:
                scaler.unscale_(opt); torch.nn.utils.clip_grad_norm_([p for p in pm.parameters() if p.requires_grad], 1.0)
                scaler.step(opt); scaler.update(); sched.step(); opt.zero_grad()
            if max_steps and seen >= max_steps: break
        if max_steps and seen >= max_steps: break
    _os.makedirs(out_dir, exist_ok=True); pm.save_pretrained(out_dir)
    ok = 0; got_rows = []
    pm.eval()
    with torch.no_grad():
        for r in eval_rows:
            ms = r["messages"]; k = next(i for i, m in enumerate(ms) if m["role"] == "assistant")
            p = encode_prompt(tok, ms[:k])
            out = pm.generate(input_ids=torch.tensor([p], device=dev), max_new_tokens=200, do_sample=False)
            got = tok.decode(out[0, len(p):], skip_special_tokens=True).strip(); good = got == ms[k]["content"].strip(); ok += good
            got_rows.append({"sample": r.get("sample"), "ok": good, "got": got[:300]})
    res.update({"seen": seen, "last_loss": round(loss_v, 4), "minutes": round((_time.time() - t1) / 60, 1), "eval_exact": ok, "eval_of": len(eval_rows)})
    _json.dump(dict(res, rows_eval=got_rows), open(_os.path.join(out_dir, "eval.json"), "w"), indent=1)
    say("role", role, "done:", res)
    return pm.unload(), res


def encode_prompt(tok, msgs):
    ids = tok.apply_chat_template(msgs, add_generation_prompt=True, tokenize=True)
    return _ids(ids)


def s5_roles_phase(model, tok, t0, out="/kaggle/working/roles", say=print):
    """After GRPO: merge the GRPO LoRA into the weights (stage 2 is in them already), then the 4 role adapters."""
    model = model.merge_and_unload(); results = []
    for role in S5_ROLES:
        tr, ev = s5_rows(f"{role}_train.jsonl"), s5_rows(f"{role}_eval.jsonl")
        model, res = s5_train_role(model, tok, role, tr, ev, _os.path.join(out, role), t0, epochs=S5_EPOCHS[role], say=say)
        results.append(res)
    _os.makedirs(out, exist_ok=True); _json.dump(results, open(_os.path.join(out, "roles.json"), "w"), indent=1)
    return results

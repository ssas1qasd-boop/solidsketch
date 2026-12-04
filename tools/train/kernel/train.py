"""AI plan Phase 10, first Kaggle run (private kernel): LoRA on Gemma 4 E2B-it with the factory + DeepCAD training mix.
Input: the private dataset (train.jsonl, eval.jsonl from tools/train/mix.py) and the Kaggle model
google/gemma-4/transformers/gemma-4-e2b-it/1. Loss only on the answer (the prompt is masked). Stops at TIME_H hours,
saves the adapter every SAVE_EVERY steps and at the end to /kaggle/working. Exact-answer score on EVAL_N held-out turns
(spot chat samples, never trained) before and after, in /kaggle/working/eval.json: the gate keeps the model only if better.
No key or token here: the kernel reads only its attached inputs."""
import base64, collections, glob, gzip, hashlib, json, os, random, subprocess, sys, time

subprocess.run([sys.executable, "-m", "pip", "install", "-q", "-U", "transformers", "peft", "accelerate"], check=False)
import torch
import torch.nn.functional as F
from peft import LoraConfig, get_peft_model

T0 = time.time()
TIME_H = float(os.environ.get("TIME_H", "6")); SAVE_EVERY = 25; TRAIN_N = int(os.environ.get("TRAIN_N", "1400")); EVAL_N = 150; MAXLEN = 3072; ACC = 8; LR = 1e-4
OUT = "/kaggle/working"
log = open(f"{OUT}/train.log", "a")
def say(*a):
    s = f"[{(time.time() - T0) / 60:6.1f} min] " + " ".join(str(x) for x in a); print(s, flush=True); log.write(s + "\n"); log.flush()

mdir = os.path.dirname(sorted(glob.glob("/kaggle/input/**/gemma-4-e2b-it/**/config.json", recursive=True))[0])
# run.sh writes the run's own dataset and the eval dataset here. Owner 2026-12-04: every version is scored on the same 150
# held-out turns, the ones of version 1's dataset (solidsketch-ai-train), so versions compare side by side.
TRAIN_DS = "solidsketch-ai-train"; EVAL_DS = "solidsketch-ai-train"
# Owner 2026-12-04: the base score does not change. push.sh puts the saved one (tools/train/eval_base.json) here; it is
# reused when its eval set is the same 150 turns, so a run scores only the trained model (tools/train/tests/test_base.py).
BASE = ""
def eval_sig(ev):
    return hashlib.sha256(json.dumps([[r["kind"], r["messages"][0]["content"], r["messages"][1]["content"]] for r in ev],
                                     ensure_ascii=False).encode()).hexdigest()
def cached_base(blob, sig):
    if not blob: return None
    b = json.loads(gzip.decompress(base64.b64decode(blob)))
    return b if b.get("sig") == sig else None
def ds_dir(slug, name):
    hits = [f for f in glob.glob(f"/kaggle/input/**/{name}.jsonl", recursive=True) if f"/{slug}/" in f]
    return os.path.dirname(sorted(hits)[0])
data = ds_dir(TRAIN_DS, "train"); edata = ds_dir(EVAL_DS, "eval")
if not torch.cuda.is_available():   # Kaggle gave no GPU (quota, or the account cannot use one): stop with the reason
    say("STOP: no GPU in this session (Kaggle gave none). Check `kaggle quota` and the account's GPU access."); sys.exit(2)
say("model", mdir, "data", data, "eval", edata, "gpu", torch.cuda.get_device_name(0) if torch.cuda.is_available() else "none")
from transformers import AutoTokenizer
tok = AutoTokenizer.from_pretrained(mdir)
bf16 = torch.cuda.is_bf16_supported(); dt = torch.bfloat16 if bf16 else torch.float16
try:
    from transformers import AutoModelForCausalLM
    model = AutoModelForCausalLM.from_pretrained(mdir, torch_dtype=dt, device_map={"": 0})
except Exception as e:
    say("CausalLM failed:", repr(e)[:300], "-> ImageTextToText")
    from transformers import AutoModelForImageTextToText
    model = AutoModelForImageTextToText.from_pretrained(mdir, torch_dtype=dt, device_map={"": 0})
model.gradient_checkpointing_enable(); model.enable_input_require_grads()
model = get_peft_model(model, LoraConfig(r=16, lora_alpha=32, lora_dropout=0.05, task_type="CAUSAL_LM",
    target_modules=r"^(?!.*(vision|audio)).*\.(q_proj|k_proj|v_proj|o_proj|gate_proj|up_proj|down_proj)$"))
for p in model.parameters():
    if p.requires_grad: p.data = p.data.float()
model.print_trainable_parameters()

def rows(name): return [json.loads(l) for l in open(f"{edata if name == 'eval' else data}/{name}.jsonl", encoding="utf-8")]
def as_ids(x):
    """apply_chat_template(tokenize=True) gives a list, a list of lists, a BatchEncoding / dict with input_ids, or a
    tokenizers.Encoding depending on the transformers version: always a flat list of int (tools/train/tests/test_ids.py)."""
    if isinstance(x, dict) or (hasattr(x, "keys") and "input_ids" in x): x = x["input_ids"]
    if hasattr(x, "ids"): x = x.ids
    if hasattr(x, "tolist"): x = x.tolist()
    x = list(x)
    if x and not isinstance(x[0], int): x = as_ids(x[0])
    return [int(i) for i in x]
def prompt_ids(m): return as_ids(tok.apply_chat_template([m[0]], add_generation_prompt=True, tokenize=True))
def encode(r):
    # the template's own end-of-turn tokens: the full chat must start with the prompt (checked), the rest is the answer
    p = prompt_ids(r["messages"]); full = as_ids(tok.apply_chat_template(r["messages"][:2], tokenize=True))
    if full[:len(p)] != p: raise SystemExit("chat template: the full chat does not start with the prompt")
    return full[:MAXLEN], len(p)
def answer_loss(model, ids, n_prompt, dev="cuda"):
    """Loss on the answer only, from the answer's own logits: the model's built-in loss turns the whole sequence's
    logits (x 262k vocab) to float and ran out of memory on a T4 (tools/train/tests/test_loss.py)."""
    k = len(ids) - n_prompt + 1
    logits = model(input_ids=torch.tensor([ids], device=dev), logits_to_keep=k).logits[0, -k:-1]
    return F.cross_entropy(logits.float(), torch.tensor(ids[n_prompt:], device=dev))

def same(a, b):
    try: return json.loads(a) == json.loads(b)
    except Exception: return a.strip() == b.strip()
@torch.no_grad()
def score(ev, tag):
    model.eval(); ok = 0; kinds = {}; seen = []
    for r in ev:
        ids = torch.tensor([prompt_ids(r["messages"])], device="cuda")
        out = model.generate(input_ids=ids, max_new_tokens=256, do_sample=False, use_cache=True)
        got = tok.decode(out[0, ids.shape[1]:], skip_special_tokens=True).strip()
        good = same(got, r["messages"][1]["content"]); ok += good
        k = r["kind"].split(":")[0]; kinds.setdefault(k, [0, 0]); kinds[k][0] += good; kinds[k][1] += 1
        seen.append({"kind": r["kind"], "got": got, "want": r["messages"][1]["content"]})
    model.train(); say(f"eval {tag}: {ok}/{len(ev)} exact", kinds)
    for k in kinds:   # 3 answers per kind in the log; all of them in eval.json for tools/train/metrics.py
        for x in [x for x in seen if x["kind"].split(":")[0] == k][:3]: say("  sample", json.dumps(x, ensure_ascii=False)[:800])
    return {"exact": ok, "n": len(ev), "by_kind": kinds, "rows": seen}

def pick(rows, n, rnd):
    """Owner 2026-12-04: v2 v5 saw 1,816 of 19,764 rows in 8 h (about 1.8 min a step of 8): train on a planned TRAIN_N
    rows that fit about 6 h, each kind its share and at least one row of each, shuffled."""
    if n >= len(rows): out = list(rows); rnd.shuffle(out); return out
    by = collections.defaultdict(list)
    for r in rows: by[r["kind"]].append(r)
    want = {k: max(1, round(n * len(v) / len(rows))) for k, v in by.items()}
    while sum(want.values()) > n: want[max(want, key=want.get)] -= 1
    while sum(want.values()) < n: want[max(by, key=lambda k: len(by[k]) - want[k])] += 1
    out = []
    for k in sorted(by): v = list(by[k]); rnd.shuffle(v); out += v[:want[k]]
    rnd.shuffle(out); return out


rnd = random.Random(1)
ev = rows("eval"); rnd.shuffle(ev); ev = ev[:EVAL_N]
train = pick(rows("train"), TRAIN_N, rnd)
sig = eval_sig(ev); base = cached_base(BASE, sig)
if base: say(f"eval base: reused, {base['exact']}/{base['n']} exact (saved, same 150 turns)")
else:
    base = score(ev, "base"); base["sig"] = sig; json.dump(base, open(f"{OUT}/eval_base.json", "w"), indent=1)
res = {"base": base}
opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=LR)
scaler = torch.cuda.amp.GradScaler(enabled=not bf16)
model.train(); step = 0; seen = 0; run = 0.0
deadline = T0 + TIME_H * 3600 - 30 * 60   # leave 30 min for the last eval and save
for r in train:
    if time.time() > deadline: say("time budget reached"); break
    ids, n_prompt = encode(r)
    if n_prompt >= len(ids): continue   # the prompt alone fills MAXLEN: no answer left to learn
    with torch.autocast("cuda", dtype=dt):
        loss = answer_loss(model, ids, n_prompt) / ACC
    scaler.scale(loss).backward(); run += loss.item(); seen += 1
    if seen % ACC == 0:
        scaler.unscale_(opt); torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        scaler.step(opt); scaler.update(); opt.zero_grad(set_to_none=True); step += 1
        if step % 25 == 0: say(f"step {step} ({seen} examples) loss {run / 25:.4f}"); run = 0.0
        if step % SAVE_EVERY == 0: model.save_pretrained(f"{OUT}/adapter-{step}")
model.save_pretrained(f"{OUT}/adapter"); tok.save_pretrained(f"{OUT}/adapter")
res["trained"] = score(ev, "trained"); res["steps"] = step; res["examples"] = seen; res["of"] = len(train)
json.dump(res, open(f"{OUT}/eval.json", "w"), indent=1); say("done", res["base"]["exact"], "->", res["trained"]["exact"])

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
# push.sh sets MODE to "smoke" for the smoke run (owner 2026-12-05)
MODE = "full"
def settings(mode):
    """smoke: 500 rows, 1 epoch, 50 held-out turns, the base scored again (to see its answers), about 30 min end to end.
    full: sized from the smoke run's step time to end in about 6 h; the saved base score is reused (tests/test_two_gpu.py)."""
    if mode == "smoke": return {"TRAIN_N": 500, "EPOCHS": 1, "EVAL_N": 50, "REUSE_BASE": False, "TIME_H": 1.5, "SAVE_EVERY": 25}
    return {"TRAIN_N": 1400, "EPOCHS": 1, "EVAL_N": 150, "REUSE_BASE": True, "TIME_H": 6, "SAVE_EVERY": 25}
S = settings(MODE); TRAIN_N, EPOCHS, EVAL_N, TIME_H, SAVE_EVERY = S["TRAIN_N"], S["EPOCHS"], S["EVAL_N"], S["TIME_H"], S["SAVE_EVERY"]
MAXLEN = 3072; ACC = 8; LR = 1e-4   # ACC examples per optimizer step, split over the GPUs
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
NGPU = torch.cuda.device_count()
say("mode", MODE, S, "model", mdir, "data", data, "eval", edata, "gpus", NGPU, torch.cuda.get_device_name(0))
from transformers import AutoTokenizer
tok = AutoTokenizer.from_pretrained(mdir)
bf16 = torch.cuda.is_bf16_supported(); dt = torch.bfloat16 if bf16 else torch.float16
def load_first(classes, gpu, free, note):
    """Each class in turn on "cuda:<gpu>"; a failed try frees its memory (smoke 2026-12-05: CausalLM took 9.4 GB on GPU 1,
    failed, and the fallback ran out of memory). The class that worked moves first for the next GPU (tests/test_load.py)."""
    for c in list(classes):
        try:
            m = c.from_pretrained(f"cuda:{gpu}")
            classes.remove(c); classes.insert(0, c); return m
        except Exception as e:
            why = repr(e)[:300]
        note(f"{getattr(c, '__name__', c)} failed on cuda:{gpu}:", why); free()   # outside except: its frames are gone
    raise SystemExit(f"no model class loads on cuda:{gpu}")
import gc
from transformers import AutoModelForCausalLM, AutoModelForImageTextToText
class _Cls:
    def __init__(self, cls): self.cls = cls; self.__name__ = cls.__name__
    def from_pretrained(self, dev): return self.cls.from_pretrained(mdir, torch_dtype=dt, device_map={"": dev})
CLASSES = [_Cls(AutoModelForCausalLM), _Cls(AutoModelForImageTextToText)]
def load(gpu):
    m = load_first(CLASSES, gpu, lambda: (gc.collect(), torch.cuda.empty_cache()), say)
    say(f"loaded {type(m).__name__} on cuda:{gpu}: {torch.cuda.memory_allocated(gpu) / 2 ** 30:.1f} GB")
    m.gradient_checkpointing_enable(); m.enable_input_require_grads()
    m = get_peft_model(m, LoraConfig(r=16, lora_alpha=32, lora_dropout=0.05, task_type="CAUSAL_LM",
        target_modules=r"^(?!.*(vision|audio)).*\.(q_proj|k_proj|v_proj|o_proj|gate_proj|up_proj|down_proj)$"))
    for p in m.parameters():
        if p.requires_grad: p.data = p.data.float()
    return m
def gpu_use(csv):
    """nvidia-smi --query-gpu=index,utilization.gpu,memory.used,memory.total CSV -> one line for the log."""
    out = []
    for l in csv.strip().splitlines():
        i, u, mu, mt = [x.strip() for x in l.split(",")]
        out.append(f"GPU{i} {u}% {int(mu) / 1024:.1f}/{int(mt) / 1024:.1f} GB")
    return ", ".join(out) if out else "GPU use: n/a"
def smi():
    try: return subprocess.run(["nvidia-smi", "--query-gpu=index,utilization.gpu,memory.used,memory.total",
                                "--format=csv,noheader,nounits"], capture_output=True, text=True, timeout=20).stdout
    except Exception: return ""
def shards(xs, k): return [xs[i::k] for i in range(k)]
def add_grads(dst, others):
    """Each other copy's LoRA gradients added onto copy 0's (same order of parameters), then cleared."""
    with torch.no_grad():
        for ps in others:
            for d, o in zip(dst, ps):
                if o.grad is None: continue
                if d.grad is None: d.grad = o.grad.to(d.device).clone()
                else: d.grad += o.grad.to(d.device)
                o.grad = None
def copy_params(src, others):
    with torch.no_grad():
        for ps in others:
            for s_, o in zip(src, ps): o.copy_(s_.to(o.device))
models = [load(i) for i in range(NGPU)]; model = models[0]
trainable = [[p for p in m.parameters() if p.requires_grad] for m in models]
copy_params(trainable[0], trainable[1:])   # every copy starts from copy 0's LoRA
model.print_trainable_parameters()
import threading
def on_gpus(fn, parts):
    """fn(i, part) on GPU i for each part, in threads (CUDA work runs outside the GIL); returns their results."""
    out = [None] * len(parts); err = []
    def go(i):
        try: torch.cuda.set_device(i); out[i] = fn(i, parts[i])
        except BaseException as e: err.append(e)
    ts = [threading.Thread(target=go, args=(i,)) for i in range(len(parts))]
    for t in ts: t.start()
    for t in ts: t.join()
    if err: raise err[0]
    return out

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
def score(ev, tag):
    t0 = time.time()
    @torch.no_grad()
    def gen(i, part):
        m = models[i]; m.eval(); got = []
        for r in part:
            ids = torch.tensor([prompt_ids(r["messages"])], device=f"cuda:{i}")
            out = m.generate(input_ids=ids, max_new_tokens=256, do_sample=False, use_cache=True)
            got.append(tok.decode(out[0, ids.shape[1]:], skip_special_tokens=True).strip())
        m.train(); return got
    parts = shards(list(range(len(ev))), NGPU); res = on_gpus(lambda i, p: gen(i, [ev[j] for j in p]), parts)
    answer = {}
    for p, g in zip(parts, res): answer.update(zip(p, g))
    ok = 0; kinds = {}; seen = []
    for j, r in enumerate(ev):
        got = answer[j]; good = same(got, r["messages"][1]["content"]); ok += good
        k = r["kind"].split(":")[0]; kinds.setdefault(k, [0, 0]); kinds[k][0] += good; kinds[k][1] += 1
        seen.append({"kind": r["kind"], "got": got, "want": r["messages"][1]["content"]})
    say(f"eval {tag}: {ok}/{len(ev)} exact in {(time.time() - t0) / 60:.1f} min on {NGPU} GPU(s)", kinds)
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
sig = eval_sig(ev); base = cached_base(BASE, sig) if S["REUSE_BASE"] else None
if base: say(f"eval base: reused, {base['exact']}/{base['n']} exact (saved, same 150 turns)")
else:
    base = score(ev, "base"); base["sig"] = sig; json.dump(base, open(f"{OUT}/eval_base.json", "w"), indent=1)
res = {"base": base}
opt = torch.optim.AdamW(trainable[0], lr=LR)
scaler = torch.cuda.amp.GradScaler(enabled=not bf16); scaler.scale(torch.ones((), device="cuda:0"))   # its scale exists
for m in models: m.train()
step = 0; seen = 0; run = 0.0; t_train = time.time(); n_tok = 0
deadline = T0 + TIME_H * 3600 - 30 * 60   # leave 30 min for the last eval and save
def part_loss(i, part):
    """One GPU's share of a step: answer-only loss, scaled like GradScaler does, backward on that copy."""
    tot = 0.0; ntok = 0; sc = scaler.get_scale()
    for ids, n_prompt in part:
        with torch.autocast("cuda", dtype=dt):
            loss = answer_loss(models[i], ids, n_prompt, dev=f"cuda:{i}") / ACC
        (loss * sc).backward(); tot += loss.item(); ntok += len(ids)
    return tot, ntok
stop = False
for ep in range(EPOCHS):
    enc = [x for x in (encode(r) for r in train) if x[1] < len(x[0])]   # the prompt alone fills MAXLEN: nothing to learn
    for b in range(0, len(enc), ACC):
        if time.time() > deadline: say("time budget reached"); stop = True; break
        batch = enc[b:b + ACC]; got = on_gpus(part_loss, shards(batch, NGPU))
        add_grads(trainable[0], trainable[1:])
        scaler.unscale_(opt); torch.nn.utils.clip_grad_norm_(trainable[0], 1.0)
        scaler.step(opt); scaler.update(); opt.zero_grad(set_to_none=True); copy_params(trainable[0], trainable[1:])
        step += 1; seen += len(batch); run += sum(x[0] for x in got); n_tok += sum(x[1] for x in got)
        if step % 5 == 0:
            el = time.time() - t_train
            say(f"epoch {ep + 1} step {step}/{EPOCHS * -(-len(enc) // ACC)} ({seen} examples) loss {run / 5:.4f} "
                f"{el / step:.1f} s/step = {step / el:.3f} steps/s, {n_tok / seen:.0f} tokens/example | {gpu_use(smi())}"); run = 0.0
        if step % SAVE_EVERY == 0: model.save_pretrained(f"{OUT}/adapter-{step}"); say(f"checkpoint adapter-{step}")
    if stop: break
res["train_s_per_step"] = (time.time() - t_train) / max(1, step); res["gpus"] = NGPU; res["mode"] = MODE
model.save_pretrained(f"{OUT}/adapter"); tok.save_pretrained(f"{OUT}/adapter")
res["trained"] = score(ev, "trained"); res["steps"] = step; res["examples"] = seen; res["of"] = len(train)
json.dump(res, open(f"{OUT}/eval.json", "w"), indent=1); say("done", res["base"]["exact"], "->", res["trained"]["exact"])

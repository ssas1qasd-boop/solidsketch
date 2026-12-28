"""AI plan Phase 10, first Kaggle run (private kernel): LoRA on Gemma 4 E2B-it with the factory + DeepCAD training mix.
Input: the private dataset (train.jsonl, eval.jsonl from tools/train/mix.py) and the Kaggle model
google/gemma-4/transformers/gemma-4-e2b-it/1. Loss only on the answer (the prompt is masked). Stops at TIME_H hours,
saves the adapter every SAVE_EVERY steps and at the end to /kaggle/working. Exact-answer score on EVAL_N held-out turns
(spot chat samples, never trained) before and after, in /kaggle/working/eval.json: the gate keeps the model only if better.
No key or token here: the kernel reads only its attached inputs."""
import base64, collections, glob, gzip, hashlib, json, os, random, shutil, subprocess, sys, time
# Kaggle image Dec 2026: peft needs torchao > 0.16 or none at all; the image has 0.10 and peft fails on LoRA layers. We use no torchao.
import importlib.util as _iu, subprocess as _sp, sys as _sys
if _iu.find_spec("torchao") is not None: _sp.run([_sys.executable, "-m", "pip", "uninstall", "-y", "-q", "torchao"], check=False)

# Owner 2026-12-05: both T4s truly in parallel = one process per GPU (torchrun). The first process (no LOCAL_RANK) installs,
# then starts torchrun on this same file; each rank trains on its half of every step and the LoRA gradients are summed
# (all_reduce), so all ranks keep the same weights. The threads before this ran the two GPUs in turn (smoke: 57 s/step).
LAUNCHER = "LOCAL_RANK" not in os.environ
# review 2026-12-06 (stage 4): pinned like grpo.py, so every session of a run has the same libraries (confirm against
# stage 2's log before stage 4: transformers / peft / accelerate it installed)
PINS = ["transformers==5.26.0", "peft==0.22.0", "accelerate==1.16.0"]
if LAUNCHER: subprocess.run([sys.executable, "-m", "pip", "install", "-q", *PINS], check=False)
os.environ.setdefault("PYTORCH_CUDA_ALLOC_CONF", "expandable_segments:True")   # s6 full 2026-12-19: OOM at step ~59 asking 472 MiB with 380 MiB free (fragmentation); same math, no accuracy change
import torch
import torch.nn.functional as F
import torch.distributed as dist
from peft import LoraConfig, get_peft_model

T0 = float(os.environ.get("SS_T0") or time.time()); os.environ["SS_T0"] = str(T0)   # the ranks keep the launcher's start
RANK = int(os.environ.get("RANK", 0)); WORLD = int(os.environ.get("WORLD_SIZE", 1)); LOCAL = int(os.environ.get("LOCAL_RANK", 0))
# push.sh sets MODE to "smoke" for the smoke run (owner 2026-12-05)
MODE = "full"
# Owner 2026-12-05: two stages, 2,800 factory rows, then 2,800 Zero-to-CAD rows on top. push.sh sets how many rows
# (0 = the whole mix) and the dataset holding the adapter to start from (stage 2 = stage 1's last resume point).
TRAIN_N_SET = 0
INIT_DS = ""
# owner 2026-12-17 (stage 6, stage6-kaggle-training-plan.md): push.sh sets these; 0 = off, stages 1-5 run as before.
# CKPTS: score dev + Zero-to-CAD at that many evenly spaced steps (5 = every 20 %), keep the best as the adapter.
# GATE_DEV / GATE_Z2C: the best must reach both (stage 4 = 269 / 76) or GATE.txt says FAIL and nothing after it runs.
# LEN_FAIL: 1 = stop before training if any row's prompt fills MAXLEN or its answer is cut (stage 5 lost 54 % of its rows).
CKPTS = 0; GATE_DEV = 0; GATE_Z2C = 0; LEN_FAIL = 0
def settings(mode):
    """smoke: 500 rows, 1 epoch, 50 held-out turns, the base scored again (to see its answers), about 30 min end to end.
    full: sized from the smoke run's step time to end in about 6 h; the saved base score is reused (tests/test_two_gpu.py)."""
    # owner 2026-12-05 (after DDP): smoke about 10-15 min, about 100 rows; full = the whole mix, 6 h sessions that resume
    if mode == "smoke" or mode.startswith(("gen", "dpo")): return {"TRAIN_N": 96, "EPOCHS": 1, "EVAL_N": 16, "REUSE_BASE": False, "TIME_H": 0.75, "SAVE_EVERY": 4}
    return {"TRAIN_N": None, "EPOCHS": 1, "EVAL_N": 150, "REUSE_BASE": True, "TIME_H": 6.5, "SAVE_EVERY": 25}   # 2,800 rows fit one session
S = settings(MODE)
if MODE == "dpo": S.update(TIME_H=6.3, SAVE_EVERY=25)   # stage 6 plan B: the SFT rows are not trained, only the pairs
if TRAIN_N_SET: S["TRAIN_N"] = TRAIN_N_SET
TRAIN_N, EPOCHS, EVAL_N, TIME_H, SAVE_EVERY = S["TRAIN_N"], S["EPOCHS"], S["EVAL_N"], S["TIME_H"], S["SAVE_EVERY"]
MAXLEN = 3072; ACC = 8; LR = 1e-4   # ACC examples per optimizer step, split over the GPUs
OUT = "/kaggle/working"
log = open(f"{OUT}/train.log", "a")
def say(*a, every_rank=False):
    """Rank 0 logs (file + stdout); with every_rank=True the other ranks print too, marked with their rank."""
    if RANK and not every_rank: return
    s = f"[{(time.time() - T0) / 60:6.1f} min]{f' [rank {RANK}]' if WORLD > 1 else ''} " + " ".join(str(x) for x in a)
    print(s, flush=True)
    if not RANK: log.write(s + "\n"); log.flush()

mdir = os.path.dirname(sorted(glob.glob("/kaggle/input/**/gemma-4-e2b-it/**/config.json", recursive=True))[0])
# run.sh writes the run's own dataset and the eval dataset here. Owner 2026-12-04: every version is scored on the same 150
# held-out turns, the ones of version 1's dataset (solidsketch-ai-train), so versions compare side by side.
TRAIN_DS = "solidsketch-ai-train"; EVAL_DS = "solidsketch-ai-train"
# review 2026-12-06 (stage 4): push.sh names the frozen eval sets dataset; set = the run is scored on its whole dev set
# (the same 150 first, then Zero-to-CAD), with scores per domain; empty = the 150 held-out turns as before
EVALSETS_DS = ""
# push.sh names the checkpoint dataset of the session before (tools/train/resume.sh); empty = start from the beginning
RESUME_DS = ""
# Owner 2026-12-04: the base score does not change. push.sh puts the saved one (tools/train/eval_base.json) here; it is
# reused when its eval set is the same 150 turns, so a run scores only the trained model (tools/train/tests/test_base.py).
BASE = ""
# owner 2026-12-06 06:21: the app's prompt format (system prompt in its own system turn, as AiService.kt sends it);
# tools/train/app_format.py is the source of this block (tests/test_app_format.py checks the copy)
# @@APP_FORMAT begin
def split_old(content, kind=""):
    """An old row's user text (system + "\\n\\n" + prompt) -> (system, prompt); ("", content) when it has no system."""
    if not content.startswith("You are"): return "", content
    if kind == "howto":
        i = content.rfind("\n\n")
        return (content[:i], content[i + 2:]) if i > 0 else ("", content)
    i = content.find("\n\n")
    if i < 0: return "", content
    if content[i:i + 3] == "\n\n\n": return content[:i + 1], content[i + 3:]   # the system's own last newline
    return content[:i], content[i + 2:]


def to_app(r):
    """A row with messages [system, user, assistant...]: old rows are split, rows already in this format are kept."""
    ms = r.get("messages") or []
    if not ms or ms[0].get("role") != "user": return r
    s, p = split_old(ms[0].get("content", ""), r.get("kind") or "")
    if not s: return r
    return dict(r, messages=[{"role": "system", "content": s}, {"role": "user", "content": p}] + list(ms[1:]))


def _target(r):
    """Index of the assistant message a row trains: the first, or the last when the row says "target": "last" (skill_calls:
    the answer after a load_skill call and its Result; the earlier messages are the prompt)."""
    ix = [i for i, m in enumerate(r["messages"]) if m.get("role") == "assistant"]
    if not ix: return len(r["messages"])
    return ix[-1] if r.get("target") == "last" else ix[0]


def prompt_messages(r):
    """The messages the model gets for its answer: everything before the trained assistant message."""
    return r["messages"][:_target(r)]


def answer_text(r):
    i = _target(r)
    return r["messages"][i].get("content", "") if i < len(r["messages"]) else ""


def full_prompt(r):
    """The old one-message text (system + "\\n\\n" + prompt) of a row in either format: the same text for hashes and gates."""
    ms = prompt_messages(r)
    sy = [m.get("content", "") for m in ms if m.get("role") == "system"]
    us = [m.get("content", "") for m in ms if m.get("role") == "user"]
    return (sy[0] + "\n\n" if sy else "") + "\n\n".join(us)
# @@APP_FORMAT end
# review item #5: Zero-to-CAD scored on its own column (tools/train/z2c_eval.py is the source of this block)
# @@Z2C_EVAL begin
Z2C_DS = "solidsketch-evalsets"   # the frozen eval sets dataset (plan=train-evalsets); not attached = no Zero-to-CAD column


def z2c_sig(hashes):
    """One sha256 over the row hashes, in order: the same 100 turns <=> the same sig (manifest z2c_eval.sig)."""
    import hashlib
    return hashlib.sha256("\n".join(hashes).encode("utf-8")).hexdigest()


def z2c_load(root, slug, n):
    """The first n Zero-to-CAD rows of <root>/**/<slug>/dev.jsonl and {n, sig, note}; ([], note) when it is not there."""
    import glob, hashlib, json
    hits = sorted(f for f in glob.glob(f"{root}/**/dev.jsonl", recursive=True) if f"/{slug}/" in f)
    if not hits: return [], {"n": 0, "note": f"{slug} not attached: no Zero-to-CAD score"}
    dev = [json.loads(l) for l in open(hits[0], encoding="utf-8") if l.strip()]
    z = [r for r in dev if r.get("domain") == "z2c"][:n]
    hs = [hashlib.sha256((full_prompt(r) + "\x00" + answer_text(r)).encode("utf-8")).hexdigest() for r in z]
    return z, {"n": len(z), "sig": z2c_sig(hs), "note": f"first {len(z)} Zero-to-CAD rows of the frozen dev set"}
# @@Z2C_EVAL end
def eval_sig(ev):
    """The eval set + the prompt format: a base score saved in the old format is not reused (it is scored again)."""
    return hashlib.sha256(json.dumps(["app-format"] + [[r["kind"], full_prompt(r), answer_text(r)] for r in ev],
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
if LAUNCHER and NGPU > 1:
    script = os.path.abspath(globals().get("__file__") or "/kaggle/src/script.py")
    if not os.path.isfile(script): say("STOP: this script's own file is not found, torchrun cannot start it:", script); sys.exit(4)
    say(f"starting {NGPU} processes, one per GPU (torchrun) on", script)
    r = subprocess.run([sys.executable, "-m", "torch.distributed.run", "--standalone", f"--nproc_per_node={NGPU}", script])
    say("torchrun ended with", r.returncode); sys.exit(r.returncode)
torch.cuda.set_device(LOCAL)
if WORLD > 1:
    import datetime
    dist.init_process_group("nccl", timeout=datetime.timedelta(hours=2))   # the eval shards can end minutes apart
say("mode", MODE, S, "model", mdir, "data", data, "eval", edata, "gpus", NGPU, "processes", WORLD, torch.cuda.get_device_name(0))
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
    m = load_first(CLASSES, gpu, lambda: (gc.collect(), torch.cuda.empty_cache()), lambda *a: say(*a, every_rank=True))
    say(f"loaded {type(m).__name__} on cuda:{gpu}: {torch.cuda.memory_allocated(gpu) / 2 ** 30:.1f} GB", every_rank=True)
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
def flat_grads(ps):
    """The LoRA gradients as one flat tensor (zeros where a parameter got none), for one all_reduce per step."""
    return torch.cat([(p.grad if p.grad is not None else torch.zeros_like(p)).reshape(-1) for p in ps])
def set_grads(ps, flat):
    i = 0
    for p in ps: n = p.numel(); p.grad = flat[i:i + n].view_as(p).clone(); i += n
def sync_grads(ps, reduce):
    """Every rank's LoRA gradients summed (reduce = dist.all_reduce): the same as one GPU doing all the step's examples
    (tests/test_two_gpu.py). Each rank then takes the same optimizer step, so the weights stay the same everywhere."""
    if reduce is None: return
    f = flat_grads(ps); reduce(f); set_grads(ps, f)
def agree(flag):
    """True on every rank when it is true on any (the time limit must stop all ranks at the same step)."""
    if WORLD == 1: return bool(flag)
    t = torch.tensor([1.0 if flag else 0.0], device="cuda"); dist.all_reduce(t, op=dist.ReduceOp.MAX); return bool(t.item())
def total(*xs):
    if WORLD == 1: return list(xs)
    t = torch.tensor([float(x) for x in xs], device="cuda"); dist.all_reduce(t); return t.tolist()
def save_state(d, model, opt, scaler, meta):
    """The resume point (owner 2026-12-05: the full run goes on across Kaggle sessions): adapter + optimizer + scaler +
    position, written next to d first and then moved in, so a stop while saving leaves the last good one."""
    tmp = d + ".tmp"; shutil.rmtree(tmp, ignore_errors=True); os.makedirs(tmp)
    model.save_pretrained(tmp); torch.save({"opt": opt.state_dict(), "scaler": scaler.state_dict()}, f"{tmp}/opt.pt")
    json.dump(meta, open(f"{tmp}/state.json", "w"), indent=1)
    shutil.rmtree(d, ignore_errors=True); os.replace(tmp, d)
def load_state(d, model, opt, scaler):
    from peft import set_peft_model_state_dict
    from safetensors.torch import load_file
    set_peft_model_state_dict(model, load_file(f"{d}/adapter_model.safetensors", device="cpu"))
    st = torch.load(f"{d}/opt.pt", map_location="cpu", weights_only=False)
    opt.load_state_dict(st["opt"]); scaler.load_state_dict(st["scaler"])
    return json.load(open(f"{d}/state.json"))
def train_sig(enc):
    """The training order, so a resumed session checks it continues the same list (same data, same pick)."""
    return hashlib.sha256(json.dumps([[len(x[0]), x[1]] for x in enc]).encode()).hexdigest()[:16]
model = load(LOCAL); models = [model]
trainable = [p for p in model.parameters() if p.requires_grad]
if WORLD > 1:   # every rank starts from rank 0's LoRA
    with torch.no_grad():
        for p in trainable: dist.broadcast(p.data, 0)
if not RANK: model.print_trainable_parameters()
REDUCE = (lambda t: dist.all_reduce(t)) if WORLD > 1 else None

def rows(name): return [to_app(json.loads(l)) for l in open(f"{edata if name == 'eval' else data}/{name}.jsonl", encoding="utf-8")]
def as_ids(x):
    """apply_chat_template(tokenize=True) gives a list, a list of lists, a BatchEncoding / dict with input_ids, or a
    tokenizers.Encoding depending on the transformers version: always a flat list of int (tools/train/tests/test_ids.py)."""
    if isinstance(x, dict) or (hasattr(x, "keys") and "input_ids" in x): x = x["input_ids"]
    if hasattr(x, "ids"): x = x.ids
    if hasattr(x, "tolist"): x = x.tolist()
    x = list(x)
    if x and not isinstance(x[0], int): x = as_ids(x[0])
    return [int(i) for i in x]
def prompt_ids(r):
    """The prompt as the app sends it: [system, user] through the model's chat template, generation prompt on."""
    return as_ids(tok.apply_chat_template(prompt_messages(r), add_generation_prompt=True, tokenize=True))
def encode(r):
    """(ids cut at MAXLEN, n_prompt, mask). Single-answer rows: mask None, the loss is on everything after the prompt.
    Stage 6 rows with "weights" (one per message): the loss is on the weighted assistant turns only (stage5/multiturn.py
    spans: an unload_skill reopen is its own row, a corrected turn keeps weight 0); n_prompt = the first learned token."""
    if r.get("weights") is not None:
        full, sp = mt_spans(tok, r["messages"], r["weights"])
        if not sp: raise SystemExit("a row with weights learns no assistant turn")
        n0 = sp[0][0]; mask = [0] * (len(full) - n0)
        for a, b in sp:
            for i in range(a, b): mask[i - n0] = 1
        FULL_LEN.append(len(full)); return full[:MAXLEN], n0, mask[:max(0, MAXLEN - n0)]
    # the template's own end-of-turn tokens: the full chat must start with the prompt (checked), the rest is the answer
    p = prompt_ids(r)
    full = as_ids(tok.apply_chat_template(prompt_messages(r) + [{"role": "assistant", "content": answer_text(r)}], tokenize=True))
    if full[:len(p)] != p: raise SystemExit("chat template: the full chat does not start with the prompt")
    FULL_LEN.append(len(full)); return full[:MAXLEN], len(p), None
def mt_spans(tok, msgs, weights):
    """stage5/multiturn.py spans(): the full chat's ids and the [start, end) spans of the learned assistant turns."""
    full = as_ids(tok.apply_chat_template(msgs, tokenize=True)); out = []
    if len(weights) != len(msgs):   # the stage 6 recorder writes one weight per assistant turn, in order
        it = iter(weights); weights = [next(it) if m["role"] == "assistant" else 0 for m in msgs]
    for k, m in enumerate(msgs):
        if m["role"] != "assistant" or not weights[k]: continue
        pre = as_ids(tok.apply_chat_template(msgs[:k], add_generation_prompt=True, tokenize=True))
        upto = as_ids(tok.apply_chat_template(msgs[:k + 1], tokenize=True))
        if upto[:len(pre)] != pre or full[:len(upto)] != upto:
            raise SystemExit("chat template: the chat does not grow by prefix at assistant turn %d" % k)
        out.append((len(pre), len(upto)))
    return full, out
FULL_LEN = []   # each training row's full length before the cut, for the row count and LEN_FAIL
def answer_loss(model, ids, n_prompt, mask=None, dev="cuda"):
    """Loss on the answer only, from the answer's own logits: the model's built-in loss turns the whole sequence's
    logits (x 262k vocab) to float and ran out of memory on a T4 (tools/train/tests/test_loss.py). With a mask (stage 6
    multi-turn rows) only the learned tokens count; the tool Results between them are context."""
    if mask is not None:   # multi-turn: logits only where a learned token is predicted (the whole span x 262k ran out of memory)
        pos = [n_prompt + i for i, m in enumerate(mask) if m]
        logits = model(input_ids=torch.tensor([ids], device=dev), logits_to_keep=torch.tensor([p - 1 for p in pos], device=dev)).logits[0]
        return F.cross_entropy(logits.float(), torch.tensor([ids[p] for p in pos], device=dev))
    k = len(ids) - n_prompt + 1
    logits = model(input_ids=torch.tensor([ids], device=dev), logits_to_keep=k).logits[0, -k:-1]
    return F.cross_entropy(logits.float(), torch.tensor(list(ids[n_prompt:]), device=dev))

def same(a, b):
    try: return json.loads(a) == json.loads(b)
    except Exception: return a.strip() == b.strip()
def score(ev, tag):
    t0 = time.time()
    @torch.no_grad()
    def gen(part):
        model.eval(); got = []
        for r in part:
            ids = torch.tensor([prompt_ids(r)], device="cuda")
            out = model.generate(input_ids=ids, max_new_tokens=256, do_sample=False, use_cache=True)
            got.append(tok.decode(out[0, ids.shape[1]:], skip_special_tokens=True).strip())
        model.train(); return got
    parts = shards(list(range(len(ev))), WORLD); mine = gen([ev[j] for j in parts[RANK]])
    res = [mine]
    if WORLD > 1: res = [None] * WORLD; dist.all_gather_object(res, mine)
    answer = {}
    for p, g in zip(parts, res): answer.update(zip(p, g))
    ok = 0; kinds = {}; seen = []; doms = {}
    for j, r in enumerate(ev):
        got = answer[j]; good = same(got, answer_text(r)); ok += good
        k = r["kind"].split(":")[0]; kinds.setdefault(k, [0, 0]); kinds[k][0] += good; kinds[k][1] += 1
        d = r.get("domain") or "factory"; doms.setdefault(d, [0, 0]); doms[d][0] += good; doms[d][1] += 1
        seen.append({"kind": r["kind"], "got": got, "want": answer_text(r)})
    say(f"eval {tag}: {ok}/{len(ev)} exact in {(time.time() - t0) / 60:.1f} min on {WORLD} GPU(s)", kinds)
    for k in kinds:   # 3 answers per kind in the log; all of them in eval.json for tools/train/metrics.py
        for x in [x for x in seen if x["kind"].split(":")[0] == k][:3]: say("  sample", json.dumps(x, ensure_ascii=False)[:800])
    if len(doms) > 1: say("  by domain:", doms)
    return {"exact": ok, "n": len(ev), "by_kind": kinds, "by_domain": doms, "rows": seen}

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
if EVALSETS_DS:   # the dev set's first 150 rows are these same 150 in this order (tools/train/evalsets/build.py)
    ev = [to_app(json.loads(l)) for l in open(f"{ds_dir(EVALSETS_DS, 'dev')}/dev.jsonl", encoding="utf-8") if l.strip()][:EVAL_N if MODE in ("smoke", "dpo-smoke") else None]
ev_z, z_info = z2c_load("/kaggle/input", Z2C_DS, 8 if MODE in ("smoke", "dpo-smoke") else 100); say("Zero-to-CAD eval:", z_info)
all_train = rows("train"); train = pick(all_train, TRAIN_N or len(all_train), rnd)
if MODE == "smoke":   # owner 2026-12-18: the trial must hold the longest rows too, so a run that fits MAXLEN also fits the T4's memory
    longest = sorted(all_train, key=lambda r: -len(json.dumps(r.get("messages", r), ensure_ascii=False)))[:8]
    train = longest + [r for r in train if not any(r is x for x in longest)][:max(0, len(train) - len(longest))]
raw = [encode(r) for r in train]
enc = [x for x in raw if x[1] < len(x[0])] * EPOCHS   # the prompt alone fills MAXLEN: nothing to learn
# owner 2026-12-17: say how many rows really train (stage 5 trained 950 of 2,078 and nobody saw it)
bad = [(r.get("kind"), n_full, x[1]) for r, x, n_full in zip(train, raw, FULL_LEN) if n_full > MAXLEN]
ROWS = {"picked": len(train), "trained": sum(x[1] < len(x[0]) for x in raw), "prompt_fills_maxlen": sum(x[1] >= MAXLEN for x in raw),
        "answer_cut": sum(1 for _, n, p in bad if p < MAXLEN), "longest": max(FULL_LEN, default=0), "maxlen": MAXLEN}
say("training rows:", ROWS)
for b_ in bad[:10]: say("  too long (kind, tokens, prompt tokens):", b_)
if LEN_FAIL and bad:
    if not RANK: open(f"{OUT}/GATE.txt", "w").write(f"FAIL length: {len(bad)} rows longer than MAXLEN {MAXLEN} {json.dumps(ROWS)}\n")
    say(f"STOP: {len(bad)} rows do not fit MAXLEN {MAXLEN}; fix the data, no row is dropped or cut"); sys.exit(3)
sig = eval_sig(ev); tsig = train_sig(enc)
opt = torch.optim.AdamW(trainable, lr=LR)
scaler = torch.cuda.amp.GradScaler(enabled=not bf16); scaler.scale(torch.ones((), device="cuda"))   # its scale exists
state = {"step": 0, "seen": 0, "of": len(enc), "train_sig": tsig, "sessions": 0, "done": False, "train_n": TRAIN_N_SET,
         "init_ds": INIT_DS, "rows": ROWS}
if RESUME_DS:
    hits = [f for f in glob.glob("/kaggle/input/**/state.json", recursive=True) if f"/{RESUME_DS}/" in f]
    if not hits: say(f"STOP: resume dataset {RESUME_DS} has no state.json"); sys.exit(3)
    state = load_state(os.path.dirname(sorted(hits)[0]), model, opt, scaler)
    if state["train_sig"] != tsig: say("STOP: the checkpoint was made on another training list", state); sys.exit(3)
    say(f"resumed: step {state['step']}, {state['seen']} of {state['of']} examples, session {state['sessions'] + 1}")
    # stage 6: the best checkpoint so far rides in the resume dataset as best_* files (resume.sh) and goes on to this output
    best_in = [f for f in glob.glob("/kaggle/input/**/best_adapter_model.safetensors", recursive=True) if f"/{RESUME_DS}/" in f]
    if best_in and not RANK:
        os.makedirs(f"{OUT}/best", exist_ok=True); src = os.path.dirname(sorted(best_in)[0])
        for f in ("adapter_model.safetensors", "adapter_config.json", "eval_best.json"): shutil.copy(f"{src}/best_{f}", f"{OUT}/best/{f}")
        say("best checkpoint so far carried over: step", state.get("best", {}).get("step"))
elif INIT_DS:   # stage 2: the LoRA of the stage before, a new optimizer and a new list
    hits = [f for f in glob.glob("/kaggle/input/**/adapter_model.safetensors", recursive=True) if f"/{INIT_DS}/" in f]
    if not hits: say(f"STOP: start dataset {INIT_DS} has no adapter"); sys.exit(3)
    from peft import set_peft_model_state_dict
    from safetensors.torch import load_file
    set_peft_model_state_dict(model, load_file(sorted(hits)[0], device="cpu")); say("started from the adapter in", INIT_DS)
state["sessions"] += 1
def gen_points(rs):
    """Every trained assistant turn of rows rs (prompt = the messages before it, gold = its text), shuffled with seed 6 and
    numbered (gi): the gen sessions and the DPO kernel rebuild the same list from the same dataset."""
    pts = []
    for r in rs:
        ms = r["messages"]; ai = [i for i, m in enumerate(ms) if m.get("role") == "assistant"]; w = r.get("weights") or [1] * len(ai)
        for n, i in enumerate(ai):
            if n < len(w) and w[n]: pts.append({"id": r.get("id"), "kind": r.get("kind"), "turn": n, "prompt": ms[:i], "gold": ms[i].get("content", "")})
    random.Random(6).shuffle(pts)
    for gi, p in enumerate(pts): p["gi"] = gi
    return pts
if MODE.startswith("gen"):   # stage 6 plan A (owner 2026-12-17/21): K samples per trained turn from the kept adapter (INIT_DS); the
    # checker = exact match with the app's own gold turn (same()). Right samples feed SFT, wrong ones next to the gold feed DPO.
    K = 8; TEMP = 1.0; TOP_P = 0.95; GEN_TIME_H = 1.0 if MODE == "gen-smoke" else 6.0
    pts = gen_points(all_train); n_all = len(pts)
    done = set()   # gen (owner 2026-12-21: new questions, then every trained turn, ~72 GPU h over weeks): turns earlier sessions wrote
    for f in glob.glob("/kaggle/input/**/solidsketch-gen-s6*-out/**/*.jsonl", recursive=True):
        for l in open(f, encoding="utf-8"):
            if l.strip(): done.add(json.loads(l)["gi"])
    if MODE == "gen": pts = [p for p in pts if p["gi"] not in done]
    if MODE == "gen-smoke":   # the 4 longest prompts (memory with K sequences) + 28 drawn at random
        lg = sorted(pts, key=lambda p: -len(json.dumps(p["prompt"], ensure_ascii=False)))[:4]
        pts = lg + [p for p in pts if not any(p is x for x in lg)][:28]
    say(f"gen: {len(pts)} of {n_all} trained turns left ({len(done)} done earlier), {K} samples each, temperature {TEMP}, top_p {TOP_P}")
    GREEDY = MODE == "gen-test"   # owner 2026-12-28: score the held-out scene-tool questions, one greedy answer each
    if GREEDY: K = 1; GEN_TIME_H = 0.8
    model.eval(); mine = []; t_g = time.time(); out = None
    with torch.no_grad():
        for p in shards(pts, WORLD)[RANK]:
            if time.time() - T0 > GEN_TIME_H * 3600: say("gen: time is up", every_rank=True); break
            ids = torch.tensor([as_ids(tok.apply_chat_template(p["prompt"], add_generation_prompt=True, tokenize=True))], device="cuda")
            ss = []; L = ids.shape[1]; CH = K if L < 2000 else 4 if L < 3000 else 2   # gen-smoke: 8 at once ran out of memory at 3,661 tokens; halved again on an out-of-memory
            while len(ss) < K:   # gen-smoke 2026-12-21: 8 sequences of the longest prompt (~3,900 tokens) asked 3.2 GiB more than a T4 has
                try:
                    out = model.generate(input_ids=ids, max_new_tokens=256, **({"do_sample": False} if GREEDY else {"do_sample": True, "temperature": TEMP, "top_p": TOP_P}), num_return_sequences=min(CH, K - len(ss)), use_cache=True)
                    ss += [tok.decode(o[ids.shape[1]:], skip_special_tokens=True).strip() for o in out]
                except torch.OutOfMemoryError:
                    if CH == 1: raise
                    out = None; gc.collect(); torch.cuda.empty_cache(); CH //= 2; say(f"gen: out of memory at {ids.shape[1]} prompt tokens, {CH} sequences at a time from now", every_rank=True)
            mine.append({"gi": p["gi"], "id": p["id"], "kind": p["kind"], "turn": p["turn"], "gold": p["gold"], "prompt_tokens": ids.shape[1],
                         "samples": [{"t": x, "ok": same(x, p["gold"])} for x in ss]})
    secs = time.time() - t_g; got = [mine]
    if WORLD > 1: got = [None] * WORLD; dist.all_gather_object(got, mine); tot = [None] * WORLD; dist.all_gather_object(tot, secs); secs = max(tot)
    if not RANK:
        allr = [x for g in got for x in g]
        with open(f"{OUT}/gen.jsonl", "w", encoding="utf-8") as f:
            for x in allr: f.write(json.dumps(x, ensure_ascii=False) + "\n")
        nr = [sum(s["ok"] for s in x["samples"]) for x in allr]; kinds = {}
        for x, k_ in zip(allr, nr): kk = (x["kind"] or "?").split(":")[0]; kinds.setdefault(kk, [0, 0]); kinds[kk][0] += k_; kinds[kk][1] += K
        summ = {"turns": len(allr), "of": n_all, "K": K, "secs": round(secs), "s_per_turn_per_gpu": round(secs / max(1, len(allr) / WORLD), 1),
                "right_samples": sum(nr), "turns_all_right": sum(k_ == K for k_ in nr), "turns_none_right": sum(k_ == 0 for k_ in nr),
                "dpo_pairs": sum(K - k_ for k_ in nr), "max_prompt_tokens": max((x["prompt_tokens"] for x in allr), default=0),
                "gpu_gb": [round(torch.cuda.max_memory_allocated(d) / 2**30, 1) for d in range(torch.cuda.device_count())], "by_kind": kinds,
                "full_estimate_h": round(n_all * secs / max(1, len(allr)) / 3600, 1),
                "done_before": len(done), "left_after": n_all - len(done) - len(allr) if MODE == "gen" else None}
        json.dump(summ, open(f"{OUT}/gen_summary.json", "w"), indent=1); say("GEN", json.dumps(summ))
        if GREEDY:   # per tool: the turns whose gold line is a tool call, then the closing answers
            tt = {}
            for x in allr:
                col = "call" if x["gold"].startswith('{"tool"') else "other"; c = tt.setdefault(x["kind"], {}).setdefault(col, [0, 0])
                c[0] += x["samples"][0]["ok"]; c[1] += 1
            say("SCENE", json.dumps(tt))
            for x in [x for x in allr if x["gold"].startswith('{"tool"') and not x["samples"][0]["ok"]][:30]:
                say("SCENEMISS", x["kind"], "want", x["gold"][:200], "got", x["samples"][0]["t"][:200])
    if WORLD > 1: dist.barrier()
    sys.exit(0)
DPO_BETA = 0.1
def seq_logp(ids, n_prompt):
    """Sum of the log-probabilities of the answer tokens ids[n_prompt:] (logits only at those positions)."""
    pos = list(range(n_prompt, len(ids)))
    logits = model(input_ids=torch.tensor([ids], device="cuda"), logits_to_keep=torch.tensor([p - 1 for p in pos], device="cuda")).logits[0]
    return torch.log_softmax(logits.float(), -1).gather(1, torch.tensor([[ids[p]] for p in pos], device="cuda")).sum()
if MODE.startswith("dpo"):   # stage 6 plan B (owner 2026-12-17/21): DPO on the gen pairs (gold = chosen, a wrong sample = rejected).
    # The reference is the starting adapter (INIT_DS, step 412): its log-probabilities are computed once before training, so
    # no second model is kept. Checkpoints and the gate as in the SFT run (push.sh sets the gate to the stage 6 result).
    pairs = []
    for out_ds, q_ds in (("solidsketch-gen-s6b-out", "solidsketch-gen-s6b-q"), ("solidsketch-gen-s6b-train-out", "solidsketch-ai-train-s6c")):
        files = sorted(glob.glob(f"/kaggle/input/**/{out_ds}/**/*.jsonl", recursive=True))
        if not files: continue
        pts = gen_points([to_app(json.loads(l)) for l in open(f"{ds_dir(q_ds, 'train')}/train.jsonl", encoding="utf-8") if l.strip()]); seen = set()
        for f in files:
            for l in open(f, encoding="utf-8"):
                if not l.strip(): continue
                x = json.loads(l)
                if x["gi"] in seen: continue
                seen.add(x["gi"]); p = pts[x["gi"]]
                if p["gold"] != x["gold"]: say("STOP: gen part does not match", q_ds, x["gi"]); sys.exit(3)
                bad = list(dict.fromkeys(s_["t"] for s_ in x["samples"] if not s_["ok"] and s_["t"].strip()))[:2]
                pairs += [(p["prompt"], p["gold"], b_) for b_ in bad]
        say(f"dpo: {out_ds}: {len(seen)} turns read")
    if MODE == "dpo-smoke": pairs = pairs[:96]
    def pair_ids(prompt, ans):
        pi = as_ids(tok.apply_chat_template(prompt, add_generation_prompt=True, tokenize=True))
        fi = as_ids(tok.apply_chat_template(prompt + [{"role": "assistant", "content": ans}], tokenize=True))
        if fi[:len(pi)] != pi: raise SystemExit("chat template: the full chat does not start with the prompt")
        return fi, len(pi)
    penc = []
    for pr, ch, rj in pairs:
        (ci, cn), (ri, rn) = pair_ids(pr, ch), pair_ids(pr, rj)
        if max(len(ci), len(ri)) <= MAXLEN: penc.append([ci, cn, ri, rn])
    say(f"dpo: {len(pairs)} pairs, {len(penc)} fit MAXLEN {MAXLEN}")
    if not penc: say("STOP: no DPO pairs"); sys.exit(3)
    if len(state.get("dpo_refs") or []) != len(penc):   # once, from the starting adapter; a resumed session reads them from its state
        model.eval(); refs = []
        with torch.no_grad(), torch.autocast("cuda", dtype=dt):
            for j in shards(list(range(len(penc))), WORLD)[RANK]:
                ci, cn, ri, rn = penc[j]; refs.append((j, seq_logp(ci, cn).item(), seq_logp(ri, rn).item()))
        got_ = [refs]
        if WORLD > 1: got_ = [None] * WORLD; dist.all_gather_object(got_, refs)
        state["dpo_refs"] = [None] * len(penc)
        for g_ in got_:
            for j, a_, b_ in g_: state["dpo_refs"][j] = [a_, b_]
        model.train(); say("dpo: reference log-probabilities done")
    for j, rf in enumerate(state["dpo_refs"]): penc[j] += rf
    random.Random(7).shuffle(penc); enc = penc
def score_base():
    """The base model = the adapter switched off (smoke 2026-12-05: after a resume the adapter is loaded)."""
    with model.disable_adapter():
        b = score(ev, "base")
    b["sig"] = sig; state["base"] = base_small(b); return b
def base_small(b): return {k: b[k] for k in ("exact", "n", "by_kind", "rows", "sig") if k in b}
base = (cached_base(BASE, sig) if S["REUSE_BASE"] else None) or state.get("base")
if CKPTS and not base:   # stage 6: the bar is stage 4's adapter (GATE_DEV / GATE_Z2C), so the bare base is not scored again
    base = {"exact": GATE_DEV, "n": len(ev), "note": "stage 4 adapter, not scored here"}; state["base"] = base
if base: say(f"eval base: reused, {base['exact']}/{base['n']} exact (saved, same 150 turns)")
else:
    base = score_base()
    if not RANK: json.dump(base, open(f"{OUT}/eval_base.json", "w"), indent=1)
res = {"base": base}
base_z = state.get("base_z2c")   # the base on the Zero-to-CAD 100: scored once, kept in the state for later sessions
if CKPTS and ev_z and not base_z:
    base_z = {"exact": GATE_Z2C, "n": z_info["n"], "sig": z_info["sig"], "note": "stage 4 adapter, not scored here"}; state["base_z2c"] = base_z
if ev_z and not (base_z and base_z.get("sig") == z_info["sig"]):
    with model.disable_adapter():
        base_z = score(ev_z, "base z2c")
    base_z = dict(base_small(base_z), sig=z_info["sig"]); state["base_z2c"] = base_z
model.train()
step0 = state["step"]; run = 0.0; t_train = time.time(); n_tok = 0; n_ex = 0
deadline = T0 + TIME_H * 3600 - 30 * 60   # leave 30 min for the last eval and save
def part_loss(part):
    """This rank's share of a step: answer-only loss, scaled by the GradScaler, backward."""
    tot = 0.0; ntok = 0
    if MODE.startswith("dpo"):   # -log sigmoid(beta * ((chosen - its reference) - (rejected - its reference)))
        for ci, cn, ri, rn, rc, rr in part:
            with torch.autocast("cuda", dtype=dt):
                loss = -F.logsigmoid(DPO_BETA * ((seq_logp(ci, cn) - rc) - (seq_logp(ri, rn) - rr))) / ACC
            scaler.scale(loss).backward(); tot += loss.item(); ntok += len(ci) + len(ri)
        return tot, ntok
    for ids, n_prompt, mask in part:
        with torch.autocast("cuda", dtype=dt):
            loss = answer_loss(model, ids, n_prompt, mask) / ACC
        scaler.scale(loss).backward(); tot += loss.item(); ntok += len(ids)
    return tot, ntok
def lr_at(step, total, lr=LR, warm=0.05, floor=0.1):
    """Owner 2026-12-05 19:09 (stage 2): learning rate with 5 % linear warmup, then cosine down to 10 % of LR (gemma.ai
    best practices for LoRA). From the step number only, so a resumed session goes on at the right rate."""
    import math
    w = max(1, int(total * warm))
    if step < w: return lr * (step + 1) / w
    p = min(1.0, (step - w) / max(1, total - w))
    return lr * (floor + (1 - floor) * 0.5 * (1 + math.cos(math.pi * p)))
TOTAL_STEPS = -(-len(enc) // ACC)
CK_AT = sorted({max(1, round(TOTAL_STEPS * i / CKPTS)) for i in range(1, CKPTS + 1)}) if CKPTS else []
if CKPTS: say("checkpoints scored at steps", CK_AT, "of", TOTAL_STEPS)
def ck_due(): return state["step"] in CK_AT and state["step"] not in [c["step"] for c in state.get("ckpts", [])]
def ck_eval():
    """Owner 2026-12-17: score this checkpoint on the dev set and Zero-to-CAD; keep the adapter if it is the best so far
    (passes the gate first, then the higher dev + Zero-to-CAD; the earlier one on a tie)."""
    t = time.time(); s = state["step"]
    d = score(ev, f"checkpoint step {s}"); z = score(ev_z, f"checkpoint step {s} z2c") if ev_z else None
    row = {"step": s, "dev": d["exact"], "n": d["n"], "z2c": z["exact"] if z else None, "z2c_n": z["n"] if z else None}
    row["pass"] = row["dev"] >= GATE_DEV and (z is None or row["z2c"] >= GATE_Z2C)
    key = lambda c: (c["pass"], c["dev"] + (c["z2c"] or 0))
    best = state.get("best")
    if best is None or key(row) > key(best):
        state["best"] = row
        if not RANK:
            shutil.rmtree(f"{OUT}/best", ignore_errors=True); model.save_pretrained(f"{OUT}/best"); tok.save_pretrained(f"{OUT}/best")
            json.dump({"dev": d, "z2c": z, "step": s}, open(f"{OUT}/best/eval_best.json", "w"), indent=1)
    state.setdefault("ckpts", []).append(row); state["eval_min"] = (time.time() - t) / 60
    say(f"checkpoint step {s}: dev {row['dev']}/{row['n']}, z2c {row['z2c']}/{row['z2c_n']}, gate {'pass' if row['pass'] else 'below'};"
        f" best so far step {state['best']['step']}; {state['eval_min']:.1f} min")
    if not RANK: save_state(f"{OUT}/resume", model, opt, scaler, state); json.dump(state, open(f"{OUT}/progress.json", "w"), indent=1)
    model.train()
def ck_time():   # not enough time left to score a checkpoint (its time measured on the first one; 5 min until then)
    return agree(time.time() + (state.get("eval_min", 5) + 10) * 60 > T0 + TIME_H * 3600)
stopped = False
if CKPTS and ck_due():   # a checkpoint the last session had no time to score
    if ck_time(): say("no time to score the waiting checkpoint in this session"); stopped = True
    else: ck_eval()
for b in (range(0) if stopped else range(state["seen"], len(enc), ACC)):
    if agree(time.time() > deadline): say("time budget reached for this session"); stopped = True; break
    batch = enc[b:b + ACC]; tot, ntok = part_loss(shards(batch, WORLD)[RANK])
    sync_grads(trainable, REDUCE)
    scaler.unscale_(opt); torch.nn.utils.clip_grad_norm_(trainable, 1.0)
    for g in opt.param_groups: g["lr"] = lr_at(state["step"], TOTAL_STEPS)
    scaler.step(opt); scaler.update(); opt.zero_grad(set_to_none=True)
    tot, ntok = total(tot, ntok)
    state["step"] += 1; state["seen"] = b + len(batch); run += tot; n_tok += ntok; n_ex += len(batch)
    k = state["step"] - step0
    if k % 5 == 0:
        el = time.time() - t_train
        say(f"step {state['step']}/{-(-len(enc) // ACC)} ({state['seen']} of {len(enc)} examples) loss {run / 5:.4f} "
            f"{el / k:.1f} s/step = {k / el:.3f} steps/s, {n_tok / n_ex:.0f} tokens/example | {gpu_use(smi())}"); run = 0.0
    if k % SAVE_EVERY == 0 and not RANK: save_state(f"{OUT}/resume", model, opt, scaler, state); say(f"checkpoint at step {state['step']}")
    if CKPTS and ck_due():
        if ck_time():
            if not RANK: save_state(f"{OUT}/resume", model, opt, scaler, state)
            say("no time left to score this checkpoint: next session scores it first"); stopped = True; break
        ck_eval()
state["done"] = not stopped
k = state["step"] - step0
res.update({"train_s_per_step": (time.time() - t_train) / max(1, k), "gpus": WORLD, "mode": MODE, "steps": state["step"],
            "examples": state["seen"], "of": len(enc), "sessions": state["sessions"]})
if not RANK:
    save_state(f"{OUT}/resume", model, opt, scaler, state)
    if MODE == "smoke":   # the resume path on Kaggle's own libraries: load the point just saved, the weights must match
        before = [p.detach().clone() for p in trainable]; load_state(f"{OUT}/resume", model, opt, scaler)
        say("resume check:", "OK" if all(torch.equal(x, p) for x, p in zip(before, trainable)) else "PROBLEM: weights differ")
    json.dump(state, open(f"{OUT}/progress.json", "w"), indent=1)
if not state["done"]:   # the next session (tools/train/resume.sh) goes on from OUT/resume; scored once training ends
    say(f"session {state['sessions']} ends at {state['seen']} of {len(enc)} examples; next: resume")
elif CKPTS:   # stage 6: the adapter is the best checkpoint, already scored; the gate decides whether anything follows
    bst = state["best"]; be = json.load(open(f"{OUT}/best/eval_best.json")) if not RANK else None
    res["trained"] = be["dev"] if be else None; res["ckpts"] = state["ckpts"]; res["best"] = bst; res["rows"] = ROWS
    if ev_z and be: res["z2c"] = {"n": z_info["n"], "sig": z_info["sig"], "base": base_z, "trained": be["z2c"]}
    if not RANK:
        shutil.copytree(f"{OUT}/best", f"{OUT}/adapter", dirs_exist_ok=True); tok.save_pretrained(f"{OUT}/adapter")
        g = (f"{'PASS' if bst['pass'] else 'FAIL'} best step {bst['step']}: dev {bst['dev']}/{bst['n']} (gate {GATE_DEV}), "
             f"z2c {bst['z2c']}/{bst['z2c_n']} (gate {GATE_Z2C}); all: {json.dumps(state['ckpts'])}\n")
        open(f"{OUT}/GATE.txt", "w").write(g); say("GATE", g.strip())
        json.dump(res, open(f"{OUT}/eval.json", "w"), indent=1)
else:
    if not RANK: model.save_pretrained(f"{OUT}/adapter"); tok.save_pretrained(f"{OUT}/adapter")
    res["trained"] = score(ev, "trained")
    if ev_z:   # own column beside the 150 factory turns (compare.py)
        res["z2c"] = {"n": z_info["n"], "sig": z_info["sig"], "base": base_z, "trained": score(ev_z, "trained z2c")}
        say("Zero-to-CAD", base_z["exact"], "->", res["z2c"]["trained"]["exact"], "of", z_info["n"])
    if not RANK: json.dump(res, open(f"{OUT}/eval.json", "w"), indent=1); say("done", res["base"]["exact"], "->", res["trained"]["exact"])
if WORLD > 1: dist.barrier(); dist.destroy_process_group()

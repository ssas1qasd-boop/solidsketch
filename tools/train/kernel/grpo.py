"""Owner 2026-12-05, stage 3: learning by reward (GRPO, TRL) on top of stage 2, private Kaggle kernel (both T4s, torchrun).
Start: Gemma 4 E2B-it + stage 2's LoRA (INIT_DS = solidsketch-lora-z-final). The model answers each training prompt
NUM_GEN times (temperature 1.0); tools/train/grpo/rewards.py scores every answer against the turn's right answer
(format 0.5, parts 0.5, match 2.0) and the LoRA moves toward the better answers of each group. Owner's three additions:
  1. learning rate with cosine decay and 5 % warmup (gemma.ai best practices for LoRA);
  2. a validation curve: every EVAL_EVERY steps, greedy exact score + mean reward on CURVE_N held-out turns
     (/kaggle/working/curve.json), and the exact score on the same 150 held-out turns before and after (eval.json);
  3. the reward learning itself.
Prompts: training rows only (map lines, task calls, mistake -> fix), never the held-out turns. Same output layout as
train.py (resume/ adapter + state.json, progress.json, eval.json), so tools/train/export.sh exports it (which=grpo).
Stops TIME_H after the start, leaving time for the last score and save."""
import glob, json, os, random, subprocess, sys, time

# Owner 2026-12-05 18:46: both T4s, as train.py does: the first process (no LOCAL_RANK) installs, then starts torchrun on
# this same file, one process per GPU; TRL runs data parallel (each GPU answers its own prompts, gradients averaged).
LAUNCHER = "LOCAL_RANK" not in os.environ
# review 2026-12-06: pinned versions (a resumed session must run the same libraries); the kernel writes versions.json and a
# resume stops when they differ (tools/train/tests/test_grpo_kernel.py). Confirm against stage 2's log before stage 3.
PINS = ["transformers==5.26.0", "peft==0.22.0", "accelerate==1.16.0", "trl==1.19.0", "datasets==5.2.0"]
if LAUNCHER: subprocess.run([sys.executable, "-m", "pip", "install", "-q", *PINS], check=False)
import torch
RANK = int(os.environ.get("RANK", 0)); LOCAL = int(os.environ.get("LOCAL_RANK", 0)); DEV = f"cuda:{LOCAL}"
NGPU = torch.cuda.device_count()
if LAUNCHER and NGPU > 1:
    script = os.path.abspath(globals().get("__file__") or "/kaggle/src/script.py")
    if not os.path.isfile(script): print("STOP: this script's own file is not found, torchrun cannot start it:", script); sys.exit(4)
    print(f"starting {NGPU} processes, one per GPU (torchrun) on", script, flush=True)
    r = subprocess.run([sys.executable, "-m", "torch.distributed.run", "--standalone", f"--nproc_per_node={NGPU}", script])
    print("torchrun ended with", r.returncode, flush=True); sys.exit(r.returncode)
from datasets import Dataset
from peft import LoraConfig, get_peft_model, set_peft_model_state_dict
from safetensors.torch import load_file
from transformers import AutoModelForCausalLM, AutoModelForImageTextToText, AutoTokenizer, TrainerCallback
from trl import GRPOConfig, GRPOTrainer

T0 = float(os.environ.get("SS_T0") or time.time()); os.environ["SS_T0"] = str(T0); OUT = "/kaggle/working"
TRAIN_DS = "solidsketch-ai-train-z2c"; FACTORY_DS = "solidsketch-ai-train-v2"; EVAL_DS = "solidsketch-ai-train"
INIT_DS = "solidsketch-lora-z-final"
# stage3.sh names the checkpoint dataset of the session before (stage3_resume.sh); empty = start from the beginning
RESUME_DS = ""
MODE = "full"   # stage3.sh: "smoke" = a few steps to check the kernel end to end
S = {"smoke": dict(PROMPTS=24, TIME_H=0.75, EVAL_N=16, CURVE_N=8, EVAL_EVERY=4),
     "full": dict(PROMPTS=1200, TIME_H=6.3, EVAL_N=150, CURVE_N=30, EVAL_EVERY=40)}[MODE]
EVAL_MAX_NEW = 256   # the eval's answer length (train.py score, score_export.py): GRPO completions get the same room
NUM_GEN = 4; MAX_NEW = EVAL_MAX_NEW; SAVE_STEPS = 20; LR = 5e-5; R3 = 32   # R3: the fresh stage 3 LoRA rank (owner 19:12)   # LoRA RL: lower than SFT's 1e-4 (gemma.ai: 5e-6 .. 1.5e-4 for RL LoRA)
# stage3.sh embeds the untrained model's saved score (tools/train/eval_base.json), the export gate's floor
BASE = ""

# @@REWARDS@@  (stage3.sh puts tools/train/grpo/rewards.py here)


def prompts_per_step(per_device, world, accum, num_gen):
    """Prompts in one optimizer step: each device answers per_device completions = per_device / num_gen prompts."""
    return per_device * world * accum // num_gen


def reward_line(step, logs):
    """The reward diagnostics of one Trainer log (TRL's own metrics, nothing computed here), or None without any."""
    keys = ("reward", "reward_std", "frac_reward_zero_std", "completions/mean_length")
    got = {k: logs[k] for k in keys if isinstance(logs.get(k), (int, float))}
    return {"step": step, **got} if got else None


def zero_std_streak(streak, logs):
    """Logs in a row where every prompt's group tied (frac_reward_zero_std 1.0): GRPO learns nothing from such a step."""
    f = logs.get("frac_reward_zero_std")
    if not isinstance(f, (int, float)): return streak
    return streak + 1 if f >= 1.0 else 0


def is_done(global_step, max_steps):
    """Done only when every planned step ran (review 2026-12-06: `steps > 0` called a time-limited run done)."""
    return max_steps > 0 and global_step >= max_steps


def latest_checkpoint(root):
    """The newest complete Trainer checkpoint (checkpoint-<step> with trainer_state.json) under root, or None."""
    best = None
    for d in glob.glob(os.path.join(root, "**", "checkpoint-*"), recursive=True):
        tail = os.path.basename(d).split("-")[-1]
        if tail.isdigit() and os.path.isfile(os.path.join(d, "trainer_state.json")) and (best is None or int(tail) > best[0]):
            best = (int(tail), d)
    if best is None and os.path.isfile(os.path.join(root, "trainer_state.json")): return root   # a flat checkpoint dataset
    return best[1] if best else None


def versions():
    import importlib.metadata as md
    return {p.split("==")[0]: md.version(p.split("==")[0]) for p in PINS}


def say(*a):
    if RANK == 0: print(f"[{(time.time() - T0) / 60:6.1f} min]", *a, flush=True)


def ds_file(slug, name):
    hits = [f for f in glob.glob(f"/kaggle/input/**/{name}.jsonl", recursive=True) if f"/{slug}/" in f]
    if not hits: raise SystemExit(f"STOP: {slug} has no {name}.jsonl")
    return sorted(hits)[0]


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


def rows(slug, name): return [to_app(json.loads(l)) for l in open(ds_file(slug, name), encoding="utf-8") if l.strip()]


mdir = os.path.dirname(sorted(glob.glob("/kaggle/input/**/gemma-4-e2b-it/**/config.json", recursive=True))[0])
tok = AutoTokenizer.from_pretrained(mdir)
dt = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
model = None
for cls in (AutoModelForCausalLM, AutoModelForImageTextToText):
    try: model = cls.from_pretrained(mdir, torch_dtype=dt, device_map={"": DEV}); break
    except Exception as e: say(cls.__name__, "failed:", repr(e)[:200]); torch.cuda.empty_cache()
if model is None: raise SystemExit("STOP: no model class loads")
model.gradient_checkpointing_enable(); model.enable_input_require_grads()
model = get_peft_model(model, LoraConfig(r=16, lora_alpha=32, lora_dropout=0.05, task_type="CAUSAL_LM",
    target_modules=r"^(?!.*(vision|audio)).*\.(q_proj|k_proj|v_proj|o_proj|gate_proj|up_proj|down_proj)$"))
hits = [f for f in glob.glob("/kaggle/input/**/adapter_model.safetensors", recursive=True) if f"/{INIT_DS}/" in f]
if not hits: raise SystemExit(f"STOP: {INIT_DS} has no adapter")
set_peft_model_state_dict(model, load_file(sorted(hits)[0], device="cpu")); say("started from stage 2's adapter", hits[0])
# Owner 2026-12-05 19:12: stage 2's LoRA goes into the weights, then a fresh, bigger LoRA (r=32) learns on top of it.
# The export merges both, in order (export.py, SS_ADAPTER_DIR = stage 2 : stage 3); stage 2's adapter is kept beside ours.
if RANK == 0:
    import shutil; os.makedirs(f"{OUT}/stage2_adapter", exist_ok=True)
    for f in ("adapter_model.safetensors", "adapter_config.json"): shutil.copy(os.path.join(os.path.dirname(hits[0]), f), f"{OUT}/stage2_adapter/")
model = model.merge_and_unload()
model = get_peft_model(model, LoraConfig(r=R3, lora_alpha=2 * R3, lora_dropout=0.05, task_type="CAUSAL_LM",
    target_modules=r"^(?!.*(vision|audio)).*\.(q_proj|k_proj|v_proj|o_proj|gate_proj|up_proj|down_proj)$"))
say(f"stage 2 merged into the weights; new LoRA r={R3}, alpha={2 * R3}")
for p in model.parameters():
    if p.requires_grad: p.data = p.data.float()

# the same 150 held-out turns as every stage (train.py: version 1's eval.jsonl, Random(1).shuffle)
rnd = random.Random(1); ev = rows(EVAL_DS, "eval"); rnd.shuffle(ev); ev = ev[:S["EVAL_N"]]
held = {full_prompt(r) for r in ev}


def prompt_ids(msgs): return tok.apply_chat_template(msgs, add_generation_prompt=True, tokenize=True, return_dict=False)


def as_list(x):
    if hasattr(x, "input_ids"): x = x.input_ids
    if isinstance(x, dict): x = x["input_ids"]
    if x and isinstance(x[0], list): x = x[0]
    return list(x)


@torch.no_grad()
def answer(msgs):
    ids = torch.tensor([as_list(prompt_ids(msgs))], device=DEV)
    out = model.generate(input_ids=ids, max_new_tokens=EVAL_MAX_NEW, do_sample=False, use_cache=True)
    return tok.decode(out[0, ids.shape[1]:], skip_special_tokens=True).strip()


def score(part, tag):
    model.eval(); t0 = time.time(); got = [answer(prompt_messages(r)) for r in part]; model.train()
    want = [answer_text(r) for r in part]
    exact = sum(parse(g) is not None and parse(g) == parse(w) or g.strip() == w.strip() for g, w in zip(got, want))
    rew = sum(total(full_prompt(r), g, w) for r, g, w in zip(part, got, want)) / max(1, len(part))
    say(f"eval {tag}: {exact}/{len(part)} exact, mean reward {rew:.3f} / 3.0, {(time.time() - t0) / 60:.1f} min")
    return {"exact": exact, "n": len(part), "reward": rew,
            "rows": [{"kind": r["kind"], "got": g, "want": w} for r, g, w in zip(part, got, want)]}


# prompts: training rows only; map lines, task calls and mistake -> fix (the how-to answers are free text: no reward)
pool = [r for slug in (TRAIN_DS, FACTORY_DS) for r in rows(slug, "train")
        if r["kind"] != "howto" and full_prompt(r) not in held and parse(answer_text(r)) is not None]
rnd.shuffle(pool)
fix = [r for r in pool if r["kind"].startswith("fix:")]; other = [r for r in pool if not r["kind"].startswith("fix:")]
n = S["PROMPTS"]; picked = fix[:int(n * 0.4)]; picked += other[:n - len(picked)]; rnd.shuffle(picked)   # 40 % fixes
say(f"prompts: {len(picked)} ({sum(r['kind'].startswith('fix:') for r in picked)} fixes) from {len(pool)} training rows")
train = Dataset.from_list([{"prompt": prompt_messages(r), "gold": answer_text(r), "kind": r["kind"]} for r in picked])   # [system, user]

ev_z, z_info = z2c_load("/kaggle/input", Z2C_DS, 8 if MODE == "smoke" else 100); say("Zero-to-CAD eval:", z_info)
start = score(ev, "start (stage 2)") if RANK == 0 else None
start_z = score(ev_z, "start z2c") if RANK == 0 and ev_z else None
curve = []; curve_set = ev[:S["CURVE_N"]]


class Watch(TrainerCallback):
    """The validation curve and the time limit."""
    def on_step_end(self, args, state, control, **kw):
        if state.global_step % S["EVAL_EVERY"] == 0 and RANK == 0:
            c = score(curve_set, f"curve step {state.global_step}")
            curve.append({"step": state.global_step, "exact": c["exact"], "n": c["n"], "reward": c["reward"]})
            json.dump(curve, open(f"{OUT}/curve.json", "w"), indent=1)
        if time.time() - T0 > S["TIME_H"] * 3600 - 45 * 60: say("time limit: stopping"); control.should_training_stop = True
        return control


class RewardLog(TrainerCallback):
    """Log only (review 2026-12-08): reward mean/std and the share of tied groups at every step, to reward_log.jsonl and the log."""
    streak = 0
    def on_log(self, args, state, control, logs=None, **kw):
        if RANK != 0 or not logs: return control
        row = reward_line(state.global_step, logs)
        if row is None: return control
        with open(f"{OUT}/reward_log.jsonl", "a") as f: f.write(json.dumps(row) + "\n")
        self.streak = zero_std_streak(self.streak, logs)
        say("reward", " ".join(f"{k}={v:.3g}" for k, v in row.items() if k != "step"), f"(step {row['step']})")
        if self.streak >= 3: say(f"WARNING: {self.streak} logs in a row with every group tied (frac_reward_zero_std 1.0): no learning signal")
        return control


cfg = GRPOConfig(output_dir=f"{OUT}/grpo", learning_rate=LR, lr_scheduler_type="cosine", warmup_steps=0.05,
                 beta=0.0, num_generations=NUM_GEN, max_completion_length=MAX_NEW, temperature=1.0,
                 per_device_train_batch_size=NUM_GEN, gradient_accumulation_steps=2, gradient_checkpointing=True,
                 num_train_epochs=1, max_grad_norm=0.5, fp16=dt == torch.float16, bf16=dt == torch.bfloat16,
                 logging_steps=1, save_strategy="steps", save_steps=SAVE_STEPS, save_total_limit=2, report_to="none", log_completions=False, remove_unused_columns=False,
                 ddp_timeout=7200, ddp_find_unused_parameters=False)
trainer = GRPOTrainer(model=model, reward_funcs=REWARDS, args=cfg, train_dataset=train, processing_class=tok, callbacks=[Watch(), RewardLog()])
ck = None
if RESUME_DS:   # the next Kaggle session goes on from the last checkpoint (same prompts: seeded pick, same files)
    hits = [d for d in glob.glob("/kaggle/input/**/versions.json", recursive=True) if f"/{RESUME_DS}/" in d]
    old = json.load(open(hits[0])) if hits else {}
    if old and old != versions(): raise SystemExit(f"STOP: the checkpoint was made with {old}, this session has {versions()}")
    ck = latest_checkpoint(next((d for d in glob.glob("/kaggle/input/**/" + RESUME_DS, recursive=True)), "/nonexistent"))
    if not ck: raise SystemExit(f"STOP: resume dataset {RESUME_DS} has no checkpoint-<step> with trainer_state.json")
    say("resuming from", ck)
if RANK == 0: json.dump(versions(), open(f"{OUT}/versions.json", "w"))
t = time.time(); trainer.train(resume_from_checkpoint=ck); steps = trainer.state.global_step
say(f"GRPO: {steps} steps in {(time.time() - t) / 60:.0f} min")

if RANK == 0:
    os.makedirs(f"{OUT}/resume", exist_ok=True); model.save_pretrained(f"{OUT}/resume")
    done = is_done(steps, trainer.state.max_steps)
    seen = min(len(picked), steps * prompts_per_step(NUM_GEN, int(os.environ.get("WORLD_SIZE", 1)), 2, NUM_GEN))
    st = {"step": steps, "max_steps": trainer.state.max_steps, "seen": seen, "of": len(picked), "done": done, "stage": 3}
    json.dump(st, open(f"{OUT}/resume/state.json", "w")); json.dump(st, open(f"{OUT}/progress.json", "w"))
    if not done: say(f"NOT DONE: {steps} of {trainer.state.max_steps} steps; next session: tools/train/stage3_resume.sh")
    end = score(ev, "after GRPO")
    z2c = {"n": z_info["n"], "sig": z_info["sig"], "start": start_z, "trained": score(ev_z, "after GRPO z2c")} if ev_z else None
    base = json.loads(__import__("gzip").decompress(__import__("base64").b64decode(BASE))) if BASE else start
    json.dump({"base": base, "start": start, "trained": end, "curve": curve, "steps": steps, "prompts": len(picked),
               "lr": LR, "schedule": "cosine, 5 % warmup", "num_generations": NUM_GEN, "z2c": z2c}, open(f"{OUT}/eval.json", "w"), indent=1)
    say("done: start", start["exact"], "-> after", end["exact"], "of", len(ev), "| reward", f"{start['reward']:.3f} -> {end['reward']:.3f}")

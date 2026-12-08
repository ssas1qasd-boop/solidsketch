#!/usr/bin/env python3
"""Review 2026-12-06, stage 3 fixes, no GPU: grpo.py's helpers (done only when every step ran, prompts per step,
newest checkpoint), its settings (completions as long as the eval's answers, checkpoints on, pinned packages) and
stage3_ckpt.py / stage3.sh's resume wiring. Run: python3 tools/train/tests/test_grpo_kernel.py"""
import ast, glob, json, os, re, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
src = open(os.path.join(TR, "kernel", "grpo.py"), encoding="utf-8").read()
tree = ast.parse(src)
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)

# the pure helpers, taken out of the kernel without running it (it needs torch and a GPU)
ns = {"glob": glob, "os": os}
for node in tree.body:
    if isinstance(node, ast.FunctionDef) and node.name in ("prompts_per_step", "is_done", "latest_checkpoint", "reward_line", "zero_std_streak"):
        exec(compile(ast.Module([node], []), "grpo.py", "exec"), ns)
    if isinstance(node, ast.Assign) and any(getattr(t, "id", "") in ("PINS",) for t in node.targets):
        exec(compile(ast.Module([node], []), "grpo.py", "exec"), ns)
check("is_done: time-limited run is not done", not ns["is_done"](120, 300))
check("is_done: every step ran = done", ns["is_done"](300, 300))
check("is_done: no step planned = not done", not ns["is_done"](0, 0))
check("prompts per step: 4 completions/device, 2 GPUs, accum 2, groups of 4 = 4", ns["prompts_per_step"](4, 2, 2, 4) == 4)

d = tempfile.mkdtemp()
for k, full in ((20, True), (40, True), (60, False)):
    c = os.path.join(d, "grpo", f"checkpoint-{k}"); os.makedirs(c)
    if full:
        open(os.path.join(c, "trainer_state.json"), "w").write("{}"); open(os.path.join(c, "adapter_model.safetensors"), "w").write("x")
check("latest_checkpoint skips a half-written one", ns["latest_checkpoint"](d).endswith("checkpoint-40"))
flat = tempfile.mkdtemp(); open(os.path.join(flat, "trainer_state.json"), "w").write("{}")
check("latest_checkpoint takes a flat checkpoint dataset", ns["latest_checkpoint"](flat) == flat)
check("latest_checkpoint: nothing = None", ns["latest_checkpoint"](tempfile.mkdtemp()) is None)
r = subprocess.run([sys.executable, os.path.join(TR, "stage3_ckpt.py"), d], capture_output=True, text=True)
check("stage3_ckpt.py prints the newest complete checkpoint", r.returncode == 0 and r.stdout.strip().endswith("checkpoint-40"))
check("stage3_ckpt.py exit 1 when none", subprocess.run([sys.executable, os.path.join(TR, "stage3_ckpt.py"), tempfile.mkdtemp()], capture_output=True).returncode == 1)

# settings
check("MAX_NEW = EVAL_MAX_NEW = 256 (completions as long as the eval's answers)",
      re.search(r"^EVAL_MAX_NEW = 256\b", src, re.M) and "MAX_NEW = EVAL_MAX_NEW" in src and "max_new_tokens=256" not in src)
check("checkpoints on (save_strategy steps)", 'save_strategy="steps"' in src and 'save_strategy="no"' not in src)
check("resume passes the checkpoint to train()", "trainer.train(resume_from_checkpoint=ck)" in src)
check("done is not `steps > 0`", "done = steps > 0" not in src and "is_done(steps, trainer.state.max_steps)" in src)
check("every package pinned (no pip -U)", all("==" in p for p in ns.get("PINS", [])) and len(ns.get("PINS", [])) >= 5
      and '"-U"' not in src.split("PINS =")[1].split("\n")[1])
check("RESUME_DS placeholder once", src.count('\nRESUME_DS = ""') == 1)

# stage3.sh fills RESUME_DS and attaches the checkpoint dataset (its embedding step, run here on a copy)
s3 = open(os.path.join(TR, "stage3.sh"), encoding="utf-8").read()
emb = s3.split("<<'EOF'\n", 1)[1].split("\nEOF", 1)[0]
out = os.path.join(tempfile.mkdtemp(), "grpo.py")
r = subprocess.run([sys.executable, "-", os.path.join(TR, "kernel", "grpo.py"), os.path.join(TR, "grpo", "rewards.py"), out, "full", "solidsketch-lora-g-ckpt"],
                   input=emb, capture_output=True, text=True)
k = open(out).read() if r.returncode == 0 else ""
check("stage3.sh embedding sets RESUME_DS and the rewards", 'RESUME_DS = "solidsketch-lora-g-ckpt"' in k and "def r_match" in k)
check("embedded kernel compiles", r.returncode == 0 and subprocess.run([sys.executable, "-m", "py_compile", out]).returncode == 0)
check("stage3.sh attaches the checkpoint dataset", '$XS]' in s3 and 'XS=",\\"$U/$CK\\""' in s3)

# review 2026-12-08 proposal 1: log-only reward diagnostics (TRL's own per-log metrics), no change to the training math
logs = {"reward": 2.1, "reward_std": 0.4, "frac_reward_zero_std": 0.25, "completions/mean_length": 40.0, "loss": 0.1, "learning_rate": 5e-5}
rl = ns["reward_line"](7, logs)
check("reward_line keeps step + reward mean/std + zero-std fraction + length", rl == {"step": 7, "reward": 2.1, "reward_std": 0.4, "frac_reward_zero_std": 0.25, "completions/mean_length": 40.0})
check("reward_line is None for a log without reward keys (e.g. the final summary)", ns["reward_line"](7, {"train_runtime": 3.0}) is None)
check("streak grows while every group ties (fraction 1.0)", ns["zero_std_streak"](2, {"frac_reward_zero_std": 1.0}) == 3)
check("streak resets when any group differs", ns["zero_std_streak"](2, {"frac_reward_zero_std": 0.75}) == 0)
check("streak unchanged for a log without the key", ns["zero_std_streak"](2, {"loss": 1}) == 2)
check("kernel logs every step (logging_steps=1) so the reward curve is per step", re.search(r"logging_steps=1\b", src) is not None)
check("kernel registers the reward logger and writes reward_log.jsonl", "RewardLog()" in src and "reward_log.jsonl" in src)
check("training math untouched: beta, LR, generations, temperature", all(x in src for x in ("beta=0.0", "learning_rate=LR", "num_generations=NUM_GEN", "temperature=1.0")))
print(f"grpo kernel: {ok}/{n}"); sys.exit(0 if ok == n else 1)

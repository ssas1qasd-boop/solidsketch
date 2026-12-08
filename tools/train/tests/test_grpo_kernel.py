#!/usr/bin/env python3
"""Review 2026-12-06, stage 3 fixes, no GPU: grpo.py's helpers (done only when every step ran, prompts per step,
newest checkpoint), its settings (completions as long as the eval's answers, checkpoints on, pinned packages) and
stage3_ckpt.py / stage3.sh's resume wiring. Run: python3 tools/train/tests/test_grpo_kernel.py"""
import ast, glob, json, os, re, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); TR = os.path.join(HERE, "..")
src = open(os.path.join(TR, "kernel", "grpo.py"), encoding="utf-8").read()
HARD_MAX_TOK_OK = True  # 120 < 128: room for the closing brace / EOS
tree = ast.parse(src)
ok = n = 0
def check(name, cond):
    global ok, n
    n += 1; ok += bool(cond); print(("ok  " if cond else "FAIL"), name)

# the pure helpers, taken out of the kernel without running it (it needs torch and a GPU)
ns = {"glob": glob, "os": os}
for node in tree.body:
    if isinstance(node, ast.FunctionDef) and node.name in ("prompts_per_step", "is_done", "latest_checkpoint"):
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
check("eval answers 256 tokens; GRPO completions 256 in smoke, 128 in full (owner ~16:30 UTC)",
      re.search(r"^EVAL_MAX_NEW = 256\b", src, re.M) and "MAX_NEW = FULL_MAX_NEW if MODE == \"full\" else EVAL_MAX_NEW" in src
      and re.search(r"^FULL_MAX_NEW = 128; FULL_TEMP = 1\.2; HARD_MAX_TOK = 120", src, re.M) and "max_new_tokens=256" not in src)
check("temperature: 1.2 full, 1.0 smoke, passed to GRPOConfig", "TEMP = FULL_TEMP if MODE == \"full\" else 1.0" in src and "temperature=TEMP" in src)
check("full = 300 hard prompts matched by HARD_IDS (picked + leak-gated on CI), STOP if any is missing", "PROMPTS=300" in src
      and "row_id(full_prompt(r), answer_text(r))" in src and "len(picked) != len(want_ids)" in src and HARD_MAX_TOK_OK)
check("pool leaves out every eval row, not only the 150 scored", "full_prompt(r) not in held_all" in src)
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
kfj = os.path.join(tempfile.mkdtemp(), "hard_ids.json"); json.dump(["ab" * 32, "cd" * 32], open(kfj, "w"))
args = [sys.executable, "-", os.path.join(TR, "kernel", "grpo.py"), os.path.join(TR, "grpo", "rewards.py"), out, "full", "solidsketch-lora-g-ckpt"]
r0 = subprocess.run(args, input=emb, capture_output=True, text=True, env=dict(os.environ, SS_HARD_IDS="/nonexistent/hard_ids.json"))
check("full mode refuses without hard_ids.json (run train-stage3-hard first)", r0.returncode != 0 and "hard_ids.json" in r0.stdout + r0.stderr)
r = subprocess.run(args, input=emb, capture_output=True, text=True, env=dict(os.environ, SS_HARD_IDS=kfj))
k = open(out).read() if r.returncode == 0 else ""
check("stage3.sh embedding sets RESUME_DS and the rewards", 'RESUME_DS = "solidsketch-lora-g-ckpt"' in k and "def r_match" in k)
check("full kernel embeds hard.py and HARD_IDS", "def row_id(" in k and 'HARD_IDS = ["' + "ab" * 32 in k)
# step 7 run 47878833239 ERROR: hard.py inlined at module level, then grpo.py's own answer(msgs)/score() replaced
# hard.py's answer(r)/score(r, kf): stats(picked, ...) called the generator with a row ("got 'messages'").
import ast as _ast
_defs = [n.name for n in _ast.parse(k or "x=1").body if isinstance(n, (_ast.FunctionDef, _ast.AsyncFunctionDef))]
_dup = sorted({d for d in _defs if _defs.count(d) > 1})
check("full kernel: no top-level function defined twice (hard.py kept in its own namespace) " + str(_dup), k and not _dup)
check("full kernel calls hard.stats / hard.row_id (namespaced)", "hard.stats(picked" in k and "hard.row_id(full_prompt(r)" in k)
check("embedded kernel compiles", r.returncode == 0 and subprocess.run([sys.executable, "-m", "py_compile", out]).returncode == 0)
check("stage3.sh attaches the checkpoint dataset", '$XS]' in s3 and 'XS=",\\"$U/$CK\\""' in s3)
# smoke 47633212624 (09:33 UTC): CUDA OOM on both T4s ("Tried to allocate 4.51 GiB", 3.7 GiB free): the logits of
# 4 completions x ~1,150 tokens x 262k vocab in fp32. One completion per device, more accumulation, same 4 prompts/step.
m = re.search(r"^PER_DEV = (\d+); ACCUM = (\d+)", src, re.M)
pd, ac = (int(m.group(1)), int(m.group(2))) if m else (0, 0)
check("OOM fix: one completion per device", pd == 1)
check("still 4 prompts per optimizer step (one process since the 2026-12-07 model split)", pd and ns["prompts_per_step"](pd, 1, ac, 4) == 4)
check("TRL generation batch (per_device x 1 x accum) holds whole groups of 4", pd and (pd * 1 * ac) % 4 == 0)
check("OOM fix: GRPOConfig uses PER_DEV / ACCUM", "per_device_train_batch_size=PER_DEV, gradient_accumulation_steps=ACCUM" in src)
check("seen-prompts count uses PER_DEV / ACCUM, world 1", "prompts_per_step(PER_DEV, 1, ACCUM, NUM_GEN)" in src)
check("OOM fix: expandable_segments set before torch is imported",
      src.find("PYTORCH_CUDA_ALLOC_CONF") != -1 and src.find("PYTORCH_CUDA_ALLOC_CONF") < src.find("\nimport torch"))
# owner 2026-12-06 14:30 Cairo: smoke on one P100 (ACCEL), same code; one GPU still makes whole groups of 4
check("P100: stage3.sh machine_shape follows ACCEL", '"machine_shape":"${ACCEL:-NvidiaTeslaT4}"' in s3)
check("P100: stage3.sh push follows ACCEL", '--accelerator "${ACCEL:-NvidiaTeslaT4}"' in s3)
check("P100: one GPU, TRL generation batch holds whole groups of 4", pd and (pd * 1 * ac) % 4 == 0 and ns["prompts_per_step"](pd, 1, ac, 4) >= 1)
wf = open(os.path.join(TR, "..", "..", ".github", "workflows", "train.yml"), encoding="utf-8").read()
check("P100: train.yml has train-stage3-smoke-p100 with ACCEL=NvidiaTeslaP100",
      "train-stage3-smoke-p100" in wf and "ACCEL=NvidiaTeslaP100 bash tools/train/stage3.sh" in wf)
# smoke v3 (run 47649339754): Kaggle ran the retired-P100 push on T4 x2; both ranks OOM in DDP's _sync_params_and_buffers
# broadcasting a 4.51 GiB frozen tensor (the per-layer embeddings). Frozen weights/buffers are identical on every rank
# (same checkpoint), so DDP must skip them, set on the model before GRPOTrainer wraps it.
# Superseded by the owner 2026-12-07 option (a) below: no DDP at all (smoke try 3, 47710086305: OOM in attention, each
# rank held a whole model copy). One process, the model split over both T4s (device_map), bf16, gradient checkpointing.
check("split: no torchrun launch (one process)", "torch.distributed.run" not in src and "nproc_per_node" not in src)
check("split: no DDP wrapper code", "DistributedDataParallel" not in src and "_set_params_and_buffers_to_ignore_for_model" not in src)
check("split: device_map auto with a max_memory entry per GPU", 'device_map="auto"' in src and "max_memory=MAXMEM" in src
      and re.search(r"^MAXMEM = \{i: .*for i in range\(NGPU\)\}", src, re.M))
check("split: stops when a layer would sit on cpu/disk", "STOP: layers off the GPUs" in src)
check("split: Trainer sees model parallel (no DataParallel)", "is_parallelizable = True" in src and "model_parallel = True" in src)
i_gc = src.find("gradient_checkpointing_enable("); i_tr = src.find("trainer = GRPOTrainer(")
check("split: gradient checkpointing on (non-reentrant) before the trainer", 0 < i_gc < i_tr
      and 'gradient_checkpointing_kwargs={"use_reentrant": False}' in src)
check("split: same bf16 precision as stages 1/2", "torch_dtype=dt" in src and "torch.bfloat16 if torch.cuda.is_bf16_supported()" in src)
check("split: inputs go to the embedding's GPU", "DEV = first_device(" in src)
# owner 2026-12-06 ~21:25 UTC: cancel the queued P100 smoke v4 (the Kaggle CLI has no cancel: delete the smoke kernel,
# check it is gone, check no other GPU kernel runs), then push the same smoke explicitly on T4 x2. Never push if not gone.
cp = os.path.join(TR, "cancel_smoke.sh"); cs = open(cp, encoding="utf-8").read() if os.path.exists(cp) else ""
check("cancel: cancel_smoke.sh deletes only solidsketch-lora-g-smoke", 'kaggle kernels delete -y "$U/solidsketch-lora-g-smoke"' in cs and cs.count("kernels delete") == 1)
check("cancel: waits until the smoke kernel is gone, else exit 1", "gone" in cs and "exit 1" in cs)
# run 47706168980: delete worked, but Kaggle answers a missing kernel with "Cannot access kernel ... (Permission 'kernels.get'
# was denied)", not 404 (same text as the never-pushed lora-g): that text counts as gone.
check("cancel: 'Cannot access kernel' / kernels.get denied counts as gone", "Cannot access kernel" in cs and "kernels.get" in cs)
check("cancel: refuses when lora-g (full) or lora-z holds a GPU", "solidsketch-lora-g\"" in cs and "solidsketch-lora-z" in cs)
check("cancel: train.yml train-stage3-smoke-t4 = cancel_smoke.sh && ACCEL=NvidiaTeslaT4 stage3 smoke",
      "train-stage3-smoke-t4" in wf and "bash tools/train/cancel_smoke.sh \"$U\" && ACCEL=NvidiaTeslaT4 bash tools/train/stage3.sh \"$U\" smoke" in wf)
# smoke 47735614445 (T4 x2): TRL 1.19 chunked_logprob backward calls torch.addmm(bf16 -> out_dtype fp32), which needs
# compute capability >= 8.0 (T4 = 7.5). On such GPUs turn TRL's _MM_OUT_DTYPE off (it then upcasts to fp32 itself: same math).
ns2 = {}
for node in tree.body:
    if isinstance(node, ast.FunctionDef) and node.name == "needs_fp32_mm":
        exec(compile(ast.Module([node], []), "grpo.py", "exec"), ns2)
f = ns2.get("needs_fp32_mm")
check("fp32 mm: T4 (7,5) needs the fallback", f is not None and f((7, 5)))
check("fp32 mm: P100 (6,0) needs the fallback", f is not None and f((6, 0)))
check("fp32 mm: A100 (8,0) keeps TRL's fast path", f is not None and not f((8, 0)))
i_fb = src.find("_MM_OUT_DTYPE = False")
check("fp32 mm: chunked_logprob and chunked_divergence both patched before the trainer",
      0 < i_fb < i_tr and "chunked_logprob" in src[i_fb-400:i_fb+400] and "chunked_divergence" in src[i_fb-400:i_fb+400])
check("fp32 mm: decided from torch.cuda.get_device_capability over every GPU", "get_device_capability(" in src)
# smoke 47854609287 (T4 x2, 330 s/step): TIME_H 0.75 h minus a fixed 45 min margin stopped the smoke after step 1 of 6.
# Each mode's own margin must leave room for its 6-step smoke (4.5 min load + 6 x 5.5 min) and keep full's 45 min.
for node in ast.walk(tree):
    if isinstance(node, ast.Assign) and getattr(node.targets[0], "id", "") == "S":
        sm = eval(ast.unparse(node.value.value), {"dict": dict})
check("smoke: each mode has its own time margin", all("MARGIN_MIN" in m for m in sm.values()))
check("smoke: room for 6 steps at 330 s after a 4.5 min load", sm["smoke"]["TIME_H"] * 60 - sm["smoke"].get("MARGIN_MIN", 45) >= 4.5 + 6 * 5.5)
check("full: margin still 45 min, 6.3 h", sm["full"].get("MARGIN_MIN") == 45 and sm["full"]["TIME_H"] == 6.3)
check("time guard uses the mode's margin", 'S["MARGIN_MIN"] * 60' in src and "3600 - 45 * 60" not in src)
# step 7 try 2 (train-pull 47954200521): full OOM on GPU 0 in sdpa while TRL generated 16 completions in one batch
# (generation_batch_size defaults to PER_DEV * ACCUM = 16; hard prompts are longer than the smoke's): full generates 8 at a time
gm = re.search(r"^GEN_BATCH = (\d+) if MODE == \"full\" else None", src, re.M)
gb = int(gm.group(1)) if gm else 0
check("full: TRL generation batch 8 (2 whole groups of 4), smoke unchanged", gb == 8 and gb % 4 == 0)
check("generation batch divides ACCUM (no old-logps pass, same on-policy math)", gb and pd and ac % (gb // pd) == 0)
check("GRPOConfig gets generation_batch_size=GEN_BATCH", "generation_batch_size=GEN_BATCH" in src)
print(f"grpo kernel: {ok}/{n}"); sys.exit(0 if ok == n else 1)

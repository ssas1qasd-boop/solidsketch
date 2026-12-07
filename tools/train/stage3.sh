#!/usr/bin/env bash
# Owner 2026-12-05: stage 3 = learning by reward (GRPO, tools/train/kernel/grpo.py + tools/train/grpo/rewards.py) on top of
# stage 2 (kernel solidsketch-lora-z), with cosine + 5 % warmup and a validation curve. When stage 2 is done: its adapter
# becomes the private dataset solidsketch-lora-z-final and the private kernel solidsketch-lora-g is pushed on it (both T4s).
# Safe to run any time: nothing is pushed until stage 2 is done. Export after it: plan=train-export-grpo / train-npu-grpo.
# Usage: bash tools/train/stage3.sh <user> [full|smoke]       (plan=train-stage3 / train-stage3-smoke)
set -euo pipefail
cd "$(dirname "$0")/../.."
U=$1; MODE=${2:-full}; CK=${3:-}; F=solidsketch-lora-z; INIT=$F-final; KN=solidsketch-lora-g; [ "$MODE" = smoke ] && KN=$KN-smoke
# review 2026-12-06: a 3rd argument = the checkpoint dataset of the session before (tools/train/stage3_resume.sh)
python3 tools/train/tests/test_rewards.py > /dev/null || { echo "PROBLEM: the reward tests fail"; exit 1; }
st=$(kaggle kernels status "$U/$F" 2>&1 || true); echo "$st"
echo "$st" | grep -q 'has status "KernelWorkerStatus.COMPLETE' || { echo "stage 3 waits: stage 2 has not ended"; exit 0; }
O=build/kaggle/out-$F; rm -rf "${O:?}"; mkdir -p "$O"; kaggle kernels output "$U/$F" -p "$O" 2>&1 | tail -2
P=$(find "$O" -name progress.json | head -1); [ -n "$P" ] || { echo "PROBLEM: no progress.json in stage 2's output"; exit 1; }
python3 -c 'import json,sys; p=json.load(open(sys.argv[1])); print("stage 2:", p); sys.exit(0 if p["done"] else 1)' "$P" \
  || { echo "stage 3 waits: stage 2 is not done (plan=train-resume goes on with it)"; exit 0; }
R=$(dirname "$(find "$O" -path '*resume/state.json' | head -1)"); [ -f "$R/adapter_model.safetensors" ] || { echo "PROBLEM: no adapter in stage 2's output"; exit 1; }
A=build/kaggle/init-$F; rm -rf "${A:?}"; mkdir -p "$A"; cp "$R"/adapter_model.safetensors "$R"/adapter_config.json "$A"/
printf '{"title":"%s","id":"%s/%s","licenses":[{"name":"other"}]}\n' "$INIT" "$U" "$INIT" > "$A/dataset-metadata.json"
if kaggle datasets status "$U/$INIT" > /dev/null 2>&1; then kaggle datasets version -p "$A" -m "stage 3 $(git rev-parse --short HEAD)" -q 2>&1 | tail -2
else kaggle datasets create -p "$A" -q 2>&1 | tail -2; fi
sleep 60; for i in $(seq 1 40); do s=$(kaggle datasets status "$U/$INIT" 2>&1 || true); echo "$INIT: $s"; [ "$s" = ready ] && break; sleep 30; done
K=build/kaggle/kernel-$KN; rm -rf "${K:?}"; mkdir -p "$K"
python3 - tools/train/kernel/grpo.py tools/train/grpo/rewards.py "$K/grpo.py" "$MODE" "$CK" <<'EOF'
import sys
src, rw, out, mode, ck = sys.argv[1:6]
s = open(src, encoding="utf-8").read(); r = open(rw, encoding="utf-8").read()
assert s.count("# @@REWARDS@@") == 1 and s.count('\nMODE = "full"') == 1
assert s.count('\nRESUME_DS = ""') == 1
s = s.replace("# @@REWARDS@@  (stage3.sh puts tools/train/grpo/rewards.py here)", r).replace('\nMODE = "full"', f'\nMODE = "{mode}"')
s = s.replace('\nRESUME_DS = ""', f'\nRESUME_DS = "{ck}"')
# stage 5 setup B (owner 2026-12-07 ~12:20 UTC): the 4 role adapters after GRPO, full mode only
assert s.count("# @@S5ROLES@@") == 1
roles = open("tools/train/stage5/roles_phase.py", encoding="utf-8").read() if mode == "full" else ""
# owner 2026-12-07 ~16:30 UTC: full = the hard prompts picked + leak-gated by tools/train/stage3_hard.sh (hard_ids.json)
assert s.count("# @@HARD@@") == 1
hd = ""
if mode == "full":
    import json, os
    hf = os.environ.get("SS_HARD_IDS", "tools/train/grpo/hard_ids.json")
    if not os.path.exists(hf): raise SystemExit("PROBLEM: no tools/train/grpo/hard_ids.json (run plan=train-stage3-hard first)")
    # own namespace (step 7 run 47878833239: inlined at module level, grpo.py's answer()/score() replaced hard.py's)
    hsrc = open("tools/train/grpo/hard.py", encoding="utf-8").read()
    hd = ("import types as _types\nhard = _types.ModuleType(\"hard\")\nexec(compile(" + repr(hsrc) + ", \"hard.py\", \"exec\"), hard.__dict__)\n"
          + "HARD_IDS = " + json.dumps(json.load(open(hf))) + "\n")
s = s.replace("# @@HARD@@  (stage3.sh puts tools/train/grpo/hard.py + HARD_IDS from tools/train/grpo/hard_ids.json here, full mode)", hd)
s = s.replace("# @@S5ROLES@@  (stage3.sh puts tools/train/stage5/roles_phase.py here; smoke: nothing)", roles)
open(out, "w", encoding="utf-8").write(s)
EOF
python3 -m py_compile "$K/grpo.py"
[ -f tools/train/eval_base.json ] && python3 tools/train/embed_base.py tools/train/eval_base.json "$K/grpo.py"
XS=""; [ -z "$CK" ] || XS=",\"$U/$CK\""
[ "$MODE" = full ] && XS="$XS,\"$U/solidsketch-ai-train-s5w\""   # stage 5 role data (roles_phase.py)
cat > "$K/kernel-metadata.json" <<JSON
{"id":"$U/$KN","title":"$KN","code_file":"grpo.py","language":"python","kernel_type":"script",
 "is_private":true,"enable_gpu":true,"enable_internet":true,"machine_shape":"${ACCEL:-NvidiaTeslaT4}",
 "dataset_sources":["$U/solidsketch-ai-train-z2c","$U/solidsketch-ai-train-v2","$U/solidsketch-ai-train","$U/solidsketch-evalsets","$U/$INIT"$XS],
 "model_sources":["google/gemma-4/transformers/gemma-4-e2b-it/1"],"competition_sources":[],"kernel_sources":[]}
JSON
kaggle kernels push -p "$K" --accelerator "${ACCEL:-NvidiaTeslaT4}" 2>&1 | tail -3 | tee push.txt

#!/usr/bin/env bash
# plan=qairt-aihub-x-<key>-<step> (owner 2026-12-14 06:29 "اتفقنا لو ده نجح هنعمل اللي بيتدرب و عليه الل loura بنفس الطريقة"):
# the AI Hub path that passed on the Qualcomm device (run 49214124760), for a stage 5 model once its Kaggle kernel is complete.
#   key  worker|retry|judge|plan = base + stage 4 adapter (kernel solidsketch-lora-s4) + role LoRA (kernel solidsketch-s5w-stage4-e2b-<key>),
#        both merged (kernel_worker.py trains the role on base + stage 4 merged); main = stage 5 main adapter (kernel solidsketch-lora-s5,
#        continued from the stage 4 adapter, so it replaces it); s4 = base + stage 4 adapter only, the base of the APK with
#        4 switchable role LoRAs (owner 2026-12-16 07:04 "اختياري رقم ١"); lworker|lretry|ljudge|lplan = base + stage 4 merged with
#        that role LoRA attached as branches (H2_ATTACH=1), step h2l only: AI Hub ranges for the role's branch tensors
#   step h2l   float no-LoRA AR-128 graph + calibration (training rows) -> AI Hub quantize job (job id in artifact <plan>)
#        ar128 that job's ranges -> simulator compare + AR-128 DLC, AI Hub model saved to private Kaggle dataset solidsketch-h2l-aihub-<key>
#        ar1   same ranges -> AR-1 DLC          ctx  ctx bin + Genie Check 4 + bundle        qdc  Qualcomm device test of that bundle
# APK: plan apk-model-genie-<ctx run id>-qairt-aihub-x-<key>-ctx on ref genie-diag (unchanged).
set -uo pipefail
P=${PLAN:?}; X=${P#qairt-aihub-x-}; STEP=${X##*-}; KEY=${X%-*}; AX=qairt-aihub-x-$KEY; H=$(cd "$(dirname "$0")" && pwd)
case "$KEY" in
  worker|retry|judge|plan) export NPU_KERNELS="solidsketch-lora-s4 solidsketch-s5w-stage4-e2b-$KEY";;
  main) export NPU_KERNELS="solidsketch-lora-s5";;
  s4) export NPU_KERNELS="solidsketch-lora-s4";;
  s6) export NPU_KERNELS="solidsketch-lora-s6";;
  s6worker|s6retry|s6judge|s6plan) export NPU_KERNELS="solidsketch-lora-s6 $(awk -v r="${KEY#s6}" '$1 == r {print $2}' "$H/s6_roles.txt")";;   # stage 6 base + the role LoRA s6_roles.txt picks, merged: AI Hub ranges for lora4.sh L4_STAGE=6   # TEST ONLY (owner 2026-12-21, branch s6-export-test): base + the stage 6 best checkpoint (step 412), to find export problems early; no APK   # base + stage 4 only (attention + mlp merged): AI Hub ranges for the switchable-LoRA APK
  lworker|lretry|ljudge|lplan) export NPU_KERNELS="solidsketch-lora-s4 solidsketch-s5w-stage4-e2b-${KEY#l}" H2_ATTACH=1
         [ "$STEP" = h2l ] || { echo "PROBLEM: key $KEY only has step h2l (AI Hub ranges of the role LoRA branch graph)"; exit 1; };;   # option 1
  *) echo "PROBLEM: key '$KEY' must be worker, retry, judge, plan, main, s4, s6, s6<role> or lworker/lretry/ljudge/lplan"; exit 1;;
esac
echo "model $KEY: kernels $NPU_KERNELS, step $STEP"
job() { local R; R=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=$AX-h2l&per_page=1" -q '.artifacts[0].workflow_run.id')
  [ -n "$R" ] || { echo "PROBLEM: no $AX-h2l artifact (run step h2l first)" >&2; return 1; }
  gh run download "$R" -R "$GITHUB_REPOSITORY" -n "$AX-h2l" -D /mnt/q/axj >&2 || return 1
  grep -h "LoRA tensors\|merged adapter" $(find /mnt/q/axj -name graphs.log) >&2; head -1 "$(find /mnt/q/axj -name aihub_job.txt | head -1)"; }
case "$STEP" in
  h2l)   exec bash "$H/aihub-h2l.sh" "$@";;
  ar128|ar1) J=$(job) || exit 1; echo "AI Hub job $J"
         AQ_JOB=$J AQ_SEQ=${STEP#ar} AQ_SAVE=$([ "$STEP" = ar128 ] && echo 1 || echo 0) AQ_DS=solidsketch-h2l-aihub-$KEY exec bash "$H/aihub-qdq.sh" "$@";;
  ctx)   S2_NOLORA=1 S2_PHASE=ctx S2_AP=$AX exec bash "$H/npu-stage2.sh" "$@";;
  qdc)   R=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=$AX-ctx&per_page=1" -q '.artifacts[0].workflow_run.id')
         [ -n "$R" ] || { echo "PROBLEM: no $AX-ctx artifact"; exit 1; }; echo "ctx run: $R"
         QDC_TARGET=${QDC_TARGET:-sa1109433.sa.svc.cluster.local:5037} QDC_CTX_RUN=$R QDC_ART=$AX-ctx QDC_DIR=/data/local/tmp/ss_ax exec bash "$H/qdc.sh" "$@";;
  *) echo "PROBLEM: step '$STEP' must be h2l, ar128, ar1, ctx or qdc"; exit 1;;
esac

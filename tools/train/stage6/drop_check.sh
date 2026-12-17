#!/usr/bin/env bash
# Stage 6 step 0a (owner 2026-12-17, stage6-kaggle-training-plan.md 2-a): why the stage 5 main model fell (dev 269->257,
# Zero-to-CAD 76->67). No GPU: pulls eval.json + progress.json of kernels solidsketch-lora-s4 and solidsketch-lora-s5, the
# frozen dev set and both training sets, and compares them per question and per kind. Result in the job log between
# DROPCHECK-B64-BEGIN/END (gzip+base64 JSON) and as plain lines. Nothing of the token is printed.
set -uo pipefail
cd "$(dirname "$0")/../../.."
U=$1; W=build/s6-drop; mkdir -p "$W"
for KN in solidsketch-lora-s4 solidsketch-lora-s5; do
  echo "== $KN"; kaggle kernels status "$U/$KN" 2>&1 | tail -1
  mkdir -p "$W/$KN"; kaggle kernels output "$U/$KN" -p "$W/$KN" > /dev/null 2>&1 || true
  rm -rf "$W/$KN/resume" "$W/$KN/adapter"; ls "$W/$KN" | head
done
get() { mkdir -p "$W/$1"; kaggle datasets download "$U/$1" -f "$2" -p "$W/$1" -q > /dev/null 2>&1 || true
  [ -f "$W/$1/$2.zip" ] && (cd "$W/$1" && unzip -q -o "$2.zip" && rm "$2.zip"); [ -s "$W/$1/$2" ] || echo "PROBLEM: $1/$2 missing"; }
get solidsketch-evalsets dev.jsonl; get solidsketch-ai-train-s4 train.jsonl; get solidsketch-ai-train-s5 train.jsonl
for f in config.json mix-report.json manifest.json; do get solidsketch-ai-train-s5 "$f" 2>/dev/null; done
python3 tools/train/stage6/drop_check.py "$W" | tee s6-dropcheck.txt

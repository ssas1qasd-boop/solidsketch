#!/usr/bin/env bash
# Phase 10 check: the Kaggle token (KAGGLE_API_TOKEN, from the secret MON2) works, and which Gemma 4 E2B instances the
# account can use. Prints nothing of the token.
set -u
[ -n "${KAGGLE_API_TOKEN:-}" ] || { echo "PROBLEM: KAGGLE_API_TOKEN is empty (secret MON2 not passed)"; exit 1; }
echo "== kernels (mine)"; kaggle kernels list --mine --page-size 5 2>&1 | head -8
echo "== models: gemma"; kaggle models list --owner google --search gemma 2>&1 | head -20
for m in google/gemma-4 google/gemma-3n; do
  echo "== instances of $m"; kaggle models instances list "$m" 2>&1 | head -20 || true
done

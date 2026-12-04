#!/usr/bin/env bash
# Phase 10 check: the Kaggle token (KAGGLE_API_TOKEN, from the secret MON2) works, and which Gemma 4 E2B instances the
# account can use. Prints nothing of the token.
set -u
[ -n "${KAGGLE_API_TOKEN:-}" ] || { echo "PROBLEM: KAGGLE_API_TOKEN is empty (secret MON2 not passed)"; exit 1; }
echo "== kernels (mine)"; kaggle kernels list --mine --page-size 5 2>&1 | head -8
echo "== instances of google/gemma-4 (csv)"; kaggle models instances list google/gemma-4 --csv 2>&1 | cut -c1-160 | head -30

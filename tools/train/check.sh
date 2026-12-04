#!/usr/bin/env bash
# Phase 10 check: the Kaggle token (KAGGLE_API_TOKEN, from the secret MON2) works, and which Gemma 4 E2B instances the
# account can use. Prints nothing of the token.
set -u
[ -n "${KAGGLE_API_TOKEN:-}" ] || { echo "PROBLEM: KAGGLE_API_TOKEN is empty (secret MON2 not passed)"; exit 1; }
echo "== kernels (mine)"; kaggle kernels list --mine --page-size 5 2>&1 | head -8
echo "== instances of google/gemma-4 (csv)"; kaggle models instances list google/gemma-4 --csv 2>&1 | cut -c1-160 | head -30
echo "== account user name (not a secret: it is in every public Kaggle URL)"
python3 - <<'PY' 2>&1 | tail -3
from kaggle.api.kaggle_api_extended import KaggleApi
a = KaggleApi(); a.authenticate()
u = a.config_values.get("username") or a.get_config_value("username")
print("username:", u if u else "NONE (the token gives no user name)")
PY
echo "== gemma-4 E2B transformers instance"
for s in gemma-4-e2b-it gemma-4-e2b; do kaggle models instances versions list "google/gemma-4/transformers/$s" 2>&1 | head -3; done

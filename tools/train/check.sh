#!/usr/bin/env bash
# Phase 10 check: the Kaggle token (KAGGLE_API_TOKEN, from the secret MON2) works, and which Gemma 4 E2B instances the
# account can use. Prints nothing of the token.
set -u
[ -n "${KAGGLE_API_TOKEN:-}" ] || { echo "PROBLEM: KAGGLE_API_TOKEN is empty (secret MON2 not passed)"; exit 1; }
echo "== kernels (mine)"; kaggle kernels list --mine --page-size 5 2>&1 | head -8
echo "== instances of google/gemma-4 (framework/slug)"
python3 - <<'PY2' 2>&1 | tail -40
from kaggle.api.kaggle_api_extended import KaggleApi
a = KaggleApi(); a.authenticate()
m = a.model_get("google/gemma-4")
for i in (getattr(m, "instances", None) or []):
    print(getattr(i, "framework", "?"), getattr(i, "slug", None) or getattr(i, "instance_slug", "?"), getattr(i, "version_number", ""))
if not getattr(m, "instances", None): print("no instances field; attrs:", [x for x in dir(m) if not x.startswith("_")][:40])
PY2
echo "== account user name (not a secret: it is in every public Kaggle URL)"
python3 - <<'PY' 2>&1 | tail -3
from kaggle.api.kaggle_api_extended import KaggleApi
a = KaggleApi(); a.authenticate()
u = a.config_values.get("username") or a.get_config_value("username")
print("username:", u if u else "NONE (the token gives no user name)")
PY
echo "== weekly accelerator quota"
kaggle quota 2>&1 | tail -8

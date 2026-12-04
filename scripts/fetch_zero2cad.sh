#!/usr/bin/env bash
# Zero-to-CAD (Apache-2.0) for the AI data only: a venv with CadQuery (Apache-2.0; its OCP is LGPL, used on this host only,
# never in the APK), then tools/z2c/fetch_select.py into build/z2c (git-ignored, never committed). Safe to run again.
set -euo pipefail
cd "$(dirname "$0")/.."
V=build/z2c/venv; mkdir -p build/z2c logs
[ -x $V/bin/python ] || python3 -m venv $V
$V/bin/pip install -q cadquery fsspec aiohttp requests pyarrow > logs/z2c-pip.log 2>&1
$V/bin/python -I tools/z2c/fetch_select.py build/z2c "$@" 2>&1 | tee logs/z2c-select.log | tail -15

#!/usr/bin/env bash
# plan=qairt-ctx8k-ar128 (owner 2026-12-17 02:12 UTC speed question): same probe as ctx16k-ar1.sh at ctx 8192, AR-128, for the speed table
PROBE_CTX=8192 PROBE_SEQ=128 exec bash "$(dirname "$0")/ctx16k-ar1.sh" "$@"

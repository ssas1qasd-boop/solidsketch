#!/usr/bin/env bash
# plan=qairt-ctx16k-ar1-v8 (owner 2026-12-18 10:46 UTC "جرب ١٢ واعرف سبب فشل ١٦", no KV split): ctx 16384, AR-1, vtcm_mb=8 set explicitly, tests whether the VTCM setting changes the 16 MiB InputSlice failure
PROBE_CTX=16384 PROBE_SEQ=1 PROBE_VTCM=8 exec bash "$(dirname "$0")/ctx16k-ar1.sh" "$@"

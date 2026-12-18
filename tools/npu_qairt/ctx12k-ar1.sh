#!/usr/bin/env bash
# plan=qairt-ctx12k-ar1 (owner 2026-12-18 10:46 UTC "جرب ١٢ واعرف سبب فشل ١٦", no KV split): same probe at ctx 12288, AR-1, SDK default VTCM
PROBE_CTX=12288 PROBE_SEQ=1 exec bash "$(dirname "$0")/ctx16k-ar1.sh" "$@"

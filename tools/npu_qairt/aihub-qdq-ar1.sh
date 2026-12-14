#!/usr/bin/env bash
# plan=qairt-aihub-qdq-ar1: AI Hub ranges -> AR-1 DLC (same ranges as AR-128 so Genie Check 4 holds)
AQ_SEQ=1 exec bash "$(dirname "$0")/aihub-qdq.sh" "$@"

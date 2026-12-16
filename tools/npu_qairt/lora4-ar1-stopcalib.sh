#!/usr/bin/env bash
# diagnostic (AR-1 lost its runner at ~55 min twice, runs 49785821174 / 49800714729, no log): stop after step calib so the job log survives
L4_SEQ=1 L4_STOP=calib exec bash "$(dirname "$0")/lora4.sh" "$@"

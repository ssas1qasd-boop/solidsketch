#!/usr/bin/env bash
# plan=qairt-qdc-aihub-batch (owner 2026-12-14 09:16): the AI Hub bundle that passed, 10 more questions (qdc_batch.txt) on the QDC device
QDC_BATCH=qdc_batch.txt exec bash "$(dirname "$0")/qdc-aihub.sh" "$@"

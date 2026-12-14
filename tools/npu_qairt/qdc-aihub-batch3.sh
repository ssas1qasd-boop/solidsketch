#!/usr/bin/env bash
# plan=qairt-qdc-aihub-batch3 (owner 2026-12-14 10:12 "لحد ١٠٠ سؤال"): questions 21-100 (qdc_batch3.txt) on the same AI Hub bundle
QDC_BATCH=qdc_batch3.txt exec bash "$(dirname "$0")/qdc-aihub.sh" "$@"

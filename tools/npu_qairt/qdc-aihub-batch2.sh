#!/usr/bin/env bash
# plan=qairt-qdc-aihub-batch2 (owner 2026-12-14 09:39 "زود ١٠ أسئلة كمان"): 10 new questions (qdc_batch2.txt) on the same AI Hub bundle
QDC_BATCH=qdc_batch2.txt exec bash "$(dirname "$0")/qdc-aihub.sh" "$@"

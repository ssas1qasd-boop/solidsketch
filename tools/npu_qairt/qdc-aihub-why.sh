#!/usr/bin/env bash
# plan=qairt-qdc-aihub-why (owner 2026-12-14 10:53 "نصلحها"): the 24 failed + 5 control prompts with the app prompt + rules (fix1), + rules and examples (fix2), and the app-side normalised text (cm, Arabic digits, O for 0)
QDC_BATCH=qdc_why.txt exec bash "$(dirname "$0")/qdc-aihub.sh" "$@"

#!/usr/bin/env bash
# plan=qairt-qdc-aihub-batch4 (owner 2026-12-14 13:28 "جهز 100 سؤال غير ال 100 اللي فاتوا و اختبرهم"): 100 new questions on the same AI Hub bundle
QDC_BATCH=qdc_batch4.txt exec bash "$(dirname "$0")/qdc-aihub.sh" "$@"

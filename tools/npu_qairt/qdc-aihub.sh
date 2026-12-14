#!/usr/bin/env bash
# plan=qairt-qdc-aihub (owner 2026-12-14 03:10 "لو طلع سليم اختبره كوالكم"): qdc.sh on the latest qairt-aihub-qdq-ctx bundle (AI Hub ranges),
# its own device folder
R=${QDC_CTX_RUN:-$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-aihub-qdq-ctx&per_page=1" -q '.artifacts[0].workflow_run.id')}
echo "aihub ctx run: $R"; [ -n "$R" ] || { echo "PROBLEM: no qairt-aihub-qdq-ctx artifact"; exit 1; }
QDC_TARGET=${QDC_TARGET:-sa1110647.sa.svc.cluster.local:5037} QDC_CTX_RUN=$R QDC_ART=qairt-aihub-qdq-ctx QDC_DIR=/data/local/tmp/ss_aq exec bash "$(dirname "$0")/qdc.sh" "$@"

#!/usr/bin/env bash
# plan=qairt-qdc-h2l (path 2): qdc.sh (genie-t2t-run on the QDC SM8750: plain question + the app's exact prompt) on the latest
# qairt-npu-h2l-ctx bundle, in its own device folder so path 1's files on the device stay untouched
R=${QDC_CTX_RUN:-$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-npu-h2l-ctx&per_page=1" -q '.artifacts[0].workflow_run.id')}
echo "h2l ctx run: $R"; [ -n "$R" ] || { echo "PROBLEM: no qairt-npu-h2l-ctx artifact"; exit 1; }
QDC_TARGET=${QDC_TARGET:-sa1109433.sa.svc.cluster.local:5037} QDC_CTX_RUN=$R QDC_ART=qairt-npu-h2l-ctx QDC_DIR=/data/local/tmp/ss_h2l exec bash "$(dirname "$0")/qdc.sh" "$@"

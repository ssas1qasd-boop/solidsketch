#!/usr/bin/env bash
# plan=qairt-aihub-h2l-status: status of the AI Hub quantize job submitted by plan qairt-aihub-h2l (job id from its artifact).
H=$(cd "$(dirname "$0")" && pwd); O=${1:-out}; mkdir -p "$O"
A=$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-aihub-h2l&per_page=1" -q '.artifacts[0].workflow_run.id')
gh run download "$A" -R "$GITHUB_REPOSITORY" -n qairt-aihub-h2l -D /tmp/ahj > /dev/null || { echo "PROBLEM: no qairt-aihub-h2l artifact"; exit 1; }
AH_JOB=$(head -1 /tmp/ahj/aihub_job.txt) exec bash "$H/aihub-h2l.sh" "$O"

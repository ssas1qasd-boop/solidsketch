#!/usr/bin/env bash
# plan=qairt-genie-check (owner 2026-12-11 14:16 UTC "خلاص ابنيه"): gate before any phone link. Takes the newest
# qairt-npu-nolora-ctx artifact (or GC_RUN=<run id>) and
#   1) runs Genie's validateModel Check 4 on the ctx bin's graph I/O (the step that made GenieDialog_create return -1)
#   2) runs genie-t2t-run on x86 with the bundle's config (graph switching off: x86 has no memory-limit hint), so
#      GenieDialog_create runs the full NspEngine::load (initializeModel, validateModel, IO tensors, KV manager, rope)
#      and then a short generate.
# Every result goes to the job log. No secrets printed.
set -uo pipefail
S=$QAIRT_SDK; O=${1:-qairt-out}; mkdir -p "$O"; O=$(cd "$O" && pwd); H=$(cd "$(dirname "$0")" && pwd); B=/mnt/q/gc
export LD_LIBRARY_PATH="$S/lib/x86_64-linux-clang:${LD_LIBRARY_PATH:-}"
sec() { echo; echo "=================== GENIE CHECK $* ==================="; }

sec "1 newest ctx bundle"
R=${GC_RUN:-$(gh api "repos/$GITHUB_REPOSITORY/actions/artifacts?name=qairt-npu-nolora-ctx&per_page=1" -q '.artifacts[0].workflow_run.id')}
echo "run $R"; mkdir -p "$B"; gh run download "$R" -R "$GITHUB_REPOSITORY" -n qairt-npu-nolora-ctx -D "$B" 2>&1 | tail -3
C=$(find "$B" -name genie_config.json | head -1); G=$(dirname "$C"); CB=$(ls "$G"/*.serialized.bin | head -1)
echo "bundle dir: $G"; ls -l "$G"; sha256sum "$CB"

sec "2 Genie Check 4 on the ctx bin graph I/O"
"$S/bin/x86_64-linux-clang/qnn-context-binary-utility" --context_binary "$CB" --json_file "$O/ctx.json" > "$O/ctxu.txt" 2>&1 || tail -5 "$O/ctxu.txt"
python3 "$H/genie_io_check.py" check "$O/ctx.json"; echo "CHECK4 exit $?"

sec "3 genie-t2t-run on x86: GenieDialog_create + short generate"
python3 - "$C" "$G/genie_config_x86.json" <<'PY'
import json, sys
c = json.load(open(sys.argv[1])); d = c["dialog"]; d["max-num-tokens"] = 8
q = d["engine"]["backend"]["QnnHtp"]
# run 48817629456: the schema requires mmap-budget, so only graph switching changes (x86 has no memory-limit hint)
q["enable-graph-switching"] = False
json.dump(c, open(sys.argv[2], "w"), indent=1); print("x86 config: phone config with graph switching off, max-num-tokens 8")
PY
T=$(ls "$S"/bin/x86_64-linux-clang/genie-t2t-run* 2>/dev/null | head -1)
cd "$G"; timeout ${GC_TIMEOUT:-3600} "$T" -c genie_config_x86.json -p "<start_of_turn>user
hi<end_of_turn>
<start_of_turn>model
" > "$O/t2t.txt" 2>&1; RC=$?; cd - > /dev/null
echo "genie-t2t-run exit $RC (124 = still generating when the timeout hit, so create passed)"
grep -v "QnnDsp <V>\|FWL_MTSB" "$O/t2t.txt" | grep -i -E "error|fail|valid|quantiz|create|\[BEGIN\]|\[END\]|Model Init|destruct" | cut -c1-300 | head -80
echo "--- last 40 lines"; grep -v "QnnDsp <V>\|FWL_MTSB" "$O/t2t.txt" | tail -40 | cut -c1-300
sec "END"

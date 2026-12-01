#!/usr/bin/env bash
# K9 (owner 2026-12-01): the 50 Sky clips (HTML video left, emulator right) from one emulator run per plan.
# Usage: bash scripts/k9.sh <out dir> <plan>=<run id> ...   (e.g. k2=46600328108 lf=46602825736)
# Each run's artifact is downloaded once to <out>/runs/<plan>; clips go to <out>/<plan>-<name>.mp4 (scripts/sky_clips.py),
# one sheet per plan; <out>/k9-steps.md lists each video's step result (ok / fail) from the run's summary.
set -euo pipefail
OUT=$1; shift
ROOT=$(cd "$(dirname "$0")/.." && pwd)
mkdir -p "$OUT/runs"
declare -A RUN
for a in "$@"; do RUN[${a%%=*}]=${a#*=}; done
: > "$OUT/k9-rows"
for plan in "${!RUN[@]}"; do
  d="$OUT/runs/$plan"
  if [ ! -f "$d/.done" ]; then
    rm -rf "$d.part"; mkdir -p "$d.part"
    gh run download "${RUN[$plan]}" -D "$d.part" > /dev/null
    rm -rf "$d"; mv "$d.part" "$d"; echo "${RUN[$plan]} $(date -u +%FT%TZ)" > "$d/.done"
  fi
  e=$(dirname "$(find "$d" -name run.log | head -1)")
  specs=()
  while IFS='|' read -r p rx html name; do
    [ "$p" = "$plan" ] || continue
    specs+=("$rx|$html|$name")
    res=$( (grep -E "^\| [0-9]+ \| *${rx}" "$e/summary.md" || true) | head -1 | awk -F'|' '{gsub(/ /,"",$4); print $4}')
    echo "| ${html%.mp4} | $plan | $rx | ${res:-not found} |" >> "$OUT/k9-rows"
  done < <(grep -v '^#' "$ROOT/scripts/k9_clips.txt")
  [ ${#specs[@]} -gt 0 ] && python3 "$ROOT/scripts/sky_clips.py" "$e" "$OUT" "$plan" "${specs[@]}"
done
{ echo "| video | plan | step | result |"; echo "| --- | --- | --- | --- |"; sort "$OUT/k9-rows"; } > "$OUT/k9-steps.md"; rm -f "$OUT/k9-rows"
echo "K9 clips in $OUT"

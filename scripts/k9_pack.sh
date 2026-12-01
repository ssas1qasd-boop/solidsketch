#!/usr/bin/env bash
# K9 delivery (owner 2026-12-01): the 50 clips named by video (01_box.mp4 ... 50_face_select.mp4) in zips of at most 30 MB,
# and one contact sheet with a frame of each (the last second: the result, HTML left / emulator right).
# Usage: bash scripts/k9_pack.sh <k9 dir from scripts/k9.sh> <out dir>
set -euo pipefail
K9=$1; OUT=$2; ROOT=$(cd "$(dirname "$0")/.." && pwd)
mkdir -p "$OUT"; T=$(mktemp -d); mkdir -p "$T/clips" "$T/fr"
missing=()
while IFS='|' read -r plan rx html name; do
  src="$K9/$plan-$name.mp4"; base=${html%.mp4}
  if [ -f "$src" ]; then cp "$src" "$T/clips/$base.mp4"
    ffmpeg -nostdin -v error -y -sseof -0.6 -i "$src" -frames:v 1 -vf "scale=-2:300,drawtext=text='${base}':fontsize=22:fontcolor=white:box=1:boxcolor=black@0.7:x=4:y=h-30" "$T/fr/$base.png"
  else missing+=("$base"); ffmpeg -nostdin -v error -y -f lavfi -i color=c=0x333333:s=280x300 -frames:v 1 -vf "drawtext=text='${base} missing':fontsize=20:fontcolor=white:x=10:y=140" "$T/fr/$base.png"; fi
done < <(grep -v '^#' "$ROOT/scripts/k9_clips.txt")
# zips of at most 30 MB (clips added in order until the next would pass the limit)
n=1; sz=0; LIM=$((30*1000*1000)); rm -f "$OUT"/k9-clips-*.zip
for f in $(ls "$T/clips" | sort); do s=$(stat -c %s "$T/clips/$f")
  if [ $((sz + s)) -gt $LIM ] && [ $sz -gt 0 ]; then n=$((n+1)); sz=0; fi
  (cd "$T/clips" && zip -q -0 "$OUT/k9-clips-$n.zip" "$f"); sz=$((sz + s)); done
# the sheet: 5 per row, every tile the same size
args=(); for f in $(ls "$T/fr" | sort); do args+=(-i "$T/fr/$f"); done
N=$(ls "$T/fr" | wc -l); fc=""; lay=""
for i in $(seq 0 $((N-1))); do fc+="[$i]scale=380:300:force_original_aspect_ratio=decrease,pad=380:300:(ow-iw)/2:(oh-ih)/2:black[t$i];"; done
for i in $(seq 0 $((N-1))); do fc+="[t$i]"; c=$((i%5)); r=$((i/5)); lay+="$((c*380))_$((r*300))|"; done
ffmpeg -nostdin -v error -y "${args[@]}" -filter_complex "${fc}xstack=inputs=$N:layout=${lay%|}" "$OUT/k9-sheet.jpg"
ls -la "$OUT"; [ ${#missing[@]} -eq 0 ] || echo "MISSING: ${missing[*]}"
rm -rf "$T"

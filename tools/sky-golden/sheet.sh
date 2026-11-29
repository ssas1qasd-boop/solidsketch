#!/bin/bash
# sheet.sh video.mp4 out.jpg
d=$(ffprobe -v error -show_entries format=duration -of csv=p=0 $1)
args=""; for f in 0.2 0.45 0.7 0.97; do t=$(python3 -c "print($d*$f)"); ffmpeg -loglevel error -y -ss $t -i $1 -frames:v 1 -vf scale=260:-2 ${TMPDIR:-/tmp}/_sheet$f.jpg; done
ffmpeg -loglevel error -y -i ${TMPDIR:-/tmp}/_sheet0.2.jpg -i ${TMPDIR:-/tmp}/_sheet0.45.jpg -i ${TMPDIR:-/tmp}/_sheet0.7.jpg -i ${TMPDIR:-/tmp}/_sheet0.97.jpg -filter_complex hstack=4 $2

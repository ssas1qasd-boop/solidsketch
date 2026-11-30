#!/usr/bin/env python3
"""Side-by-side clips for a Sky delivery: the HTML video (left) beside the emulator recording of the same step (right).

Usage: python3 scripts/sky_clips.py <emulator-out dir> <out dir> <K label> "<step regex>|<html video>|<clip name>" ...
  <emulator-out dir>: the downloaded artifact of an emulator run (run.log, ss-rec-NN.mp4).
  <html video>: a file name in docs/sky/videos (e.g. 09_round.mp4).
The recording starts about 3 s before the run.log "plan:" line (checked on run 46439335115). A clip runs from 1 s before
the step's start line to 3 s after its result line (the screenshots after the step are in it). Writes <out>/<K>-<name>.mp4
and <out>/<K>-sheet.png (the last frame of every clip, to check by eye).
"""
import os, re, subprocess, sys, tempfile
from datetime import datetime

run, out, k = sys.argv[1], sys.argv[2], sys.argv[3]
specs = [a.split('|') for a in sys.argv[4:]]
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.makedirs(out, exist_ok=True)

def ts(line):
    m = re.match(r'\[(\d\d:\d\d:\d\d)\]', line)
    return datetime.strptime(m[1], '%H:%M:%S') if m else None

log = open(os.path.join(run, 'run.log')).read().splitlines()
t0 = next(ts(l) for l in log if ' plan: ' in l).timestamp() - 3

recs = sorted(f for f in os.listdir(run) if re.match(r'ss-rec-\d+\.mp4$', f))
all_mp4 = os.path.join(tempfile.mkdtemp(), 'all.mp4')
lst = all_mp4 + '.txt'
open(lst, 'w').write(''.join(f"file '{os.path.join(os.path.abspath(run), f)}'\n" for f in recs))
subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', lst, '-c', 'copy', all_mp4], check=True)

def secs(t): return t.timestamp() - t0

frames = []
for rx, html, name in specs:
    i = next(n for n, l in enumerate(log) if re.search(r'step \d+: .*' + rx, l))
    j = next(n for n in range(i + 1, len(log)) if '-> ' in log[n])
    a = max(0.0, secs(ts(log[i])) - 1); d = secs(ts(log[j])) + 3 - a
    clip = os.path.join(out, f'{k}-{name}.mp4')
    lab = name.replace("'", '')
    fc = (f"[0:v]scale=-2:1200,setsar=1,tpad=stop_mode=clone:stop_duration={d:.1f},trim=duration={d:.1f},"
          f"drawtext=text='HTML {html[:-4]}':fontsize=28:fontcolor=white:box=1:boxcolor=black@0.6:x=6:y=6[a];"
          f"[1:v]scale=-2:1200,setsar=1,drawtext=text='Emulator {k} - {lab}':fontsize=28:fontcolor=white:box=1:"
          f"boxcolor=black@0.6:x=6:y=6[b];[a][b]hstack=2,fps=30,format=yuv420p")
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', os.path.join(root, 'docs/sky/videos', html), '-ss', f'{a:.1f}',
                    '-t', f'{d:.1f}', '-i', all_mp4, '-filter_complex', fc, '-an', '-c:v', 'libx264', '-crf', '26',
                    '-preset', 'veryfast', clip], check=True)
    png = clip[:-4] + '.last.png'
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-sseof', '-0.5', '-i', clip, '-frames:v', '1', '-vf', 'scale=-2:360', png], check=True)
    frames.append(png)
    print(f'{clip}  {a:.0f}s +{d:.0f}s')

args = sum((['-i', f] for f in frames), [])
cols = 4
rows = [f'[{r}]' for r in range(len(frames))]
fc = ''.join(rows) + f'xstack=inputs={len(frames)}:layout=' + '|'.join(
    f'{"+".join(["w0"] * (n % cols)) or "0"}_{"+".join(["h0"] * (n // cols)) or "0"}' for n in range(len(frames))) if len(frames) > 1 else 'null'
subprocess.run(['ffmpeg', '-v', 'error', '-y', *args, '-filter_complex', fc, os.path.join(out, f'{k}-sheet.png')], check=True)
for f in frames: os.remove(f)

#!/usr/bin/env python3
"""Side-by-side clips for a Sky delivery: the HTML video (left) beside the emulator recording of the same step (right).

Usage: python3 scripts/sky_clips.py <emulator-out dir> <out dir> <K label> "<step regex or #number>|<html video or path>|<clip name>[|<html start s>]" ...
  <emulator-out dir>: the downloaded artifact of an emulator run (run.log, ss-rec-NN.mp4, rec-start.txt).
  <html video>: a file name in docs/sky/videos (e.g. 09_round.mp4).
Each recording piece's start comes from rec-start.txt ("<n> HH:MM:SS.fff", written by scripts/emulator_check.sh when it
starts screenrecord; run.log has the same host clock). Older runs without it: the first piece is taken to start 3 s before
the run.log "plan:" line (right for run 46439335115, 8 s off for run 46460866066). A clip runs from 1 s before the step's
start line to 1 s before the next step (the result drawn, the screenshots taken; at least 2 s after the result line).
Writes <out>/<K>-<name>.mp4 and <out>/<K>-sheet.png (the last frame of every clip, to check by eye).
Test: python3 -m unittest discover -s tests/tools
"""
import os, re, subprocess, sys

LAT = 0.5  # s from starting screenrecord until it records


def hms(s):
    h, m, x = s.split(':')
    return int(h) * 3600 + int(m) * 60 + float(x)


def ts(line):
    m = re.match(r'\[(\d\d:\d\d:\d\d)\]', line)
    return hms(m[1]) if m else None


def rec_starts(lines):
    """rec-start.txt lines -> the start of each piece (s of the day), in piece order."""
    out = []
    for l in lines:
        c = l.split()
        if len(c) >= 2:
            out.append((int(c[0]), hms(c[1])))
    return [t for _, t in sorted(out)]


def window(log, starts, rx):
    """(piece index, start s in that piece, duration s) of the first step whose label matches [rx]."""
    pat = r'step ' + rx[1:] + ': ' if rx.startswith('#') else r'step \d+: .*' + rx  # '#43' = step 43
    i = next(n for n, l in enumerate(log) if re.search(pat, l))
    j = next(n for n in range(i + 1, len(log)) if '-> ' in log[n])
    nxt = next((ts(log[n]) for n in range(j + 1, len(log)) if re.search(r'step \d+: ', log[n])), None)
    a = ts(log[i]) - 1
    b = max(ts(log[j]) + 2, nxt - 1 if nxt is not None else 0)  # 1 s before the next step (its letter is drawn at once)
    p = max(k for k in range(len(starts)) if k == 0 or starts[k] <= a)
    if p + 1 < len(starts) and starts[p + 1] < a + 2:  # the next piece starts within the first 2 s: the step is in it
        p += 1; a = max(a, starts[p])
    a0 = max(0.0, a - starts[p] - LAT)
    return p, a0, b - LAT - starts[p] - a0


def main(argv):
    run, out, k = argv[1], argv[2], argv[3]
    specs = [s.split('|') for s in argv[4:]]
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    os.makedirs(out, exist_ok=True)
    log = open(os.path.join(run, 'run.log')).read().splitlines()
    recs = sorted(f for f in os.listdir(run) if re.match(r'ss-rec-\d+\.mp4$', f))
    rs = os.path.join(run, 'rec-start.txt')
    if os.path.exists(rs):
        starts = rec_starts(open(rs).read().splitlines())
    else:  # old runs: one start guessed, the pieces taken back to back
        t0 = next(ts(l) for l in log if ' plan: ' in l) - 3 + LAT
        starts = [t0]
        for f in recs[:-1]:
            d = float(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0',
                                      os.path.join(run, f)], capture_output=True, text=True).stdout)
            starts.append(starts[-1] + d)
    frames = []
    for sp in specs:
        rx, html, name = sp[:3]; hs = float(sp[3]) if len(sp) > 3 else 0.0
        p, a, d = window(log, starts, rx)
        clip = os.path.join(out, f'{k}-{name}.mp4')
        lab = name.replace("'", '')
        fc = (f"[0:v]scale='if(gt(a,1),900,-2)':'if(gt(a,1),-2,1200)',pad=iw:1200:0:(1200-ih)/2,setsar=1,tpad=stop_mode=clone:stop_duration={d:.1f},trim=duration={d:.1f},"
              f"drawtext=text='{"HTML" if "/" not in html else "Ref"} {os.path.basename(html)[:-4][-40:]}':fontsize=28:fontcolor=white:box=1:boxcolor=black@0.6:x=6:y=6[a];"
              f"[1:v]scale=-2:1200,setsar=1,tpad=stop_mode=clone:stop_duration={d:.1f},trim=duration={d:.1f},"
              f"drawtext=text='Emulator {k} - {lab}':fontsize=28:fontcolor=white:box=1:"
              f"boxcolor=black@0.6:x=6:y=6[b];[a][b]hstack=2,fps=30,format=yuv420p")
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-ss', f'{hs:.2f}', '-i', os.path.join(root, 'docs/sky/videos', html), '-ss', f'{a:.2f}',
                        '-t', f'{d:.2f}', '-i', os.path.join(run, recs[p]), '-filter_complex', fc, '-an', '-c:v', 'libx264',
                        '-crf', '26', '-preset', 'veryfast', clip], check=True)
        png = clip[:-4] + '.last.png'
        subprocess.run(['ffmpeg', '-v', 'error', '-y', '-sseof', '-0.5', '-i', clip, '-frames:v', '1', '-vf', 'scale=-2:360',
                        png], check=True)
        frames.append(png)
        print(f'{clip}  piece {p + 1} {a:.1f}s +{d:.1f}s')
    cols = 4
    args = sum((['-i', f] for f in frames), [])
    if len(frames) > 1:
        lay = '|'.join(f'{"+".join(["w0"] * (n % cols)) or "0"}_{"+".join(["h0"] * (n // cols)) or "0"}' for n in range(len(frames)))
        fc = ''.join(f'[{r}]' for r in range(len(frames))) + f'xstack=inputs={len(frames)}:layout={lay}'
    else:
        fc = 'null'
    subprocess.run(['ffmpeg', '-v', 'error', '-y', *args, '-filter_complex', fc, os.path.join(out, f'{k}-sheet.png')], check=True)
    for f in frames:
        os.remove(f)


if __name__ == '__main__':
    main(sys.argv)

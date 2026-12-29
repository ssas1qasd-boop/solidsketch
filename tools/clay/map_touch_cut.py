"""A part of the film by hand, cut: python3 map_touch_cut.py <run folder> <captions.json> <out.mp4> [crf]. The captions by the 'mark' lines at the film's own speed, chapters by step.
Each piece of the recording is made by itself, several at once, then all are joined."""
import sys, os, re, json, subprocess as sp
from concurrent.futures import ThreadPoolExecutor
from PIL import Image, ImageDraw, ImageFont
RUN, CAPS, OUT = sys.argv[1:4]; CRF = sys.argv[4] if len(sys.argv) > 4 else '28'; W = OUT + '.work'; os.makedirs(W, exist_ok=True); CAP = json.load(open(CAPS)); PLAIN = CAP.get('plain'); CAP = CAP['cap']; CRF = '17' if PLAIN and len(sys.argv) < 5 else CRF; Y, H = 250, 262
sec = lambda t: sum(float(x) * k for x, k in zip(t.split(':'), (3600, 60, 1)))
rec = {int(l.split()[0]): sec(l.split()[2]) for l in open(RUN + '/rec-start.md') if len(l.split()) > 2}
marks = [(sec(m[1]), m[2]) for m in (re.match(r'\d\d-\d\d (\S+) .*SSPLAY.*?: \d+/\d+ mark (\S+)', l) for l in open(RUN + '/play.md', errors='replace')) if m]
day = lambda t: t + 86400 if t < min(rec.values()) - 60 else t      # a run past midnight
rec = {k: day(t) if k > 1 else t for k, t in rec.items()}; marks = [(day(t), m) for t, m in marks]; t0, end = marks[0][0], marks[-1][0]; assert marks[-1][1] == 'stop'; marks = marks[:-1]
f = lambda z, b: ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans%s.ttf' % ('-Bold' if b else ''), z)
def cap(m):
    im = Image.new('RGB', (1080, H), (24, 30, 42)); d = ImageDraw.Draw(im)
    a, t, u = CAP[m]; rows = [(a, 33, False, '#b9c4d0'), (t, 50, True, '#ffffff')]; q = u.split(' '); wide = d.textlength(u, font=f(36, False), direction='rtl') if u else 0
    k = min(range(1, len(q)), key=lambda k: abs(d.textlength(' '.join(q[:k]), font=f(36, False), direction='rtl') - wide / 2)) if wide > 1030 else len(q)
    rows += [(' '.join(p), 36, False, '#ffc85a') for p in (q[:k], q[k:]) if p]
    for (t, z, b, c), y in zip(rows, (42, 116, 200) if len(rows) < 4 else (32, 92, 160, 216)):  # a long line goes on two
        while d.textlength(t, font=f(z, b), direction='rtl') > 1030: z -= 1
        if t: d.text((540, y), t, font=f(z, b), fill=c, anchor='mm', direction='rtl')
    im.save(f'{W}/{m}.png')
for _, m in marks: PLAIN or cap(m)   # plain: no captions, for pictures of the screen
keys = sorted(k for k in rec if os.path.exists(f'{RUN}/ss-rec-{k:02d}.mp4') and os.path.getsize(f'{RUN}/ss-rec-{k:02d}.mp4') > 1000)
gaps = [(k, q, round(rec[q] - rec[k], 1)) for k, q in zip(keys, keys[1:]) if rec[q] - rec[k] > 171]; print('pieces', len(keys), 'gaps', gaps)
todo = [(k, max(t0, rec[k]), min(end, rec[q] if q else end)) for k, q in zip(keys, keys[1:] + [None])]; todo = [x for x in todo if x[2] - x[1] > .1]
def one(x):
    k, a, b = x; now = [] if PLAIN else [j for j in range(len(marks)) if marks[j][0] < b and (marks[j + 1][0] if j + 1 < len(marks) else 1e9) > a]; args = ['-i', f'{RUN}/ss-rec-{k:02d}.mp4']; g = f'[0:v]fps=30,trim={a - rec[k]:.3f}:{b - rec[k]:.3f},setpts=PTS-STARTPTS,scale=1080:2400,setsar=1[v0];'
    for i, j in enumerate(now): args += ['-i', f'{W}/{marks[j][1]}.png']; e = marks[j + 1][0] - a if j + 1 < len(marks) else 9999; g += f"[v{i}][{i + 1}:v]overlay=0:{Y}:enable='gte(t,{marks[j][0] - a:.3f})*lt(t,{e:.3f})'[v{i + 1}];"
    # a piece that holds fewer frames than its time (a still screen) keeps its last one
    g += f'[v{len(now)}]tpad=stop_mode=clone:stop_duration={b - a:.3f},trim=0:{b - a:.3f},format=yuv420p[o]'
    sp.run(['ffmpeg', '-v', 'error', '-y', *args, '-filter_complex', g, '-map', '[o]', '-an', '-c:v', 'libx264', '-preset', 'veryfast', '-crf', CRF, '-g', '15' if PLAIN else '150', '-threads', '2', '-video_track_timescale', '15360', f'{W}/{k:03d}.mp4'], check=True)
with ThreadPoolExecutor(max(1, (os.cpu_count() or 2) // 2)) as ex: list(ex.map(one, todo))
open(W + '/l.txt', 'w').write(''.join(f"file '{os.path.abspath(W)}/{k:03d}.mp4'\n" for k, _, _ in todo))
ch, was = [], None
for t, m in marks:
    n = CAP[m][0]
    if n != was: ch.append((t - t0, n)); was = n
open(W + '/ch.txt', 'w').write(';FFMETADATA1\n' + ''.join(f'[CHAPTER]\nTIMEBASE=1/1000\nSTART={a * 1000:.0f}\nEND={b * 1000:.0f}\ntitle={x}\n' for (a, x), b in zip(ch, [c[0] for c in ch[1:]] + [end - t0])))
sp.run(['ffmpeg', '-v', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', W + '/l.txt', '-i', W + '/ch.txt', '-map', '0:v', '-map_metadata', '1', '-c', 'copy', '-movflags', '+faststart', OUT], check=True)
print(f'{end - t0:.1f} s, {os.path.getsize(OUT) / 1e6:.1f} MB, {len(marks)} captions, {len(ch)} chapters')

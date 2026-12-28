"""A clip of the new film from a clay-map run: python3 map_cut.py <run folder> <out.mp4> [captions.json]. The captions of map-film.json by the 'mark' lines; played at its own speed, with a chapter for each part."""
import sys, os, re, json, subprocess as sp
from PIL import Image, ImageDraw, ImageFont
RUN, OUT = sys.argv[1:3]; W = OUT + '.work'; os.makedirs(W, exist_ok=True); J = json.load(open(sys.argv[3] if len(sys.argv) > 3 else os.path.dirname(os.path.abspath(__file__)) + '/map-film.json'))
sec = lambda t: sum(float(x) * k for x, k in zip(t.split(':'), (3600, 60, 1)))
rec = {int(l.split()[0]): sec(l.split()[2]) for l in open(RUN + '/rec-start.md') if len(l.split()) > 2}
LINES = [(sec(m[1]), m[2]) for m in (re.match(r'\d\d-\d\d (\S+) .*SSPLAY.*?: \d+/\d+ (.*)', l) for l in open(RUN + '/play.md')) if m]
def lead(i):  # a drawing's caption comes with the flight to it, not after it (a line is logged when it is done)
    k = next((j for j in range(i, max(0, i - 4), -1) if LINES[j][1].startswith('fly ')), None); return LINES[k - 1][0] if k and re.fullmatch(r'mark (p\d+[af]|plan|front)', ' '.join(LINES[i][1].split()[:2])) else LINES[i][0]
marks = [(lead(i), l.split()[1]) for i, (t, l) in enumerate(LINES) if l.startswith('mark ')]; last = max(i for i, (t, l) in enumerate(LINES) if l.startswith('fly ')); marks.insert(-1, (LINES[last - 1][0], 'end')); end = marks[-1][0]; marks = marks[:-1]; t0 = marks[0][0]; Y, H = 250, 262
f = lambda z, b: ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans%s.ttf' % ('-Bold' if b else ''), z)
def cap(i, k):
    im = Image.new('RGBA', (1080, H), (24, 30, 42, 255)); d = ImageDraw.Draw(im)
    for t, z, b, y, c in ((J['step'], 33, False, 42, '#b9c4d0'), (J['cap'][k][0], 50, True, 116, '#ffffff'), (J['cap'][k][1], 36, False, 200, '#ffc85a')):
        while d.textlength(t, font=f(z, b), direction='rtl') > 1030: z -= 1
        if t: d.text((540, y), t, font=f(z, b), fill=c, anchor='mm', direction='rtl')
    im.save(f'{W}/{i}.png')
keys = sorted(k for k in rec if os.path.exists(f'{RUN}/ss-rec-{k:02d}.mp4')); args = []; g = ''; n = 0
for k, q in zip(keys, keys[1:] + [None]):
    a, b = max(t0, rec[k]), min(end, rec[q] if q else end)
    if b - a > .1: args += ['-i', f'{RUN}/ss-rec-{k:02d}.mp4']; g += f'[{n}:v]fps=30,trim={a - rec[k]:.3f}:{b - rec[k]:.3f},setpts=PTS-STARTPTS,scale=1080:2400,setsar=1[p{n}];'; n += 1
g += ''.join(f'[p{i}]' for i in range(n)) + f'concat=n={n}:v=1[v0];'
for j, (t, m) in enumerate(marks):
    cap(j, m); args += ['-i', f'{W}/{j}.png']; b = marks[j + 1][0] - t0 if j + 1 < len(marks) else 9999
    g += f"[v{j}][{n + j}:v]overlay=0:{Y}:enable='gte(t,{t - t0:.3f})*lt(t,{b:.3f})'[v{j + 1}];"
ch = [(t - t0, J['cap'][m][0]) for t, m in marks[:-1] if re.fullmatch(r'whole|divide|p\d+|end', m)]
open(W + '/ch.txt', 'w').write(';FFMETADATA1\n' + ''.join(f'[CHAPTER]\nTIMEBASE=1/1000\nSTART={a * 1000:.0f}\nEND={b * 1000:.0f}\ntitle={x}\n' for (a, x), b in zip(ch, [c[0] for c in ch[1:]] + [end - t0])))
args += ['-i', W + '/ch.txt']; g += f'[v{len(marks)}]format=yuv420p[o]'
sp.run(['ffmpeg', '-v', 'error', '-y', *args, '-filter_complex', g, '-map', '[o]', '-map_metadata', str(n + len(marks)), '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '23', '-movflags', '+faststart', OUT], check=True)
print(f'{end - t0:.1f} s', [(round(t - t0, 1), m) for t, m in marks])

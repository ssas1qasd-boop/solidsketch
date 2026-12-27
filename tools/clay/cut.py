"""The film from a clay-film run: python3 cut.py <run folder: ss-rec-*.mp4, play.md, rec-start.md> <work folder> <facts.json> [encode|join|pics]
encode: every recording to 30 frames a second, cut where the next one starts; join: the parts, each with its card, at step borders; pics: a picture and the time of every step."""
import sys, os, re, json, glob, subprocess as sp
from concurrent.futures import ThreadPoolExecutor
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__)); RUN, W, FACTS, DO = sys.argv[1:5]; os.makedirs(W, exist_ok=True)
S = json.load(open(HERE + '/steps.json')); F = json.load(open(FACTS)); SIZE = (1080, 2400)
sec = lambda t: sum(float(x) * k for x, k in zip(t.split(':'), (3600, 60, 1)))
rec = {int(l.split()[0]): sec(l.split()[2]) for l in open(RUN + '/rec-start.md') if len(l.split()) > 2}
say = []; end = 0
for l in open(RUN + '/play.md'):
    m = re.match(r'\d\d-\d\d (\S+) .*SSPLAY.*?: (\d+)/(\d+) (\S+)', l)
    if m: end = sec(m[1]); say += [end] if m[4] == 'say' else []
assert len(say) == len(S), (len(say), len(S))
keys = sorted(k for k in rec if os.path.exists(f'{RUN}/ss-rec-{k:02d}.mp4')); T0 = say[0]
keys = [k for k, n in zip(keys, keys[1:] + [None]) if (n is None or rec[n] > T0) and rec[k] < end + 3]
at = [t - rec[keys[0]] for t in say]; total = end + 2.5 - rec[keys[0]]  # seconds from the first recording used
length = {k: (rec[n] if n else end + 4) - rec[k] for k, n in zip(keys, keys[1:] + [None])}
ff = lambda *a: sp.run(['ffmpeg', '-v', 'error', '-y', *a], check=True)
def parts():
    """[first step, last step] of each part, at the borders facts.json names."""
    b = F['parts']; return [(p['from'], (b[i + 1]['from'] - 1) if i + 1 < len(b) else len(S), p) for i, p in enumerate(b)]
def lead(i): return max(0, at[i - 1] - (0.25 if i > 1 else 0.6))
def card(name, big, small, rows=(), pic=None, s=4.0):
    im = Image.new('RGB', SIZE, '#11151b'); d = ImageDraw.Draw(im)
    f = lambda z, b=False: ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans%s.ttf' % ('-Bold' if b else ''), z)
    y = 330
    if pic and os.path.exists(pic):
        p = Image.open(pic).convert('RGB'); p.thumbnail((920, 900)); im.paste(p, ((1080 - p.width) // 2, y)); y += p.height + 90
    else: y = 820 if not rows else 420
    def text(t, z, c, b=False):
        nonlocal y
        words = t.split(' '); line = ''; lines = []
        for w in words:
            if d.textlength((line + ' ' + w).strip(), font=f(z, b), direction='rtl') > 940: lines.append(line); line = w
            else: line = (line + ' ' + w).strip()
        for l in lines + [line]: d.text((540, y), l, font=f(z, b), fill=c, anchor='ma', direction='rtl' if re.search('[\u0600-\u06ff]', l) else 'ltr'); y += int(z * 1.55)
        y += z // 2
    text(big, 68, '#ffffff', True)
    for t in small: text(t, 38, '#b9c4d0')
    for a, b in rows:
        d.rounded_rectangle((60, y, 1020, y + 104), 22, fill='#1d232c')
        d.text((985, y + 52), a, font=f(33), fill='#dfe5ec', anchor='rm', direction='rtl'); d.text((95, y + 52), b, font=f(35, True), fill='#7fd1ff', anchor='lm', direction='rtl' if re.search('[\u0600-\u06ff]', b) else 'ltr'); y += 122
    im.save(f'{W}/{name}.png')
    ff('-loop', '1', '-t', str(s), '-i', f'{W}/{name}.png', '-vf', f'fade=in:0:10,fade=out:st={s - .35}:d=0.35,format=yuv420p', '-r', '30', *X264, f'{W}/{name}.mp4')
X264 = ['-c:v', 'libx264', '-preset', 'medium', '-crf', '23', '-profile:v', 'high', '-video_track_timescale', '30000', '-an']
if DO == 'encode':
    k = int(sys.argv[5]) if len(sys.argv) > 5 else None
    ff('-i', f'{RUN}/ss-rec-{k:02d}.mp4', '-vf', f'fps=30,tpad=stop_mode=clone:stop_duration=6,trim=duration={length[k]:.3f},scale=1080:2400,setsar=1,format=yuv420p', '-g', '30', *X264, f'{W}/r{k:02d}.mp4')
elif DO == 'list': print(*keys); print(round(total), 's', [round(a) for a in at][:5])
else:
    open(f'{W}/all.txt', 'w').write(''.join(f"file '{W}/r{k:02d}.mp4'\n" for k in keys))
    if not os.path.exists(f'{W}/all.mp4'): ff('-f', 'concat', '-safe', '0', '-i', f'{W}/all.txt', '-c', 'copy', f'{W}/all.mp4')
if DO == 'pics':
    os.makedirs(W + '/pics', exist_ok=True); P = parts()
    for a, b, p in P:
        t0 = lead(a) - (p['card'])
        for i in range(a, b + 1): m = at[i - 1] - t0; S[i - 1]['at'] = f'الجزء {P.index((a, b, p)) + 1}، ‎{int(m // 60)}:{int(m % 60):02d}‎'
    json.dump(S, open(W + '/steps.json', 'w'), ensure_ascii=False, indent=0)
    def one(i):
        t = (at[i] if i < len(S) else total - 1.5) - 0.7
        ff('-ss', f'{t:.2f}', '-i', f'{W}/all.mp4', '-frames:v', '1', f'{W}/pics/f{i:03d}.png')
        im = Image.open(f'{W}/pics/f{i:03d}.png').convert('RGB'); im.resize((540, 1200)).save(f'{W}/pics/full-{i:03d}.jpg', quality=82); os.remove(f'{W}/pics/f{i:03d}.png')
    with ThreadPoolExecutor(4) as e: list(e.map(one, range(1, len(S) + 1)))
if DO == 'join':
    P = parts(); j = int(sys.argv[5]) - 1; a, b, p = P[j]; last = j == len(P) - 1
    t0 = lead(a); t1 = lead(P[j + 1][0]) if not last else total
    card(f'c{j}', p['title'], p['lines'], pic=F.get('pic') if j == 0 else None, s=p['card'])
    ff('-ss', f'{t0:.3f}', '-t', f'{t1 - t0:.3f}', '-i', f'{W}/all.mp4', '-vf', 'fps=30,format=yuv420p', '-g', '60', *X264, f'{W}/b{j}.mp4')
    l = [f'c{j}', f'b{j}']
    if last: card('end', F['end']['title'], F['end']['lines'], F['end']['rows'], s=9); l.append('end')
    open(f'{W}/p{j}.txt', 'w').write(''.join(f"file '{W}/{x}.mp4'\n" for x in l))
    ff('-f', 'concat', '-safe', '0', '-i', f'{W}/p{j}.txt', '-c', 'copy', '-movflags', '+faststart', f'{W}/part-{j + 1}.mp4')
    print(j + 1, os.path.getsize(f'{W}/part-{j + 1}.mp4') // 1024, 'KB', round(t1 - t0), 's')

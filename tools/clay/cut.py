"""The film from a clay-film run: python3 cut.py <run folder: ss-rec-*.mp4, play.md, rec-start.md> <work folder> <facts.json> list | encode N | step N.. | pics | join N"""
import sys, os, re, json, glob, subprocess as sp
from concurrent.futures import ThreadPoolExecutor
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__)); RUN, W, FACTS, DO = sys.argv[1:5]; W = os.path.abspath(W); os.makedirs(W, exist_ok=True)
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
X264 = ['-c:v', 'libx264', '-preset', os.environ.get('PRESET', 'veryfast'), '-crf', os.environ.get('CRF', '26'), '-profile:v', 'high', '-video_track_timescale', '30000', '-an']
FILM = open(HERE + '/film.txt').read().split('\n'); NN = len([l for l in FILM if l])
def speed(i):
    """How much quicker step i (from 1) plays: a kind of step seen for the first time near its own pace, one seen before three times as quick."""
    a = FILM.index(next(l for l in FILM if l.startswith(f'say {i}/'))); pace = float(FILM[a + 1].split()[2])
    return F.get('speed', {}).get(str(i)) or (3 if pace > 2 else 1.5 if pace > 1 else 1.0 if i < 4 or i > len(S) - 3 else 1.25)
SP = [speed(i) for i in range(1, len(S) + 1)]
BAR = (250, 332)  # y, height: over the app's own caption, whose mixed lines read from the wrong side
def notes():
    """[(second of the film, step, what is being done)]"""
    out = []; k = 0
    for l in open(RUN + '/play.md'):
        m = re.match(r'\d\d-\d\d (\S+) .*SSPLAY.*?: (\d+)/\d+ (\S+)', l)
        w = m and F['say_at'].get(m[2])  # words for a view, by its line in film.txt
        if w: out.append((sec(m[1]) - rec[keys[0]], k, w)); continue
        if m and m[3] in ('say', 'note'):
            if m[3] == 'say': k += 1
            out.append((sec(m[1]) - rec[keys[0]], k, FILM[int(m[2]) - 1][5:] if m[3] == 'note' else ''))
    return out
def ass(i, a, b, v):
    t = lambda x: f'{int(x // 3600)}:{int(x // 60 % 60):02d}:{x % 60:05.2f}'; R = '\u200f'; s = S[i - 1]; o = []
    N = [n for n in NOTES if n[1] == i]; N = [(max(a, n[0]), n[2]) for n in N]
    for (x, w), y in zip(N, [n[0] for n in N[1:]] + [b]):
        if y > x: o.append(f"Dialogue: 1,{t((x - a) / v)},{t((y - a) / v)},T,,0,0,0,,{{\\pos(540,{BAR[0] + 14})}}{R}خطوة {i} من {len(S)} · {s['ar']}" + (f"\\N{{\\c&H7AD2FF&\\b0\\fs46}}{R}{w}" if w else '') + f"\\N{{\\c&HE6E2DF&\\b0\\fs35}}{R}{s['why']}\\N{{\\c&HB5AEA8&\\fs27}}{s['en']}" + (f"  ·  {v:g}x speed" if v > 1 else ''))
    return """[Script Info]
PlayResX: 1080
PlayResY: 2400
WrapStyle: 0
[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: T,DejaVu Sans,45,&H00FFFFFF,&H0,&H0,&H0,1,0,0,0,100,100,0,0,1,0,0,8,36,36,%d,-1
[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
""" % (BAR[0] + 14) + '\n'.join(o) + '\n'
NOTES = notes()
if DO == 'encode':  # every recording at 30 frames a second, cut where the next one starts
    k = int(sys.argv[5])
    ff('-i', f'{RUN}/ss-rec-{k:02d}.mp4', '-vf', f'fps=30,tpad=stop_mode=clone:stop_duration=6,trim=duration={length[k]:.3f},setsar=1,format=yuv420p', '-g', '30', '-c:v', 'libx264', '-preset', 'ultrafast', '-crf', '16', '-video_track_timescale', '30000', '-an', f'{W}/r{k:02d}.mp4')
elif DO == 'list': print(*keys); print(round(total), 's, played in', round(sum(((lead(i + 1) if i < len(S) else total) - lead(i)) / SP[i - 1] for i in range(1, len(S) + 1))), 's'); P = parts(); print([round(sum(((lead(i + 1) if i < len(S) else total) - lead(i)) / SP[i - 1] for i in range(a, b + 1))) for a, b, p in P])
elif DO == 'step':
    def one(i):
        a = lead(i); b = lead(i + 1) if i < len(S) else total; v = SP[i - 1]; n = f'{W}/s{i:03d}'
        if os.path.exists(n + '.mp4'): return
        open(n + '.ass', 'w').write(ass(i, a, b, v))
        src = []; o = 0.0; m = 0  # only the recordings this step is in, each from the second it is needed
        for k in keys:
            x, y = max(a, o), min(b, o + length[k])
            if y - x > .02: src += ['-ss', f'{x - o:.3f}', '-t', f'{y - x:.3f}', '-i', f'{W}/r{k:02d}.mp4']; m += 1
            o += length[k]
        ff(*src, '-filter_complex', ''.join(f'[{j}:v]setpts=PTS-STARTPTS[p{j}];' for j in range(m)) + ''.join(f'[p{j}]' for j in range(m)) + f'concat=n={m}:v=1,setpts=(PTS-STARTPTS)/{v},fps=30,drawbox=y={BAR[0]}:h={BAR[1]}:w=iw:color=0x1A1D24:t=fill,ass={n}.ass,format=yuv420p', '-g', '60', *X264, n + '.tmp.mp4'); os.rename(n + '.tmp.mp4', n + '.mp4')
    for i in map(int, sys.argv[5:]): one(i)
dur = lambda f: float(sp.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f], capture_output=True, text=True).stdout)
def close(i):
    """The finished opening from near, held after step i: close-N.png of a clay-close run in <work folder>/close."""
    f = f'{W}/close/close-{i}.png'; n = f'{W}/x{i:03d}'
    if not os.path.exists(f): return None
    if not os.path.exists(n + '.mp4'):
        R = '\u200f'; head = ass(i, 0, 0, 1)
        open(n + '.ass', 'w').write(head + f"Dialogue: 1,0:00:00.00,0:00:09.00,T,,0,0,0,,{{\\pos(540,{BAR[0] + 40})}}{R}خطوة {i} من {len(S)} · النتيجة من قريب\\N{{\\c&HE6E2DF&\\b0\\fs35}}{R}صورة من SolidSketch لنفس الملف بعد ما البناء خلص\\N{{\\c&HB5AEA8&\\fs27}}The result from near, in the finished file\n")
        ff('-loop', '1', '-t', '3', '-i', f, '-vf', f'fps=30,scale=1080:2400,setsar=1,drawbox=y={BAR[0]}:h={BAR[1]}:w=iw:color=0x1A1D24:t=fill,ass={n}.ass,format=yuv420p', '-g', '60', *X264, n + '.mp4')
    return n + '.mp4'
if DO == 'pics':  # the picture at each step's end, and where the step is in the film
    os.makedirs(W + '/pics', exist_ok=True)
    for j, (a, b, p) in enumerate(parts()):
        m = p['card']
        for i in range(a, b + 1): S[i - 1]['at'] = f'الجزء {j + 1}، الدقيقة \u200e{int(m // 60)}:{int(m % 60):02d}\u200e'; m += dur(f'{W}/s{i:03d}.mp4') + (dur(close(i)) if close(i) else 0)
    json.dump(S, open(W + '/steps.json', 'w'), ensure_ascii=False, indent=0)
    def shot(i):
        t = max(0, dur(f'{W}/s{i:03d}.mp4') - F.get('back', {}).get(str(i), 0.6)); f = f'{W}/pics/f{i:03d}.png'
        ff('-ss', f'{t:.2f}', '-i', f'{W}/s{i:03d}.mp4', '-frames:v', '1', f); im = Image.open(f).convert('RGB'); im.resize((540, 1200)).save(f'{W}/pics/full-{i:03d}.jpg', quality=84); os.remove(f)
    with ThreadPoolExecutor(4) as e: list(e.map(shot, range(1, len(S) + 1)))
if DO == 'join':
    P = parts(); j = int(sys.argv[5]) - 1; a, b, p = P[j]
    card(f'c{j}', p['title'], p['lines'], pic=F.get('pic') if j == 0 else None, s=p['card'])
    l = [f'c{j}'] + [x for i in range(a, b + 1) for x in [f's{i:03d}'] + ([f'x{i:03d}'] if close(i) else [])]
    if j == len(P) - 1: card('end', F['end']['title'], F['end']['lines'], F['end']['rows'], s=9); l.append('end')
    open(f'{W}/p{j}.txt', 'w').write(''.join(f"file '{W}/{x}.mp4'\n" for x in l))
    ff('-f', 'concat', '-safe', '0', '-i', f'{W}/p{j}.txt', '-c', 'copy', '-movflags', '+faststart', f'{W}/part-{j + 1}.mp4')
    print(j + 1, os.path.getsize(f'{W}/part-{j + 1}.mp4') >> 20, 'MB', round(dur(f'{W}/part-{j + 1}.mp4')), 's')

"""The touch clip from a clay-touch run: python3 touch_cut.py <run folder> <out.mp4>. Captions by the 'mark' lines; played at its own speed."""
import sys, os, re, glob, subprocess as sp
from PIL import Image, ImageDraw, ImageFont
RUN, OUT = sys.argv[1:3]; W = OUT + '.work'; os.makedirs(W, exist_ok=True)
sec = lambda t: sum(float(x) * k for x, k in zip(t.split(':'), (3600, 60, 1)))
rec = {int(l.split()[0]): sec(l.split()[2]) for l in open(RUN + '/rec-start.md') if len(l.split()) > 2}
LINES = [(sec(m[1]), m[2]) for m in (re.match(r'\d\d-\d\d (\S+) .*SSPLAY.*?: \d+/\d+ (.*)', l) for l in open(RUN + '/play.md')) if m]
CAP = {  # mark: (title, line under it)
 'start': ('الكرة الممدودة قبل خطوة 6، بشبكة نقطها', 'لحد هنا بأوامر مسجلة. من هنا كل حاجة لمس.'),
 'front': ('نبص من Front ونقرّب بصباعين', 'VIEW ثم Front، وبعدها تكبير بصباعين'),
 'all': ('Frame: نختار القطاع كله', '32 نقطة بقوا بالأصفر، والباقي أبيض'),
 'width': ('Size Y: نكتب عرض القطاع', 'More ثم Size Y ثم 168'),
 'middle': ('كتابة Z لنقطتين خط النص', 'Frame حواليهم، وبعدها Z ثم 1'),
 'top': ('السهم الأزرق: ننزّل النص العلوي', 'سحب السهم لحد ما الحافة تيجي على خط الرسمة'),
 'shoulder': ('السهم تاني: ننزّل الأكتاف لوحدها', 'اختيار 10 نقط بـ Frame وسحب السهم'),
 'bottom': ('السهم لفوق: النص السفلي', 'الحد هنا مستخبي ورا الزعنفة، فبيتظبط بالعين'),
 'edge': ('نبص من Top: السهم Y على الحافة', 'الناحية التانية بتتحرك معاها لوحدها'),
 'snap': ('Snap to Plan: الحافة على الخط بالظبط', 'نكتب 2 مم، والحافة تروح لأقرب خط'),
 'snapfront': ('Snap to Front: أعلى نقطة على الخط', 'لمسة على النقطة، وبعدها Snap to Front'),
 'one': ('نقطة واحدة: ننزّلها 7 مم على السهم Z', 'لمسة على النقطة، وسحب السهم الأزرق لوحده'),
 'two': ('نقطتين مع بعض: نرفعهم 7 مم', 'لمسة على كل نقطة، وسحبة واحدة للسهم Z'),
 'views': ('القطاع بعد التشكيل، نقطه بالأصفر', 'التموج حواليه لأن القطاعات اللي جنبه لسه مكانها'),
 'apply': ('Apply: التشكيل اتثبت على المجسم', '')}
t0 = next(t for t, l in LINES if l.startswith('touch on')); marks = [(t0, 'start')] + [(t, l.split()[1]) for t, l in LINES if l.startswith('mark ')]
end = next(t for t, l in LINES if l.startswith('touch off')) + 0.3
Y, H = 250, 210
def f(z, b): return ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans%s.ttf' % ('-Bold' if b else ''), z)
def cap(i, big, small):
    im = Image.new('RGBA', (1080, H), (17, 21, 27, 255)); d = ImageDraw.Draw(im)
    for t, z, b, y, c in ((big, 46, True, 62, '#ffffff'), (small, 36, False, 142, '#ffc861')):
        while d.textlength(t, font=f(z, b), direction='rtl') > 1030: z -= 1
        if t: d.text((540, y), t, font=f(z, b), fill=c, anchor='mm', direction='rtl')
    im.save(f'{W}/{i}.png')
keys = sorted(k for k in rec if os.path.exists(f'{RUN}/ss-rec-{k:02d}.mp4'))
parts = []
for k, n in zip(keys, keys[1:] + [None]):
    a, b = max(t0 - .2, rec[k]), min(end, rec[n] if n else end)
    if b - a > .2: parts.append((k, a - rec[k], b - rec[k]))
args = []; g = ''
for i, (k, a, b) in enumerate(parts):
    args += ['-i', f'{RUN}/ss-rec-{k:02d}.mp4']; g += f'[{i}:v]fps=30,trim={a:.3f}:{b:.3f},setpts=PTS-STARTPTS,scale=1080:2400,setsar=1[p{i}];'
g += ''.join(f'[p{i}]' for i in range(len(parts))) + f'concat=n={len(parts)}:v=1[v0];'
for j, (t, m) in enumerate(marks):
    cap(j, *CAP[m]); args += ['-i', f'{W}/{j}.png']
    a = max(0, t - t0 + .2 if j else 0); b = (marks[j + 1][0] - t0 + .2) if j + 1 < len(marks) else 9999
    g += f"[v{j}][{len(parts) + j}:v]overlay=0:{Y}:enable='gte(t,{a:.3f})*lt(t,{b:.3f})'[v{j + 1}];"
g += f'[v{len(marks)}]format=yuv420p[o]'
sp.run(['ffmpeg', '-v', 'error', '-y', *args, '-filter_complex', g, '-map', '[o]', '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '23', '-movflags', '+faststart', OUT], check=True)
print(f'{end - t0:.1f} s', [(round(t - t0, 1), m) for t, m in marks])

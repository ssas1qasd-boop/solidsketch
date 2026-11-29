import math, json, base64, os, subprocess, time
# Paths come from the environment so the scripts run anywhere:
#   SKY_HTML  path to solidsketch-sky.html   (default: reference/sky/solidsketch-sky.html)
#   SKY_OUT   folder for videos and dumps    (default: out/)
#   CHROME    Chrome/Chromium binary         (default: Playwright's own Chromium)
from playwright.sync_api import sync_playwright

W, H = 412, 860
OUT = os.environ.get('SKY_OUT', 'out')
HTML = os.path.abspath(os.environ.get('SKY_HTML', 'reference/sky/solidsketch-sky.html'))
WORK = os.environ.get('SKY_WORK', os.path.join(OUT, 'work'))
os.makedirs(WORK, exist_ok=True)
os.makedirs(OUT, exist_ok=True)

# handwritten glyphs, unit box (x right, y down), list of strokes
G = {
 'L': [[[0,0],[0,1],[.6,1]]],
 'C': [[[.8,.12],[.5,0],[.15,.15],[0,.5],[.15,.85],[.5,1],[.8,.88]]],
 'R': [[[0,1],[0,0],[.45,0],[.6,.12],[.6,.38],[.45,.5],[0,.5],[.6,1]]],
 'N': [[[0,1],[0,0],[.7,1],[.7,0]]],
 'S': [[[.6,.08],[.35,0],[.08,.1],[.08,.35],[.35,.5],[.6,.65],[.6,.9],[.35,1],[.05,.92]]],
 'O': [[[.5,0],[.15,.15],[0,.5],[.15,.85],[.5,1],[.85,.85],[1,.5],[.85,.15],[.5,0]]],
 'P': [[[0,1],[0,0],[.45,0],[.6,.12],[.6,.38],[.45,.5],[0,.5]]],
 'B': [[[0,1],[0,0],[.45,0],[.6,.12],[.6,.36],[.4,.5],[0,.5],[.5,.5],[.65,.64],[.65,.86],[.5,1],[0,1]]],
 'H': [[[0,0],[0,1]],[[.6,0],[.6,1]],[[0,.5],[.6,.5]]],
 'Z': [[[0,0],[.7,0],[0,1],[.7,1]]],
 'F': [[[0,0],[0,1]],[[0,0],[.6,0]],[[0,.45],[.45,.45]]],
 'T': [[[0,0],[.8,0]],[[.4,0],[.4,1]]],
 'U': [[[0,0],[0,.7],[.1,.92],[.3,1],[.5,.92],[.6,.7],[.6,0]]],
 'M': [[[0,1],[0,0],[.35,.6],[.7,0],[.7,1]]],
 'A': [[[0,1],[.35,0],[.7,1]],[[.15,.55],[.55,.55]]],
 'W': [[[0,0],[.2,1],[.4,.3],[.6,1],[.8,0]]],
 'Y': [[[0,0],[.35,.5],[.7,0],[.35,.5],[.35,1]]],
 'Q': [[[.5,0],[.15,.15],[0,.5],[.15,.85],[.5,1],[.85,.85],[1,.5],[.85,.15],[.5,0],[.65,.7],[1,1]]],
 'I': [[[0,0],[0,1]]],
 'V': [[[0,0],[.35,1],[.7,0]]],
 'D': [[[0,1],[0,0],[.4,.05],[.65,.3],[.65,.7],[.4,.95],[0,1]]],
 '6': [[[.6,0],[.3,.15],[.1,.45],[.05,.75],[.25,1],[.5,.95],[.6,.75],[.5,.55],[.25,.55],[.08,.7]]],
 '4': [[[.5,0],[0,.65],[.7,.65]],[[.5,.25],[.5,1]]],
 'G': [[[.8,.15],[.5,0],[.15,.15],[0,.5],[.15,.85],[.5,1],[.85,.85],[.85,.55],[.5,.55]]],
 'PL': [[[0,1],[0,0],[.45,0],[.6,.12],[.6,.38],[.45,.5],[0,.5]],[[.85,0],[.85,1],[1.3,1]]],
 'Ex': [[[.42,0],[0,0],[0,1],[.42,1]],[[0,.5],[.32,.5]],[[.62,.45],[1,1]],[[1,.45],[.62,1]]],
}

def dense(pts, step=5):
    out = [pts[0]]
    for a, b in zip(pts, pts[1:]):
        n = max(1, int(math.hypot(b[0]-a[0], b[1]-a[1]) / step))
        for k in range(1, n+1):
            t = k/n; out.append([a[0]+(b[0]-a[0])*t, a[1]+(b[1]-a[1])*t])
    return out

def glyph(k, x, y, s=80):
    return [dense([[x+s*p[0], y+s*p[1]] for p in st]) for st in G[k]]

JS = r"""
void (()=>{
 const st=document.createElement('style');st.textContent=`
 .fdot{position:fixed;width:38px;height:38px;margin:-19px 0 0 -19px;border-radius:50%;background:rgba(255,255,255,.28);
   border:2px solid rgba(255,255,255,.85);z-index:40;pointer-events:none;box-shadow:0 0 10px rgba(0,0,0,.5)}
 #cap{position:fixed;left:10px;right:10px;top:10px;z-index:41;pointer-events:none;background:rgba(10,12,16,.82);color:#fff;
   border-radius:12px;padding:9px 12px;font:600 15px system-ui;line-height:1.35;border:1px solid rgba(255,255,255,.12)}
 #cap b{display:block;font-size:19px;color:#ffb454;margin-bottom:2px}
 #cap:empty{display:none}`;document.head.appendChild(st);
 const cap=document.createElement('div');cap.id='cap';document.body.appendChild(cap);
 window.CAP=(t,s)=>{cap.innerHTML=t?('<b>'+t+'</b>'+(s||'')):'';};
 const dots={};
 window.EV=(cid,t,id,x,y)=>{
   if(t==='pointerdown'){const d=document.createElement('div');d.className='fdot';document.body.appendChild(d);dots[id]=d;}
   const d=dots[id];if(d){d.style.left=x+'px';d.style.top=y+'px';if(t==='pointerup'){d.remove();delete dots[id];}}
   document.getElementById(cid).dispatchEvent(new PointerEvent(t,{pointerId:id,pointerType:'touch',clientX:x,clientY:y,bubbles:true,button:0,isPrimary:false}));};
})()
"""

class Rec:
    def __init__(self):
        self.p = sync_playwright().start()
        self.b = self.p.chromium.launch(executable_path=os.environ.get('CHROME') or None,
            args=['--use-gl=swiftshader','--enable-webgl','--ignore-gpu-blocklist'])
        self.pg = self.b.new_page(viewport={'width':W,'height':H}, device_scale_factor=2, has_touch=True)
        self.errs = []
        self.pg.on('pageerror', lambda e: self.errs.append(str(e)))
        self.cdp = self.pg.context.new_cdp_session(self.pg)
        self.frames = None
        self.cdp.on('Page.screencastFrame', self._frame)
        self.load()
        self.ids = 100
        self.trace = [] if os.environ.get('SKY_TRACE') else None
        self.t0 = time.time()

    def load(self):
        self.pg.goto('file://' + HTML); self.pg.wait_for_timeout(500)
        self.pg.evaluate(JS)

    def _frame(self, ev):
        if self.frames is not None:
            self.frames.append((time.time(), ev['data']))
        try: self.cdp.send('Page.screencastFrameAck', {'sessionId': ev['sessionId']})
        except Exception: pass

    def nid(self):
        self.ids += 1; return self.ids

    # ---------- recording ----------
    def start(self, name):
        self.name = name; self.frames = []
        self.cdp.send('Page.startScreencast', {'format':'jpeg','quality':92,'maxWidth':W*2,'maxHeight':H*2,'everyNthFrame':1})
        self.wait(400)

    def stop(self):
        self.wait(1200)
        self.cdp.send('Page.stopScreencast')
        fr = self.frames; self.frames = None
        d = os.path.join(WORK, f'fr_{self.name}'); os.system(f'rm -rf {d}'); os.makedirs(d)
        lines = []
        for i, (t, data) in enumerate(fr):
            fn = f'{d}/{i:05d}.jpg'; open(fn, 'wb').write(base64.b64decode(data))
            dur = (fr[i+1][0] - t) if i+1 < len(fr) else 0.5
            lines.append(f"file '{fn}'\nduration {max(dur, 0.001):.4f}")
        lines.append(f"file '{d}/{len(fr)-1:05d}.jpg'")
        open(f'{d}/list.txt', 'w').write('\n'.join(lines))
        tmp = f'{OUT}/.{self.name}.tmp.mp4'
        r = subprocess.run(['ffmpeg','-y','-loglevel','error','-f','concat','-safe','0','-i',f'{d}/list.txt',
            '-vf','scale=720:-2:flags=lanczos,fps=30,format=yuv420p','-c:v','libx264','-crf','20','-preset','veryfast',
            '-movflags','+faststart', tmp])
        if r.returncode == 0: os.rename(tmp, f'{OUT}/{self.name}.mp4')
        print(self.name, len(fr), 'frames', 'errs', self.errs[-3:])

    # ---------- input ----------
    def wait(self, ms): self.pg.wait_for_timeout(ms)
    def E(self, c, t, i, x, y):
        self.pg.evaluate(f"EV('{c}','{t}',{i},{x:.1f},{y:.1f})")
        if self.trace is not None:  # M10 K1: SKY_TRACE=file.json keeps the pointer sequence for the native replay
            self.trace.append({'t': int((time.time() - self.t0) * 1000), 'type': t.replace('pointer', ''), 'id': i, 'x': round(x, 1), 'y': round(y, 1)})
    def cap(self, t, s=''): self.pg.evaluate(f"CAP({json.dumps(t)},{json.dumps(s)})")
    def down(self, c, x, y, i=None):
        i = i or self.nid(); self.E(c, 'pointerdown', i, x, y); return i
    def up(self, c, i, x=0, y=0): self.E(c, 'pointerup', i, x, y)
    def move(self, c, i, pts, dt=14):
        for q in pts: self.E(c, 'pointermove', i, *q); self.wait(dt)
    def drag(self, c, pts, dt=14, hold=0):
        i = self.down(c, *pts[0]); self.wait(60 + hold); self.move(c, i, pts[1:], dt); self.wait(60); self.up(c, i, *pts[-1]); return i

    def write(self, c, k, ax=70, ay=700, s=80, wx=None, wy=None, dt=12):
        """hold one finger still, write the letter beside it with another finger"""
        wx = ax + 50 if wx is None else wx; wy = ay - s/2 if wy is None else wy
        a = self.down(c, ax, ay); self.wait(500)
        for st in glyph(k, wx, wy, s):
            i = self.down(c, *st[0]); self.wait(30)
            self.move(c, i, st[1:], dt); self.up(c, i, *st[-1]); self.wait(140)
        self.wait(250); self.up(c, a, ax, ay); self.wait(900)

    def cv(self): return 'rc' if self.ev("document.getElementById('sceneSky').hidden") else 'c'
    def W(self, k, **kw): self.write(self.cv(), k, **kw)

    def key(self, k): self.pg.keyboard.press(k); self.wait(150)
    def ev(self, js): return self.pg.evaluate(js)

    def save_trace(self, path, **extra):
        json.dump({'w': W, 'h': H, 'events': self.trace, **extra}, open(path, 'w'))
        self.trace = []; self.t0 = time.time()

    def close(self):
        self.b.close(); self.p.stop()

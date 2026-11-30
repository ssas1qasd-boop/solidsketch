# M10 K7 golden (agent D): the HTML's own contact logic (settle, freeMove, the stuck slide, sendTo) driven step by step
# with world displacements, the main body and one copy taken as boxes (the prototype's model). The page is loaded with a
# small hook (window.__k7) that exposes those closures; nothing else changes. Writes tests/sky/golden/contact_35.json:
# for each step the displacement, the copy box and its contact face. Videos 35 (contact, slide, corners, top) and 36
# (under the bottom). The JVM test SkyContactTest replays the same steps on sky/SkyContact.kt (native axes: proto
# (x, y, z) -> native (x, -z, y), 1 unit = 10 mm) and compares within 0.1 mm.
import json, os, sys
SRC = os.path.abspath(os.environ.get('SKY_HTML', '../../reference/sky/solidsketch-sky.html'))
html = open(SRC, encoding='utf-8').read()
hook = ("window.__k7={settle,freeMove,sendTo,mainBox,copyBox,copies:()=>copies,msg:()=>contactMsg,"
        "add:c=>{copies.push(c);return copies.length-1;},"
        "slide:(i,d)=>{const cp=copies[i],k=cp.att.ax;d=d.slice();d[k]=0;cp.off=add(cp.off,d);settle(cp);return cp.att.ax!==k;}};\n")
assert html.count('window.__ss={faces:') == 1
work = os.environ.get('SKY_WORK', '/tmp/sky-golden-work'); os.makedirs(work, exist_ok=True)
hooked = os.path.join(work, 'sky_k7.html')
open(hooked, 'w', encoding='utf-8').write(html.replace('window.__ss={faces:', hook + 'window.__ss={faces:', 1))
os.environ['SKY_HTML'] = hooked
from lib import Rec
r = Rec(); S = r.ev
# the main body: a 2 x 1.6 x 3 box standing on the ground at the origin (like the video's tube), the copy 0.8 x 0.8 x 1
S("__ss.fromBox(2,1.6,3,[0,0,0])"); r.wait(600)
A = S("__k7.mainBox()")
cube = "(w,d,h)=>{const a=[0,0,0],b=[w,h,d],V=(i,j,k)=>[i?b[0]:a[0],j?b[1]:a[1],k?b[2]:a[2]];return[[V(0,0,0),V(1,0,0),V(1,1,0),V(0,1,0)],[V(0,0,1),V(1,0,1),V(1,1,1),V(0,1,1)]].map(q=>({q,m:q[0],n:[0,1,0]}));}"
i = S(f"__k7.add({{faces:({cube})(0.8,0.8,1),off:[3,0.4,-0.4],att:null,free:true}})")
steps = []
def rec(kind, d):
    if kind == 'free': S(f"__k7.freeMove(__k7.copies()[{i}],{json.dumps(d)})")
    elif kind == 'slide': S(f"__k7.slide({i},{json.dumps(d)})")
    elif kind == 'send': S(f"__k7.sendTo(__k7.copies()[{i}],{d[0]},{d[1]})"); r.wait(500)
    cp = S(f"(()=>{{const c=__k7.copies()[{i}];return{{off:c.off,att:c.att,B:__k7.copyBox(c),msg:__k7.msg()}}}})()")
    steps.append({'kind': kind, 'd': d, **cp}); print(kind, d, cp['att'], [round(v, 3) for v in cp['B']['a']], cp['msg'])
# 35: pushed back against the +X side, it sticks there (no passing through)
rec('free', [-2.5, 0, 0])
# up and down, along, on this side
for d in ([0, 0.9, 0], [0, -0.9, 0], [0, 0, 0.5], [0, 0, -1.0], [0, 0, 0.5]): rec('slide', d)
# round the corners: past +Z, then on the next sides past their corners, four times
for d in ([0, 0, 1.4], [-2.6, 0, 0], [0, 0, -2.2], [2.6, 0, 0]): rec('slide', d)
for d in ([0, 0.7, 0], [0, 0, 0.4]): rec('slide', d)
# rest on the top: lifted past the top end
rec('slide', [0, 3.6, 0])
# on the top: along, then past an edge onto that side (3 % drop)
rec('slide', [0.3, 0, 0.2]); rec('slide', [0, 0, 1.3])
# 36: down that side, past the bottom end: right under the body; move under it; past an edge back onto a side
rec('slide', [0, -1.8, 0]); rec('slide', [0, -3.0, 0])
rec('slide', [-0.6, 0, 0]); rec('slide', [0, 0, 0.5]); rec('slide', [0, 0, 1.6])
rec('slide', [0, 1.5, 0])
# a tap on a face sends it there (sendTo), then free again: pulled away and pushed in from the top
rec('send', [0, -1]); rec('send', [1, 1])
r.close()
out = {'source': 'solidsketch-sky.html settle / freeMove / stuck slide / sendTo (videos 35, 36)', 'A': A, 'B0': {'a': [0, 0, 0], 'b': [0.8, 1, 0.8]},
       'off0': [3, 0.4, -0.4], 'steps': steps}
json.dump(out, open(os.path.join(os.path.dirname(__file__), '../../tests/sky/golden/contact_35.json'), 'w'), indent=1)
print('steps', len(steps), 'errs', r.errs)

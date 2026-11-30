# M10 (owner 2026-11-30): Twist vs Follow path by the angle swept round the body's section. Dumps the screen geometry of
# video 04 (Twist: hold at 0.3, two circles r 75 round the top) and video 41 (Follow path: hold the copy, a long sine on
# the ground) from the HTML, for the JVM test SkyDxRuleTest. Output: tests/sky/golden/dx_rule.json
import json, math, os
from lib import *
from v_box_helpers import lerp
out = {}
# video 04 (g_twist.py)
r = Rec(); r.load(); r.key('b'); r.wait(900); r.ev("__ss.view(0.7,0.35,9)"); r.wait(200)
p = r.ev("__ss.P(0.3)"); top = r.ev("__ss.P(1)"); bot = r.ev("__ss.P(0)")
pts = [[top[0]+75*math.cos(2*math.pi*2*k/96), top[1]+75*math.sin(2*math.pi*2*k/96)] for k in range(97)]
out['twist04'] = {'axis': [bot[:2], top[:2]], 'hold': p[:2], 'stroke': pts}
r.close()
# video 41 (v_path.py up to the path stroke)
r = Rec(); C = 'c'; S = r.ev; r.load()
r.key('r'); r.drag('rc', lerp([150,500],[230,490],8), dt=10); r.key('e'); r.key('x'); r.drag('rc', lerp([330,700],[330,560],14), dt=10); r.wait(800)
r.ev("__ss.view(0.75,0.75,30)"); r.wait(300)
r.W('C', ax=50, ay=790)
m = S("__ss.boxScreen()"); r.drag(C, lerp(m, [m[0]-70, m[1]+50], 30), dt=24, hold=80); r.wait(500)
c = S("__ss.copyScreen(0)")
mb = S("__ss.boxScreen(1,-1)"); mt = S("__ss.boxScreen(1,1)"); mc = S("__ss.boxScreen()")
d = [c[0]-mc[0], c[1]-mc[1]]  # the copy is the same box moved: its axis is the main axis moved by the same screen offset
pts = [[60+k*10, 600-70*math.sin(k/5.0)] for k in range(30)]
out['path41'] = {'axis': [[mb[0]+d[0], mb[1]+d[1]], [mt[0]+d[0], mt[1]+d[1]]], 'hold': c[:2], 'stroke': pts}
r.close()
json.dump(out, open('tests/sky/golden/dx_rule.json', 'w'), indent=1)
print(json.dumps({k: {'axis': v['axis'], 'hold': v['hold'], 's0': v['stroke'][0]} for k, v in out.items()}))

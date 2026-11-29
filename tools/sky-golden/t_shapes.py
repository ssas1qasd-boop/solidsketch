import math, json
from lib import *
from v_box_helpers import lerp
r=Rec(); C='rc'
def tap(x,y,gap=420):
    i=r.down(C,x,y); r.wait(60); r.up(C,i,x,y); r.wait(gap)
# circle
r.W('O',ax=60,ay=770); print('mode', r.ev("document.getElementById('rst')&&document.getElementById('rst').textContent"))
r.drag(C, lerp([210,500],[275,500],15), dt=15); r.wait(200)
print('circle', r.ev("JSON.stringify(__rv.getState().prof.t)"), r.ev("__rv.getState().prof.p.length"))
r.pg.screenshot(path=os.path.join(WORK,'c1.jpg'),type='jpeg',quality=70)
r.W('Ex',ax=60,ay=770,s=70); r.drag(C, lerp([330,640],[330,470],20), dt=20); r.wait(1200)
print('scene box?', not r.ev("document.getElementById('sceneSky').hidden"), 'round', r.ev("__ss.getState().round"), 'secW', r.ev("__ss.getState().secW"))
r.pg.screenshot(path=os.path.join(WORK,'c2.jpg'),type='jpeg',quality=70)
# polyline (L-shape, concave) closed
r.W('N',ax=60,ay=770); r.W('P',ax=60,ay=770); r.W('L',ax=60,ay=770)
for q in [[140,470],[230,450],[290,490],[250,520],[210,500],[170,530]]: tap(*q)
print('pdraw', r.ev("__rv.getState().prof"))
tap(140,470); print('closed', r.ev("JSON.stringify(__rv.getState().prof&&[__rv.getState().prof.t,__rv.getState().prof.p.length])"))
r.pg.screenshot(path=os.path.join(WORK,'c3.jpg'),type='jpeg',quality=70)
r.W('Ex',ax=60,ay=770,s=70); r.drag(C, lerp([330,640],[330,520],20), dt=20); r.wait(800)
print('poly ext stays sketch', r.ev("document.getElementById('sceneSky').hidden"), r.ev("__rv.getState().ext"), 'faces', r.ev("__rv.faces().length"))
r.pg.screenshot(path=os.path.join(WORK,'c4.jpg'),type='jpeg',quality=70)
# open polyline
r.W('N',ax=60,ay=770); r.W('P',ax=60,ay=770); r.W('L',ax=60,ay=770)
for q in [[120,520],[200,470],[280,520]]: tap(*q)
tap(280,520,100); tap(280,520)
print('opens', len(r.ev("__rv.getState().opens")), 'polyMode off?', r.ev("document.getElementById('rst').textContent"))
# P alone -> STL after delay
with r.pg.expect_download(timeout=6000) as d:
    r.W('P',ax=60,ay=770); r.wait(2500)
print('download', d.value.suggested_filename)
# undo restores profile
r.ev("__undo.undo&&0"); print(r.errs)
r.close()

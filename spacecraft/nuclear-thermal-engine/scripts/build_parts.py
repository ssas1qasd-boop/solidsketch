"""Step 1. Builds every NEW part of model v2 and saves it in output/brep (skips parts that exist; give part numbers to rebuild them)."""
import sys
import multiprocessing; Pool=multiprocessing.get_context('spawn').Pool   # same behaviour on Windows and Linux
from parts import *
P={ 'NT-302':thrustplate,'NT-403':splitter,'NT-407':feed,'NT-408':bellows,'NT-409':inlet,'NT-404':discharge,
'NT-405':lambda:solid(drive()[0].cut(drive()[1])),'NT-406':lambda:solid(ret()[0].cut(ret()[1])),
'NT-411':pump_casing,'NT-412':inducer,'NT-413':lambda:impeller(0),'NT-414':interstage,'NT-415':backplate,'NT-416':shaft,'NT-417':brg_outer,'NT-418':brg_inner,'NT-419':ball,
'NT-420':sleeve,'NT-421':turbine_casing,'NT-422':lambda:stator(0,.30,23,55,.90),'NT-423':lambda:rotor(0,.30,31,-50),'NT-424':nutx,'NT-425':lambda:ring(18.05,19.95,SH,.42),'NT-426':lambda:bolt(.60,.095,.165,.16),
'NT-602':head,'NT-603':vessel,'NT-611':divider,'NT-612':lambda:bolt(1.55,.11,.20,.20),
'NT-701':liner,'NT-704':jacket,'NT-702':manifold,'NT-703':extension,'NT-705':lambda:bolt(1.55,.14,.26,.26),'NT-706':lambda:bolt(1.05,.12,.22,.22)}
B=ROOT/'output'/'brep'
def go(k):
    try:
        s=cq.Shape.cast(P[k]().wrapped); s.exportBrep(str(B/f'{k}.brep')); b=s.BoundingBox()
        return f'{k} valid={s.isValid()} solids={len(s.Solids())} volume={s.Volume():.3f} faces={len(s.Faces())} x[{b.xmin:.2f},{b.xmax:.2f}]'
    except Exception as e: return f'{k} FAILED {type(e).__name__} {str(e)[:120]}'
if __name__=='__main__':
    B.mkdir(parents=True,exist_ok=True); ks=sys.argv[1:] or [k for k in P if not (B/f'{k}.brep').exists()]
    with Pool(4) as p:
        for r in p.imap_unordered(go,ks,1): print(r,flush=True)

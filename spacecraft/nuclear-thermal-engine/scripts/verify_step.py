"""Step 3b. Opens the written STEP files again and compares them with BOM-v2.csv (count, volume, valid solids)."""
import csv,sys,math
import multiprocessing; Pool=multiprocessing.get_context('spawn').Pool   # same behaviour on Windows and Linux
import cadquery as cq
from pathlib import Path
C=Path(__file__).resolve().parent.parent/'output'/'cad'
B={r['Part no']:r for r in csv.DictReader(open(C/'BOM-v2.csv',encoding='utf-8-sig'))}
def part(n):
    s=cq.importers.importStep(str(next((C/'parts').glob(n+'_*')))).val(); v=float(B[n]['Volume mm3 (model 1:40)']); return n,len(s.Solids())==1 and s.isValid() and abs(s.Volume()-v)<=max(2e-3,1e-4*v)
def asm(a):
    f,k=a; w=cq.importers.importStep(str(C/f)); S=w.solids().vals(); b=cq.Compound.makeCompound(S).BoundingBox(); return f,len(S),round(sum(s.Volume() for s in S)/k**3,2),[round(x,1) for x in (b.xlen,b.ylen,b.zlen)]
if __name__=='__main__':
    with Pool(4) as p:
        r1=p.map_async(asm,[('nuclear-engine-v2_1-40.step',1),('nuclear-engine-v2_full-size.step',40),('nuclear-stage-v2_1-40.step',1),('turbopump-v2_full-size.step',40)],1); r=p.map(part,list(B),4)
        print('parts read back',len(r),'problems:',[n for n,o in r if not o])
        for x in r1.get(): print(*x)
    print('BOM volume of the whole stage',round(sum(float(r['Volume mm3 (model 1:40)'])*int(r['Qty']) for r in B.values()),2),'instances',sum(int(r['Qty']) for r in B.values()))

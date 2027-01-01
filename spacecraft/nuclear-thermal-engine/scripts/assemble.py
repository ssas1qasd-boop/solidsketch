"""Step 2. Writes the STEP parts, the assemblies and BOM.csv. SolidWorks opens every .step file directly (File > Open)."""
import sys,time
import multiprocessing; Pool=multiprocessing.get_context('spawn').Pool   # same behaviour on Windows and Linux
from model import *
OUT=ROOT/'output'/'cad'
T=table(); I=instances()
def label(n): return f"{n} {T[n][0]}".replace(',','')
def fname(n): return label(n).replace(' ','_').replace('/','-')+'.step'
def assy(name,items,k=1,base=None):
    a=cq.Assembly(name=name); G={}; cnt={}
    sh={n:(shape(n) if k==1 else shape(n).scale(k)) for n in {i['part'] for i in items}}
    for i in items:
        g=i['g']; key=g
        if g==410: key=(410,1 if (i['loc'].toTuple()[0][1]>0) else 2)      # left and right pump
        if key not in G: G[key]=cq.Assembly(name=(GROUP[g]+(f' {key[1]}' if g==410 else '')))
        n=i['part']; cnt[n]=cnt.get(n,0)+1; l=(base*i['loc']) if base else i['loc']
        if k!=1:
            from OCP.gp import gp_Trsf
            t=l.wrapped.Transformation(); q=gp_Trsf(); q.SetValues(*[t.Value(r,c)*(k if c==4 else 1) for r in (1,2,3) for c in (1,2,3,4)]); l=cq.Location(q)
        G[key].add(sh[n],name=f'{label(n)} #{cnt[n]}',loc=l,color=cq.Color(*MAT[T[n][1]][2]))
    for key in sorted(G,key=str): a.add(G[key])
    a.export(str(OUT/(name+'.step'))); return name,len(items)
def job(j):
    t=time.time(); inv=L(-XE0,0,-ZE0)
    if j=='parts':
        for n in T: cq.exporters.export(cq.Workplane(obj=shape(n)),str(OUT/'parts'/fname(n)))
        r=('parts',len(T))
    elif j=='engine': r=assy('nuclear-engine-v2_1-40',[i for i in I if i['engine']],1,inv)
    elif j=='engine11': r=assy('nuclear-engine-v2_full-size',[i for i in I if i['engine']],40,inv)
    elif j=='stage': r=assy('nuclear-stage-v2_1-40',I)
    elif j=='pump': r=assy('turbopump-v2_full-size',[i for i in I if i['g']==410 and i['loc'].toTuple()[0][1]>0],40,L(0,-9,0)*inv)
    return f'{r} {time.time()-t:.0f}s'
if __name__=='__main__':
    (OUT/'parts').mkdir(parents=True,exist_ok=True)
    with Pool(4) as p:
        for r in p.imap_unordered(job,['engine11','stage','engine','parts','pump'],1): print(r,flush=True)
    q={}
    for i in I: q[i['part']]=q.get(i['part'],0)+1
    eng={i['part'] for i in I if i['engine']}; tot=0
    with open(OUT/'BOM-v2.csv','w',newline='',encoding='utf-8-sig') as f:
        w=csv.writer(f); w.writerow(['Part no','Name','Qty','New in v2','Material (proposed)','Volume mm3 (model 1:40)','Mass each kg, full size','Note'])
        for n in sorted(T):
            v=shape(n).Volume(); m=T[n][1]; kg=v*64e-6*MAT[m][1]
            note='engine mass is taken from the published total 1786 kg, this is only volume x density' if n in eng and not n.startswith('NT-5') else ''
            w.writerow([n,T[n][0],q[n],'yes' if n in NEW else 'no',MAT[m][0],round(v,3),round(kg,3) if MAT[m][1] else '',note])
    print('BOM parts',len(T),'instances',sum(q.values()))

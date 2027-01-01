"""Step 3. Solid check and interference check: every pair of parts whose boxes touch is intersected (4 processes)."""
import sys,time
import multiprocessing; Pool=multiprocessing.get_context('spawn').Pool   # same behaviour on Windows and Linux
from model import *
I=instances()
def work(job):
    k,n=job; r=[]
    sh=[shape(i['part']).moved(i['loc']) for i in I]; bb=[s.BoundingBox(.01) for s in sh]; c=0; pairs=[]
    for a in range(len(I)):
        for b in range(a+1,len(I)):
            A,B=bb[a],bb[b]
            if A.xmin<B.xmax and B.xmin<A.xmax and A.ymin<B.ymax and B.ymin<A.ymax and A.zmin<B.zmax and B.zmin<A.zmax: pairs.append((a,b))
    hv={'NT-701'}
    pairs.sort(key=lambda p:-(len(sh[p[0]].Faces())+len(sh[p[1]].Faces())))
    seen=set()
    for q,(a,b) in enumerate(pairs):
        if q%n!=k: continue
        try: v=sh[a].intersect(sh[b]).Volume()
        except Exception as e: v=-1
        c+=1
        if v<0 or v>1e-4: r.append((I[a]['part'],I[b]['part'],round(v,5)))
    return c,r
if __name__=='__main__':
    t=time.time(); bad=[n for n in sorted({i['part'] for i in I}) if not shape(n).isValid() or len(shape(n).Solids())!=1]
    print('parts',len({i['part'] for i in I}),'instances',len(I),'not one valid solid:',bad,flush=True)
    N=4
    with Pool(N) as p: R=p.map(work,[(k,N) for k in range(N)])
    from collections import Counter
    C=Counter((a,b) for _,r in R for a,b,_ in r); M={}
    for _,r in R:
        for a,b,v in r: M[a,b]=max(M.get((a,b),0),v)
    print('pairs intersected',sum(c for c,_ in R),'overlaps',sum(C.values()),f'{time.time()-t:.0f}s')
    for k,v in C.items(): print('  ',*k,'x',v,'max mm3',M[k])

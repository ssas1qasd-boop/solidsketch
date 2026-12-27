import sys
from up import *
S=load(sys.argv[1]); out=sys.argv[2]; worst=0
for E in S['engines']:
    k=E['key']; n0=np.asarray(E['n'],float); suf=k[4:]
    for b in [k,'well_'+suf]+[f'ring{i}_{suf}' for i in range(9)]:
        if b not in S['bodies']: continue
        R=S['bodies'][b]['rings'][:72]; j=np.linalg.norm(R[0]-R[36],axis=1).argmax()   # the widest circle gives the axis
        m=R.mean(0); _,_,V=np.linalg.svd(R[:,j]-m[j]); n=V[2]*np.sign(V[2]@n0); c=m[j]; c=c+n*((np.asarray(E['c'],float)-c)@n)
        h=(R-c)@n; r=np.linalg.norm(R-c-h[...,None]*n,axis=2); worst=max(worst,np.ptp(h,0).max(),np.ptp(r,0).max())
        with open(f'{out}/{b}.prof','w') as f:
            f.write(' '.join('%.9f'%x for x in [*c,*n])+'\n')
            for a,z in zip(r.mean(0),h.mean(0)): f.write('%.6f %.6f\n'%(a,z))
        if suf=='0' and b[:5] in('pod_0','well_','ring0'): print(b,n.round(5),np.c_[r.mean(0),h.mean(0)].round(2).tolist())
print('not round by at most',worst)

"""Mesh lines for the sides the picture does not show: stations across a body and lines along it, drawn only where no traced
line is near, and carried on until they meet the traced ones. The far side and the back have no reference: this part is designed."""
import numpy as np
from scipy.spatial import cKDTree
def tri(a): return np.asarray(a,float).reshape(-1,3,3)
def inside(T,P):
    """points inside a closed body: an upward ray crosses it an odd number of times"""
    P=P+[1.3e-4,2.7e-4,0]; lo,hi=T[:,:,:2].min(1),T[:,:,:2].max(1); top=T[:,:,2].max(1); out=np.zeros(len(P),bool); b0,b1=T.min((0,1)),T.max((0,1))
    for i in np.where(((P>b0)&(P<b1)).all(1))[0]:
        p=P[i]; k=(lo[:,0]<p[0])&(hi[:,0]>p[0])&(lo[:,1]<p[1])&(hi[:,1]>p[1])&(top>p[2]); t=T[k]
        if not len(t): continue
        a,b,c=t[:,0],t[:,1],t[:,2]; d=(b[:,0]-a[:,0])*(c[:,1]-a[:,1])-(b[:,1]-a[:,1])*(c[:,0]-a[:,0]); d=np.where(np.abs(d)<1e-12,1e-12,d)
        u=((p[0]-a[:,0])*(c[:,1]-a[:,1])-(p[1]-a[:,1])*(c[:,0]-a[:,0]))/d; v=((b[:,0]-a[:,0])*(p[1]-a[:,1])-(b[:,1]-a[:,1])*(p[0]-a[:,0]))/d
        z=a[:,2]+u*(b[:,2]-a[:,2])+v*(c[:,2]-a[:,2]); out[i]=((u>=0)&(v>=0)&(u+v<=1)&(z>p[2])).sum()%2
    return out
def cut(T,s):
    """segments of the body in its plane at height s (first coordinate)"""
    h=T[:,:,0]-s; k=(h.min(1)<0)&(h.max(1)>=0); t,h=T[k],h[k]; one=np.where((h>=0).sum(1)==1,(h>=0).argmax(1),(h<0).argmax(1)); r=np.arange(len(t)); S=[]
    for j in (1,2):
        q=(one+j)%3; w=h[r,one]/(h[r,one]-h[r,q]); S.append(t[r,one]+(t[r,q]-t[r,one])*w[:,None])
    return np.stack(S,1)[:,:,1:]
def ring(S,c,th):
    """outermost point of the section in every direction th from c"""
    a,b=S[:,0]-c,S[:,1]-c; R=np.full(len(th),np.nan)
    for i,t in enumerate(th):
        d=np.array([np.cos(t),np.sin(t)]); n=np.array([-d[1],d[0]]); u,v=a@n,b@n; k=(u*v<=0)&(u!=v)
        if k.any(): w=u[k]/(u[k]-v[k]); r=(a[k]+(b[k]-a[k])*w[:,None])@d; R[i]=r.max() if r.max()>0 else np.nan
    return R
def lines(T,M,stations,along,near,seen,others,half=0,cell=6.,squash=1.,W=360):
    """T: the body's triangles; M: 3x3, rows = station axis and the two across; along: how many lines run along it (over the half when half)"""
    Q=tri(T)@M.T; L=[]; G=[]
    th=np.linspace(-np.pi/2,np.pi/2,W//2) if half else np.linspace(0,2*np.pi,W+1)
    for s in stations:
        S=cut(Q,s)
        if len(S)<3: continue
        lo,hi=S.min((0,1)),S.max((0,1)); c=np.array([0 if half else (lo[0]+hi[0])/2,(lo[1]+hi[1])/2]); f=np.array([1,(hi[0]-c[0])/max(hi[1]-c[1],1e-3)*squash if squash else 1])
        r=ring((S-c)*f,np.zeros(2),th)
        if np.isnan(r).any(): r=np.interp(th,th[~np.isnan(r)],r[~np.isnan(r)])
        p=np.c_[np.full(len(th),s),c+np.c_[r*np.cos(th),r*np.sin(th)]/f*[half or 1,1]]; e=np.r_[0,np.cumsum(np.linalg.norm(np.diff(p,axis=0),axis=1))]
        L.append(p); G.append(np.array([np.interp(np.linspace(0,1,along+1)*e[-1],e,p[:,j]) for j in range(3)]).T)
    G=np.array(G); L+=[G[:,j] for j in range(0 if not half else 1,along)]
    t=cKDTree(near) if len(near) else None; X=tri(T); out=[]; every=[]
    for p in L:
        e=np.r_[0,np.cumsum(np.linalg.norm(np.diff(p,axis=0),axis=1))]
        if e[-1]<2: continue
        q=np.array([np.interp(np.arange(0,e[-1],.5),e,p[:,j]) for j in range(3)]).T@M; every.append(q)
    n=np.cumsum([0]+[len(q) for q in every]); A=np.concatenate(every); hid=np.zeros(len(A),bool)
    d=t.query(A)[0] if t else np.full(len(A),99.); want=d>cell
    for o in others: hid[want]|=inside(o,A[want])
    for i,q in enumerate(every):
        a,b=n[i],n[i+1]; w=want[a:b]&~hid[a:b]; k=0
        while k<len(w):
            if not w[k]: k+=1; continue
            m=k
            while m+1<len(w) and w[m+1]: m+=1
            u,v=k,m
            while u>0 and not hid[a+u-1] and d[a+u]>.35 and k-u<2.6*cell: u-=1      # on to the traced line
            while v+1<len(w) and not hid[a+v+1] and d[a+v]>.35 and v-m<2.6*cell: v+=1
            if v-u>7: g=np.unique(np.r_[np.arange(u,v,5),v]); out.append(q[g])
            k=v+1
    return out

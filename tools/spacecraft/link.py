"""Broken traced lines joined into the long smooth lines they are pieces of. python3 link.py in.npz out.npz
Ends are joined, best pair first, when each looks at the other; a free end runs on to the line it would meet; every line is then faired."""
import sys,numpy as np
from scipy.interpolate import splprep,splev
d=np.load(sys.argv[1]); at=np.r_[0,np.cumsum(d['n'])]; S=[[d['X'][a:b],float(w)] for a,b,w in zip(at,at[1:],d['w'])]
L=lambda q:np.linalg.norm(np.diff(q,axis=0),axis=1).sum()
def way(q,e):
    """the end e (0 first, 1 last) and the direction the line leaves it in, over its last 9 px"""
    q=q if e else q[::-1]; s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(q[::-1],axis=0),axis=1))]; k=q[::-1][s<=9]
    if len(k)<2: k=q[::-1][:2]
    v=k[0]-k[-1]; return q[-1],v/max(1e-9,np.linalg.norm(v))
def cost(a,b):
    (p,u),(q,v)=a,b; g=q-p; D=np.linalg.norm(g)
    if D>15: return None
    c=-(u@v)
    if D<1.5: return D if c>.75 else None
    g/=D; k=min(u@g,-(v@g))
    if c<.86 or k<(.93 if D>7 else .8): return None
    return D*(1+6*(1-k)+4*(1-c))
def join(S):
    while True:
        E=[(i,e,way(s[0],e)) for i,s in enumerate(S) for e in(0,1)]; best=None
        P=np.array([e[2][0] for e in E]); D=np.linalg.norm(P[:,None]-P[None],axis=2)
        C=[]
        for a,b in zip(*np.where(np.triu(D<15,1))):
            if E[a][0]==E[b][0]: continue
            wa,wb=S[E[a][0]][1],S[E[b][0]][1]
            if max(wa,wb)>1.7*min(wa,wb)+.02: continue          # an outline is not the end of a thin line
            c=cost(E[a][2],E[b][2])
            if c is not None: C.append((c,a,b))
        if not C: return S
        used=set(); new=[]
        for c,a,b in sorted(C):
            i,j=E[a][0],E[b][0]
            if i in used or j in used: continue
            used|={i,j}; p=S[i][0] if E[a][1] else S[i][0][::-1]; q=S[j][0][::-1] if E[b][1] else S[j][0]
            wi=(S[i][1]*L(S[i][0])+S[j][1]*L(S[j][0]))/(L(S[i][0])+L(S[j][0])); new.append([np.r_[p,q],wi])
        S=[s for k,s in enumerate(S) if k not in used]+new
def fair(q,sm=.45):
    q=q[np.r_[True,np.linalg.norm(np.diff(q,axis=0),axis=1)>1e-6]]
    if len(q)<5 or L(q)<8: return q[[0,-1]]
    n=max(6,int(L(q)/2)); s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(q,axis=0),axis=1))]; q=np.c_[[np.interp(np.linspace(0,s[-1],n),s,q[:,k]) for k in(0,1)]].T
    t,_=splprep(q.T,s=len(q)*sm**2,k=3); return np.array(splev(np.linspace(0,1,max(4,int(L(q)/4))),t)).T
def reach(S):
    """a free end goes on, straight, to the line it meets within 7 px"""
    for i,s in enumerate(S):
        for e in(0,1):
            p,u=way(s[0],e); best=None
            for j,o in enumerate(S):
                if j==i: continue
                a=o[0][:-1]; b=np.diff(o[0],axis=0); x=u[0]*b[:,1]-u[1]*b[:,0]; x=np.where(np.abs(x)<1e-9,1e-9,x); w=a-p
                t=(w[:,0]*b[:,1]-w[:,1]*b[:,0])/x; k=(w[:,0]*u[1]-w[:,1]*u[0])/x; ok=(t>.3)&(t<7)&(k>=-.02)&(k<=1.02)
                if ok.any() and (best is None or t[ok].min()<best): best=t[ok].min()
            if best is not None: s[0]=np.r_[s[0],[p+u*best]] if e else np.r_[[p+u*best],s[0]]
    return S
pods=[(341.5,560,42,13,-6),(499,570,35,12,-10)]     # the lit discs: no ink there
def out(q):
    m=np.zeros(len(q),bool)
    for x,y,a,b,t in pods: c,s_=np.cos(np.radians(t)),np.sin(np.radians(t)); g=q-[x,y]; m|=((g[:,0]*c+g[:,1]*s_)/a)**2+((-g[:,0]*s_+g[:,1]*c)/b)**2<1
    return m
if __name__=='__main__':
    T=[]
    for q,w in S:
        g=~out(q); k=np.flatnonzero(np.diff(np.r_[0,g.astype(int),0])); T+=[[q[a:b],w] for a,b in zip(k[::2],k[1::2]) if b-a>2]
    n0=len(T); T=join(T); T=[[fair(q),w] for q,w in T if L(q)>10]; T=reach(T); T=join(T); T=[[fair(q,.3),w] for q,w in T]
    print(len(S),n0,'->',len(T),sum(len(q) for q,_ in T)); np.savez(sys.argv[2],X=np.concatenate([q for q,_ in T]),n=np.array([len(q) for q,_ in T]),w=np.array([w for _,w in T]))

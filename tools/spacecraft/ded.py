"""take out the traced ink that the bodies' own edges already draw"""
import sys,subprocess,numpy as np
sys.path.insert(0,'/tmp/w'); import oridge as O, fitw
T=fitw.T
subprocess.run('cd %s; NOINK=1 python3 build.py ship pods glass skin >/tmp/w/l0.txt && node view.js /tmp/w/b/scene.json /tmp/w/b/out.png >/dev/null 2>&1'%T,shell=True,check=True)
F=fitw.ours(); R=fitw.R
def st(F,X,reach):
    x=(X[:,0]-O.X0+.5)*O.K-.5; y=(X[:,1]-O.Y0+.5)*O.K-.5; d=np.gradient(X,axis=0); a=np.arctan2(d[:,1],d[:,0]); i=np.round(a/np.pi*O.N).astype(int)%O.N; best=np.full(len(X),-99.)
    for o in np.arange(-reach*O.K,reach*O.K+.1):
        xx=np.clip(np.round(x-np.sin(a)*o).astype(int),0,F.shape[2]-1); yy=np.clip(np.round(y+np.cos(a)*o).astype(int),0,F.shape[1]-1)
        for s in(-1,0,1): best=np.maximum(best,F[(i+s)%O.N,yy,xx])
    return best
d=np.load(T+'traced.npz'); at=np.r_[0,np.cumsum(d['n'])]; X=[];W=[];cut=0
for k in range(len(d['n'])):
    q=d['X'][at[k]:at[k+1]]; f=st(F,q,1.8); r=st(R,q,1.2); own=(f>8)&(f>.72*r)
    own=np.convolve(np.r_[own[0],own,own[-1]].astype(float),[1,1,1],'valid')>=2
    g=~own; e=np.flatnonzero(np.diff(np.r_[0,g.astype(int),0])); cut+=own.sum()
    for a,b in zip(e[::2],e[1::2]):
        p=q[a:b]
        if len(p)>1 and np.linalg.norm(np.diff(p,axis=0),axis=1).sum()>7: X.append(p); W.append(d['w'][k])
print('cut',cut,'of',len(d['X']),'strokes',len(X)); np.savez(T+'traced.npz',X=np.concatenate(X),n=np.array([len(x) for x in X]),w=np.array(W))

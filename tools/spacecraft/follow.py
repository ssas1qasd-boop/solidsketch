"""A traced line that stops short goes on along the faint ridge of the picture until it meets another line. python3 follow.py in.npz out.npz (needs F.npy)"""
import sys,numpy as np
from scipy.ndimage import map_coordinates
sys.path.insert(0,'/tmp/w'); import oridge as O
from link import way,fair,L as length,out,join,reach
F=np.load('/tmp/w/F.npy'); FF=np.concatenate([F,F[:2]]); N=O.N
def val(x,y,t): return map_coordinates(FF,[np.mod(t,N),y,x],order=1,mode='constant',cval=-9)
g=lambda P:(np.asarray(P)-[O.X0,O.Y0]+.5)*O.K-.5; u=lambda P:(np.asarray(P)+.5)/O.K-.5+[O.X0,O.Y0]
off=np.linspace(-1.5,1.5,13); dt=np.array([-1.2,-.6,0,.6,1.2]); OF,DT=[a.ravel() for a in np.meshgrid(off,dt)]
def go(p,v,near,far=60,lo=.8):
    """steps of 1/1.5 px from p along v; returns the path if it is worth it"""
    x,y=g(p); a=np.arctan2(v[1],v[0]); P=[]; R=[]; bad=0
    for k in range(int(far*O.K/2)):
        x2,y2=x+2*np.cos(a),y+2*np.sin(a); t=a/np.pi*N; ang=np.pi*(t+DT)/N; X=x2-np.sin(a)*OF; Y=y2+np.cos(a)*OF; w=val(X,Y,t+DT)-.1*DT**2-.12*OF**2; j=w.argmax(); x,y=X[j],Y[j]; a=ang[j]*.6+a*.4; r=w[j]
        if not(3<x<F.shape[2]-4 and 3<y<F.shape[1]-4): return None
        P.append(u((x,y))); R.append(r); bad=bad+1 if r<lo else 0
        if k>3 and near(P[-1]): return (np.array(P),np.mean(R)) if np.mean(R)>1.3 else None
        if bad>6: P,R=P[:-7],R[:-7]; break
    return (np.array(P),np.mean(R)) if len(P)>9 and np.mean(R)>2. else None
if __name__=='__main__':
    d=np.load(sys.argv[1]); at=np.r_[0,np.cumsum(d['n'])]; S=[[d['X'][a:b],float(w)] for a,b,w in zip(at,at[1:],d['w'])]; add=0
    for r in range(2):
        for i,s in enumerate(S):
            for e in(0,1):
                p,v=way(s[0],e); A=np.concatenate([o[0] if len(o[0])>3 else np.linspace(o[0][0],o[0][-1],6) for j,o in enumerate(S) if j!=i])
                if np.linalg.norm(A-p,axis=1).min()<1.6: continue
                z=go(p,v,lambda q:np.linalg.norm(A-q,axis=1).min()<1.7)
                if z is None or out(z[0]).any(): continue
                Q=z[0]; side=np.array([np.linalg.norm(A-q,axis=1).min() for q in Q[:-3]])
                if len(side) and (side<1.5).mean()>.3: continue      # it would run on top of a line that is there
                s[0]=np.r_[s[0],Q] if e else np.r_[Q[::-1],s[0]]; add+=length(Q)
        S=[s for s in join(S)]
    S=[[fair(q,.4),w] for q,w in S if length(q)>9]; S=reach(S)
    # one weight for the mesh: a line is either thin or an outline
    print('added px %d, lines %d'%(add,len(S))); np.savez(sys.argv[2],X=np.concatenate([q for q,_ in S]),n=np.array([len(q) for q,_ in S]),w=np.array([w for _,w in S]))

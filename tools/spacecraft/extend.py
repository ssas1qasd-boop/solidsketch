"""Every surface line goes on to the line it should meet: from each loose end, step by step along the picture's own dark line, till another
line is met; ends that meet nothing keep only the part that is dark in the picture. python3 extend.py PICTURE [steps]"""
import sys, numpy as np, cv2
from scipy.ndimage import map_coordinates, gaussian_filter
from scipy.spatial import cKDTree
def run(pic,steps=26,src='traced.npz',out='traced.npz'):
    d=dict(np.load(src)); X,n=d['X'],d['n']; G=gaussian_filter(cv2.cvtColor(cv2.imread(pic),cv2.COLOR_BGR2GRAY).astype(float),.6)
    at=np.r_[0,np.cumsum(n)]; L=[X[at[i]:at[i+1]] for i in range(len(n))]; v=lambda p:map_coordinates(G,[[p[1]],[p[0]]],order=1,mode='nearest')[0]
    den=[]; own=[]
    for i,l in enumerate(L):
        s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(l,axis=0),axis=1))]
        if s[-1]<1e-6: continue
        t=np.arange(0,s[-1],.4); den.append(np.c_[np.interp(t,s,l[:,0]),np.interp(t,s,l[:,1])]); own+= [i]*len(t)
    T=cKDTree(np.concatenate(den)); own=np.array(own); met=kept=0
    for i in range(len(L)):
        for end in (0,1):
            l=L[i] if end else L[i][::-1]
            if len(l)<2: continue
            p=l[-1].copy(); s=np.linalg.norm(l-p,axis=1); b=l[np.flatnonzero(s>min(5,s.max()*.7))[-1]] if s.max()>1 else l[0]; u=p-b; u/=max(np.linalg.norm(u),1e-9)
            if any(own[j]!=i for j in T.query_ball_point(p,1.1)): continue            # it already meets a line
            path=[]; good=0; bad=0; hit=False
            for k in range(steps):
                m=np.array([-u[1],u[0]]); q=p+u; c=np.arange(-1.2,1.21,.4); g=np.array([v(q+m*a) for a in c])+np.abs(c)*2; a=c[g.argmin()]; q=q+m*a*.6
                side=min(v(q+m*3),v(q-m*3)); dark=side-v(q)
                u=u*.86+(q-p)/max(np.linalg.norm(q-p),1e-9)*.14; u/=np.linalg.norm(u); p=q; path.append(q)
                if dark>5: good=k+1; bad=0
                else: bad+=1
                if any(own[j]!=i for j in T.query_ball_point(q,.8)): hit=True; break
                if bad>5: break
            path=path if hit else path[:good]
            if hit: met+=1
            elif len(path)>2: kept+=1
            else: path=[]
            if path: q=np.array(path); q=np.r_[q[2:-1:3],q[-1:]]; l=np.r_[l,q]; L[i]=l if end else l[::-1]
    d['X']=np.concatenate(L); d['n']=np.array([len(l) for l in L]); np.savez(out,**d); print('ends that now meet a line',met,', longer along the dark line',kept)
if __name__=='__main__': run(sys.argv[1],*(int(a) for a in sys.argv[2:]))

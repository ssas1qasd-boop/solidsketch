"""where to stand to draw each line on a body with a finger: strokes are put in groups that one view shows whole, and every
stroke is checked: it starts on its body, stays in sight and is long enough to be a stroke and not a tap"""
import numpy as np, core as K
from scipy.spatial import cKDTree
ASP=1080/2340; T45=.41421; DP=891.
unit=lambda v:v/np.linalg.norm(v)
class Shots:
    def __init__(s,bodies,eye):
        T=[K.tris(m).reshape(-1,3,6)[:,:,:3] for m in bodies.values()]; s.who=np.repeat(np.arange(len(T)),[len(t) for t in T]); s.names=list(bodies); T=np.concatenate(T)
        s.a=T[:,0]; s.e=T[:,1]-s.a; s.f=T[:,2]-s.a; s.c=T.mean(1); s.r=np.linalg.norm(T-s.c[:,None],axis=2).max(1); n=np.cross(s.e,s.f); s.n=n/np.maximum(np.linalg.norm(n,axis=1),1e-12)[:,None]; s.eye=eye*K.FLIP
    def cam(s,P,d,near=12.):
        """the view along -d that P fills: eye, target"""
        c=(P.min(0)+P.max(0))/2; e=unit(d)
        if abs(e[2])>.985: e=unit(e*[1,1,0]+[0,-.18,np.sign(e[2])])
        r=unit(np.cross(-e,[0,0,1.])); w=np.cross(r,-e); q=P-c; x,y,z=np.abs(q@r),np.abs(q@w),q@e
        return c+e*max((x/(.36*ASP*2*T45)+z).max(),(y/(.21*2*T45)+z).max(),near),c
    def sees(s,k,o,c,L):
        """share of each stroke that is seen on body k, whether its start is, its length in dp"""
        ax=unit(c-o); r=unit(np.cross(ax,[0,0,1.])); w=np.cross(r,ax); P=np.concatenate(L); at=np.r_[0,np.cumsum([len(q) for q in L])]; d=P-o; D=np.linalg.norm(d,axis=1); u=d/D[:,None]
        z=d@ax; X=np.stack([d@r,d@w],1)/np.maximum(z,1e-6)[:,None]/T45; inn=(z>.5)&(np.abs(X[:,0])<ASP*.93)&(np.abs(X[:,1])<.55)
        # only the triangles inside the cone of these points
        g=s.c-o; h=np.linalg.norm(g,axis=1); lim=np.arccos(np.clip(u@ax,-1,1)).max(); t=np.where((np.arccos(np.clip(g@ax/h,-1,1))-np.arcsin(np.clip(s.r/h,0,1))<lim+.02)|(h<s.r))[0]; a,e,f=s.a[t],s.e[t],s.f[t]; W=o-a; Q=np.cross(W,e); fq=(f*Q).sum(1); hit=np.zeros(len(P),bool)
        for i in np.where(inn)[0]:
            H=np.cross(u[i],f); A=(e*H).sum(1); A[np.abs(A)<1e-12]=1e-12; v0=(W*H).sum(1)/A; v1=(Q@u[i])/A; j=np.where((v0>=0)&(v1>=0)&(v0+v1<=1)&(fq/A>.5))[0]
            if len(j): m=j[(fq/A)[j].argmin()]; hit[i]=s.who[t[m]]==k and abs(fq[m]/A[m]-D[i])<.5+.012*D[i]
        return [(hit[i:j].mean(),hit[i:j],np.linalg.norm(np.diff(X[i:j],axis=0),axis=1).sum()*DP/2) for i,j in zip(at,at[1:])]
    def plan(s,name,L,W,first=False,most=30,wide=70.):
        """-> the strokes in drawing order, their widths, {number of a stroke: (eye, target)}; all in the app's frame"""
        k=s.names.index(name); own=np.where(s.who==k)[0]; tr=cKDTree(s.c[own]); L=[np.asarray(q,float)*K.FLIP for q in L]; mid=np.array([(q.min(0)+q.max(0))/2 for q in L]); N=[]
        for q in L:
            m=np.zeros(3)
            for p in q[np.unique(np.linspace(0,len(q)-1,5).astype(int))]:
                j=own[tr.query(p,min(60,len(own)))[1]]; n=s.n[j]; h=np.abs(((p-s.a[j])*n).sum(1)); in_=np.linalg.norm(p-s.c[j],axis=1)<=s.r[j]*1.05; m+=n[np.where(in_,h,h+50).argmin()]
            N.append(m/max(np.linalg.norm(m),1e-9))
        N=np.array(N); left=list(range(len(L))); oL,oW,V,cut,lost=[],[],{},0,0
        ok=lambda r:r[1][0] and r[0]>.88 and r[2]>16
        def put(ids,o,c):
            V[len(oL)]=(o,c)
            for i in sorted(ids,key=lambda i:W[i]): oL.append(L[i]); oW.append(W[i]); left.remove(i)
        while left:
            i=left[0]; dirs=([unit(s.eye-mid[i])] if first else [])+[N[i],unit(N[i]+.5*unit(s.eye-mid[i]))]; best=None
            for d in dirs:
                near=[j for j in left if np.linalg.norm(mid[j]-mid[i])<wide and N[j]@d>.25]; near.sort(key=lambda j:np.linalg.norm(mid[j]-mid[i])); near=near[:most]
                if i not in near: near=[i]+near[:most-1]
                while True:
                    o,c=s.cam(np.concatenate([L[j] for j in near]),d); R=s.sees(k,o,c,[L[j] for j in near]); g=[j for j,r in zip(near,R) if ok(r)]
                    if (i in g and len(g)>=.6*len(near)) or len(near)==1: break
                    near=near[:max(1,len(near)//2)]
                if i in g and (best is None or len(g)>len(best[0])): best=g,o,c
                if best and len(best[0])>=12: break
            if best: put(*best); continue
            top=None; a=unit(np.cross(N[i],[.3,.2,.9])); b=np.cross(N[i],a)   # alone, from round about
            for q in (0,.5,.9,1.4,2.2):
                for t in np.arange(0,2*np.pi,np.pi/4) if q else [0.]:
                    d=unit(N[i]+q*(np.cos(t)*a+np.sin(t)*b)); o,c=s.cam(L[i],d); r=s.sees(k,o,c,[L[i]])[0]
                    if top is None or r[0]>top[0][0]: top=r,o,c
                    if ok(r): break
                if ok(top[0]): break
            r,o,c=top
            if not ok(r):   # only the part of it that can be reached
                h=np.r_[0,r[1].astype(int),0]; e=np.where(np.diff(h))[0].reshape(-1,2); u,v=e[(e[:,1]-e[:,0]).argmax()] if len(e) else (0,0)
                if v-u<2: lost+=1; left.remove(i); continue
                q=L[i][u:v]; o,c=s.cam(q,o-c); r=s.sees(k,o,c,[q])[0]
                if not ok(r): lost+=1; left.remove(i); continue
                L[i]=q; cut+=1
            put([i],o,c)
        print(f'  {name}: {len(L)} lines, {len(V)} views, {cut} cut short, {lost} out of reach'); return oL,oW,V

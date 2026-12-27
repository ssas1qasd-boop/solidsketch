import cv2,numpy as np,pickle
from scipy.ndimage import map_coordinates
img=cv2.imread('/tmp/w/ref.jpg'); K=3; N=36; X0,Y0,X1,Y1=50,360,790,620
def field(im=img,sa=.95,sl=3.2):
    g=cv2.cvtColor(im,cv2.COLOR_BGR2GRAY).astype(np.float32)[Y0:Y1,X0:X1]; G=cv2.resize(g,None,fx=K,fy=K,interpolation=cv2.INTER_CUBIC)
    r=int(3*sl*K); y,x=np.mgrid[-r:r+1,-r:r+1].astype(np.float32); F=[]
    for i in range(N):
        t=np.pi*i/N; u=x*np.cos(t)+y*np.sin(t); v=-x*np.sin(t)+y*np.cos(t); a=sa*K; b=sl*K
        k=(v*v/a**2-1)*np.exp(-v*v/2/a**2-u*u/2/b**2); k-=k.mean(); k/=np.abs(k).sum()/2; F.append(cv2.filter2D(G,-1,k))
    return np.stack(F)
def trace(F,lo=2.2,hi=5.,minlen=8):
    n,h,w=F.shape; FF=np.concatenate([F,F[:2]]); used=np.zeros(F.shape,bool); out=[]
    def val(x,y,t): return map_coordinates(FF,[np.atleast_1d(np.mod(t,N)),np.atleast_1d(y),np.atleast_1d(x)],order=1,mode='constant',cval=-9)
    M=F.max(0); T=F.argmax(0)
    # seeds: local maxima over theta, and across the line
    S=[]
    for i in range(N):
        t=np.pi*i/N; nx,ny=-np.sin(t),np.cos(t); A=F[i]; m=(A>hi)&(A>=F[(i+1)%N])&(A>=F[i-1])
        yy,xx=np.nonzero(m); a=map_coordinates(A,[yy+ny,xx+nx],order=1); b=map_coordinates(A,[yy-ny,xx-nx],order=1); c=A[yy,xx]; k=(c>=a)&(c>=b); S+=[(c_,x_,y_,i) for c_,x_,y_ in zip(c[k],xx[k],yy[k])]
    S.sort(reverse=True); off=np.linspace(-1.5,1.5,13); dth=np.array([-1.5,-1,-.5,0,.5,1,1.5])
    O,DT=np.meshgrid(off,dth); O=O.ravel(); DT=DT.ravel()
    def refine(x,y,t):
        a=np.pi*t/N; X=x-np.sin(a)*O; Y=y+np.cos(a)*O; v=val(X,Y,t+DT)-.03*DT**2*3-.05*O**2; j=v.argmax(); return X[j],Y[j],t+DT[j],v[j]
    def mark(x,y,t):
        i=int(round(t))%N; yi,xi=int(round(y)),int(round(x)); r=3
        for d in range(-4,5): used[(i+d)%N,max(0,yi-r):yi+r+1,max(0,xi-r):xi+r+1]=1
    for c,x,y,i in S:
        if used[i,y,x]: continue
        x,y,t,v=refine(float(x),float(y),float(i)); L=[(x,y,v)]; mk=[(x,y,t)]
        for sg in(1,-1):
            p,q,s=x,y,t; seg=[]; bad=0
            while True:
                a=np.pi*s/N; p2=p+sg*np.cos(a)*2; q2=q+sg*np.sin(a)*2
                if not(3<p2<w-4 and 3<q2<h-4): break
                p2,q2,s2,v=refine(p2,q2,s)
                if used[int(round(s2))%N,int(round(q2)),int(round(p2))]: break
                bad=bad+1 if v<lo else 0
                if bad>4: break
                p,q,s=p2,q2,s2; seg.append((p,q,v)); mk.append((p,q,s))
            if bad: seg=seg[:-bad]
            L=L+seg if sg==1 else seg[::-1]+L
        for m_ in mk: mark(*m_)
        L=np.array(L); 
        X=np.stack([(L[:,0]+.5)/K-.5+X0,(L[:,1]+.5)/K-.5+Y0],1)
        if np.linalg.norm(np.diff(X,axis=0),axis=1).sum()>=minlen: out.append((X,L[:,2]))
    return out
def show(L,out,boxes=dict(a=(75,420,330,560,6),b=(300,370,620,600,5),c=(560,380,790,560,6)),im=img):
    rng=np.random.RandomState(1); C=[tuple(int(v) for v in rng.randint(0,255,3)) for _ in L]
    for nm,(x0,y0,x1,y1,k) in boxes.items():
        c=cv2.resize(im[y0:y1,x0:x1],None,fx=k,fy=k,interpolation=cv2.INTER_CUBIC)
        for (X,s),q in zip(L,C): cv2.polylines(c,[np.round(((X-[x0,y0]+.5)*k)*8).astype(np.int32)],False,q,1,cv2.LINE_AA,3)
        cv2.imwrite(f'{out}_{nm}.png',c)
if __name__=='__main__':
    F=field(); np.save('/tmp/w/F.npy',F); L=trace(F); print(len(L),sum(len(x) for x,_ in L)); pickle.dump(L,open('/tmp/w/or.pkl','wb')); show(L,'/tmp/w/or')

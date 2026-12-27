"""The hull as few sections as the app's Smooth loft (Catmull-Rom, 8 rings a span) needs. python3 sections.py K -> sections.npy
rows: x, half width, centre z, height up, height down, exponent up, exponent down"""
import sys
from cast import *
from scipy.optimize import least_squares
def props(x):
    X=np.clip(np.asarray(x,float)/L,2e-5,1-2e-5)
    return np.stack([bell(s.vw,X),s.mid(X),bell(s.vt,X),bell(s.vb,X),ex(s.eu,X),ex(s.el,X)],-1)
def cr(P,S=8):
    k=len(P); q=np.r_[P[:1],P,P[-1:]]; t=np.arange(S)[:,None]/S; out=[]
    for i in range(k-1):
        a,b,c,d=q[i:i+4]; out.append(.5*(2*b+(c-a)*t+(2*a-5*b+4*c-d)*t*t+(3*b-3*c+d-a)*t**3))
    return np.r_[np.concatenate(out),P[-1:]]
def sect(v,n=48,start=0.):
    x,w,zc,hu,hd,eu,el=v; T=start+np.linspace(0,2*np.pi,n,endpoint=False); c,q=np.cos(T),np.sin(T); e=np.where(q>=0,eu,el)
    return np.stack([np.full(n,x),w*np.sign(c)*abs(c)**(2/e),zc+np.where(q>=0,hu,hd)*np.sign(q)*abs(q)**(2/e)],-1)
if __name__=='__main__':
    K=int(sys.argv[1]); G=np.linspace(0,300,6001); PG=props(G); f=lambda x:np.stack([np.interp(x,G,PG[:,i]) for i in range(4)],-1)
    def unpack(v):
        g=np.exp(v[:K-1]); x=.03+299.94*np.r_[0,np.cumsum(g)/g.sum()]; W=v[K-1:].reshape(K,4); return x,W
    def res(v):
        x,W=unpack(v); R=cr(np.c_[x,f(x)*W[:,[0]]*0+f(x)+W]); xx=np.clip(R[:,0],0,300)
        q=f(xx); wt=np.minimum(1,.35+np.minimum(xx,300-xx)/20)[:,None]     # the first mm at the tips count less
        return np.r_[((R[:,1:]-q)*wt).ravel(),W.ravel()*.03,np.maximum(0,.2-np.diff(R[:,0]))*30,(R[[0,-1],1]-.6)*.2]
    best=None
    for a in (1.,1.6,2.2):
        t=np.linspace(-1,1,K); x=150+150*np.sign(t)*(1-(1-abs(t))**a); g=np.log(np.maximum(np.diff(x),.5))
        o=least_squares(res,np.r_[g,np.zeros(4*K)],max_nfev=60)
        if best is None or o.cost<best.cost: best=o
    x,W=unpack(best.x); V=np.c_[x,np.maximum(f(x)+W,[.25,-99,.1,.1])]; P=props(x); V=np.c_[V,P[:,4:]]
    R=cr(V[:,:5]); e=abs(R[:,1:]-f(np.clip(R[:,0],0,300))); np.set_printoptions(precision=2,suppress=True,linewidth=140)
    print(K,'rings',len(R),'max',e.max(0),'at',R[e.argmax(0),0],'rms',np.sqrt((e**2).mean(0))); print(V)
    np.save(f'/tmp/w/sec{K}.npy',V)

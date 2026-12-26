import numpy as np, sys
from scipy.optimize import least_squares
from model import *
X=np.unique(np.r_[np.linspace(0,1,60)**1.0,np.linspace(0,.08,12)**1,np.linspace(.92,1,12)]); T=np.linspace(0,2*np.pi,49)
CU=np.linspace(0,1,36); CT=np.linspace(0,np.pi,19)
def cross(uv,xq,top):
    """extreme v of a family of polylines (axis 0 = along) at image columns xq"""
    out=np.full(len(xq),np.nan)
    a=uv[:-1].reshape(-1,2); b=uv[1:].reshape(-1,2)
    for i,q in enumerate(xq):
        m=(a[:,0]-q)*(b[:,0]-q)<=0; m&=np.abs(b[:,0]-a[:,0])>1e-9
        if m.any():
            t=(q-a[m,0])/(b[m,0]-a[m,0]); v=a[m,1]+t*(b[m,1]-a[m,1]); out[i]=v.min() if top else v.max()
    return out
def lined(poly,pts):
    """signed-ish offset vectors from pts to the polyline"""
    a=poly[:-1][None]; b=poly[1:][None]; p=pts[:,None]
    d=b-a; t=np.clip(((p-a)*d).sum(-1)/np.maximum((d*d).sum(-1),1e-12),0,1); q=a+t[...,None]*d
    r=p-q; k=(r**2).sum(-1).argmin(1); return r[np.arange(len(pts)),k]
def parts(p):
    s=Ship(p); cam=Cam(s.yaw,s.cam)
    return s,cam,cam(s.hull(X,T)),cam(s.canopy(CU,CT))
def resid(p,full=False):
    s,cam,H,C=parts(p); g=lambda r,n:np.nan_to_num(r,nan=40.)*n
    HT=np.concatenate
    top=np.fmin(cross(H,TOP[:,0],True),cross(C,TOP[:,0],True))-TOP[:,1]
    tt=cross(H,TAILTOP[:,0],True)-TAILTOP[:,1]; bot=cross(H,BOT[:,0],False)-BOT[:,1]
    ch=lined(H[:,0],CHINE)
    tip=np.array([H[...,0].min()-NOSETIP,H[...,0].max()-TAILTIP])
    x1,x2,x3,x4=p[-4:]
    secT=np.linspace(-np.pi/2,np.pi/2,61)
    S=cam(s.hull(np.clip(np.array([x1,x2,x3,x4]),.01,.99),secT))
    sm=[lined(S[k],q) for k,q in enumerate((SEAM1,SEAM2,NOSE,SEC4))]
    cb=lined(C[:,0],CANBASE)
    r=dict(top=g(top,1),tailtop=g(tt,1),bot=g(bot,1),chine=ch.ravel(),tip=tip*2,seam=np.concatenate(sm).ravel()*.7,can=cb.ravel()*.7)
    if full: return r,s,cam,H,C,S
    d2=[np.r_[v[3:]]*2.0 for v in (s.vw,s.vt,s.vb)]+[np.diff(s.zc,2)*.5]
    uu=np.linspace(.03,.97,16); d2+= [np.diff(spl(CK,s.cw,uu),2)*.5,np.diff(spl(CK,s.cz,uu),2)*.4]
    xc=(s.c0+(s.c1-s.c0)*uu)/L
    d2.append(np.maximum(0,spl(CK,s.cw,uu)-.62*bell(s.vw,xc))*2)
    pri=[*np.diff(s.eu)*1.5,*np.diff(s.el)*1.5,*(s.eu-1.6)*1,*(s.el-1.8)*1,np.linalg.norm(p[4+3+NK:4+3+2*NK].mean())*.1,(s.ce-2.3)*3,(np.degrees(s.yaw)-30)*.5]
    return np.concatenate([*r.values(),*d2,pri])
def x0():
    z=np.zeros(NK)
    return np.r_[np.radians(30),21,381,60, np.log(62),.5,.5,z, z, np.log(20),.6,.6,z, np.log(32),.6,.6,z, np.full(8,1.8), 48,225, 30*np.sin(np.pi*CK[1:-1])**.5, 25*np.sin(np.pi*CK)**.8, 2.3, .385,.61,.086,.11]
def bounds():
    n=len(x0()); lo=np.full(n,-np.inf); hi=np.full(n,np.inf)
    def b(i,l,h): lo[i]=l; hi[i]=h
    b(0,.3,.8); b(2,250,600)
    k=4
    for q in range(4):
        if q==1: k+=NK; continue
        b(k,1,5.5); b(k+1,.35,1.3); b(k+2,.35,1.3); lo[k+3:k+3+NK]=-.6; hi[k+3:k+3+NK]=.6; k+=3+NK
    lo[k:k+8]=1.1; hi[k:k+8]=3.5; k+=8; b(k,30,75); b(k+1,170,260); k+=2; m=len(CK)
    lo[k:k+m-2]=3; hi[k:k+m-2]=70; k+=m-2; lo[k:k+m]=0; hi[k:k+m]=60; k+=m; b(k,1.6,3.5); k+=1
    lo[k:]=[.3,.5,.06,.08]; hi[k:]=[.46,.7,.13,.16]; return lo,hi
if __name__=='__main__':
    p=x0() if len(sys.argv)<2 else np.load(sys.argv[1])
    for k in range(2):
        o=least_squares(resid,p,x_scale='jac',max_nfev=25,bounds=bounds()); p=o.x; print(k,o.cost,flush=True)
    np.save('fit.npy',p)
    r,s,cam,H,C,S=resid(p,True)
    for k,v in r.items(): print(k,'rms %.2f max %.2f'%(np.sqrt((v**2).mean()),np.abs(v).max()))
    print('yaw',np.degrees(s.yaw),'cam',s.cam,'exp',s.eu,s.el,s.ce,'can',s.c0,s.c1,'secs',p[-4:]); np.set_printoptions(precision=1,suppress=True)
    for n in('vw','zc','vt','vb','cw','cz'): print(n,getattr(s,n))

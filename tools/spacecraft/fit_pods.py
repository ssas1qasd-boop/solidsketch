"""Thruster pods: truncated-cone collars (radius Rt at the hull, Rb at the glowing face, height h), axis tilted; the far pods mirror the near ones."""
import numpy as np, json
from scipy.optimize import least_squares
from fit import *
p=np.load('fit.npy'); s=Ship(p); cam=Cam(s.yaw,s.cam); A=np.array
def ell(c,a,b,t,k=24):
    q=np.linspace(0,2*np.pi,k,endpoint=False); t=np.radians(t)
    return np.stack([c[0]+a*np.cos(q)*np.cos(t)-b*np.sin(q)*np.sin(t),c[1]+a*np.cos(q)*np.sin(t)+b*np.sin(q)*np.cos(t)],1)
T1=A([(294,544),(310,530),(330,523),(356,520.6),(378,523),(392,528),(402,536),(403.6,541)],float); G1=ell((349.5,553.5),39.6,15.5,-2)
T2=A([(452,557),(460,549),(480,541),(500,537),(520,535.4),(540,536.4),(550,541)],float); G2=ell((505,561.6),35.6,9.6,-12)
F1=A([(227,551),(236,562),(262,569),(290,573),(308,571),(313,566)],float); F2=A([(397,569),(404,575),(420,579),(440,581),(456,579),(466,575)],float)
F3=A([(550,558),(568,555),(588,548),(600,540),(602,537)],float)
def frame(ax,ay):
    n=np.array([np.tan(ax),np.tan(ay),-1.]); n/=np.linalg.norm(n); e=np.cross(n,[0,1,0.]); e/=np.linalg.norm(e); return n,e,np.cross(n,e)
Q=np.linspace(0,2*np.pi,73)
def circ(c,r,n,e,f): return c+r*(np.cos(Q)[:,None]*e+np.sin(Q)[:,None]*f)
def pod(v,mir=False):
    x,y,z,ax,ay,Rt,Rb,h=v; n,e,f=frame(ax,ay); c=np.array([x,y,z]); a=circ(c,Rt,n,e,f); b=circ(c+h*n,Rb,n,e,f)
    if mir: a=a*[1,-1,1]; b=b*[1,-1,1]
    return a,b
def outline(v,mir):  # lower envelope of the solid: hull of both circles
    import scipy.spatial as sp
    a,b=pod(v,mir); q=np.r_[cam(a),cam(b)]; h=q[sp.ConvexHull(q).vertices]; return np.r_[h,h[:1]]
def res(v,parts=False):
    v1,v2,v3=v[:8],v[8:16],v[16:]
    a1,b1=pod(v1); a2,b2=pod(v2)
    v3=np.r_[v3[0],0,v3[1],v3[2],0,v3[3:]]
    r=[lined(cam(a1),T1),lined(cam(b1),G1),lined(cam(a2),T2),lined(cam(b2),G2),lined(outline(v1,True),F1),lined(outline(v2,True),F2),lined(outline(v3,False),F3)]
    if parts: return r,v1,v2,v3
    pr=[ (w[2]-(s.belly(w[0],w[1])))*.35 for w in (v1,v2,v3)]
    pr+=[(v1[5]-v2[5])*.6,(v1[6]-v2[6])*.6,(v3[5]-v2[5])*.6,(v3[6]-v2[6])*.6,(v1[7]-v2[7])*.6,(v3[7]-v2[7])*.6,v1[4]-.35,v2[4]-.35]
    return np.r_[np.concatenate(r).ravel(),pr]
def solve(u,vq,y):  # rough start: x on the belly for a picture point
    from scipy.optimize import brentq
    return min(np.linspace(40,280,241),key=lambda x:abs(cam([x,y,s.belly(x,y)])[0]-u))
if __name__=='__main__':
    best=None
    for y in (25,32,40):
        x1,x2=solve(350,0,y),solve(505,0,y)
        v0=np.r_[x1,y,s.belly(x1,y),0,.3,25,18,6, x2,y,s.belly(x2,y),0.1,.3,25,18,6, 235,s.belly(235,0),.2,25,18,6]
        o=least_squares(res,v0,x_scale='jac',max_nfev=200)
        if best is None or o.cost<best.cost: best=o
    r,v1,v2,v3=res(best.x,True)
    for n,q in zip('top1 glow1 top2 glow2 far1 far2 tail'.split(),r): print(n,'rms %.2f max %.2f'%(np.sqrt((q**2).sum(1).mean()),np.sqrt((q**2).sum(1)).max()))
    np.set_printoptions(precision=2,suppress=True); print(v1,v2,v3,[s.belly(w[0],w[1]) for w in(v1,v2,v3)],sep='\n')
    np.save('pods.npy',np.array([v1,v2,v3]))

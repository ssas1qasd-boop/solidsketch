"""Parametric spacecraft. Ship frame (mm): x nose 0 -> tail 300, y = near side +, z up. Hull and canopy are lofts of super-ellipse stations."""
import numpy as np
from scipy.interpolate import PchipInterpolator, CubicSpline
from targets import *
L=300.
class Cam:
    def __init__(s,yaw,pos):           # pos: camera centre in ship frame rotated to view axes (right, fwd, up) of the ship middle
        s.yaw=yaw; s.pos=np.asarray(pos,float)
        c,n=np.cos(yaw),np.sin(yaw)
        s.r=np.array([c,n,0]); s.f0=np.array([n,-c,0]); s.u0=np.array([0,0,1.])
        p=np.arctan((HORIZON-CY)/F); s.pitch=p
        s.f=np.cos(p)*s.f0+np.sin(p)*s.u0; s.u=-np.sin(p)*s.f0+np.cos(p)*s.u0
        s.C=np.array([L/2,0,0])-s.pos[0]*s.r-s.pos[1]*s.f0-s.pos[2]*s.u0
    def __call__(s,P):
        Q=np.asarray(P)-s.C; d=Q@s.f
        return np.stack([CX+F*(Q@s.r)/d, CY-F*(Q@s.u)/d],-1)
KN=np.array([0,.12,.28,.45,.62,.80,1.])  # knots of the centre line and of the multipliers
NK=len(KN)
EK=np.array([0,.33,.66,1.])
def ex(v,X): return PchipInterpolator(EK,v)(np.clip(X,0,1))
def bell(v,X):
    """half width / height along the ship: x^a (1-x)^b (rounded ends) times exp(spline). v = log size, a, b, multipliers"""
    X=np.clip(X,0,1); a,b=v[1],v[2]; m=a/(a+b)
    return np.exp(v[0]+CubicSpline(KN,np.r_[v[3:]],bc_type='natural')(X))*(X/m)**a*((1-X)/(1-m))**b
CK=np.array([0,.03,.12,.27,.45,.62,.8,.95,1.])          # canopy knots
def spl(k,v,x): return PchipInterpolator(k,v)(x)
class Ship:
    def __init__(s,p):
        i=0
        def t(n):
            nonlocal i; v=p[i:i+n]; i+=n; return v
        s.yaw,=t(1); s.cam=t(3)
        s.vw=t(3+NK); s.zc=t(NK); s.vt=t(3+NK); s.vb=t(3+NK)
        s.eu=t(4); s.el=t(4); s.zc=s.zc-s.zc.mean()+0.
        s.c0,s.c1=t(2); s.cw=np.r_[0,np.abs(t(len(CK)-2)),0]; s.cz=t(len(CK)); s.ce,=t(1)
        s.n=i
    def mid(s,X): return CubicSpline(KN,s.zc,bc_type='natural')(X)
    # half-section exponents: y=w*cos^a, z=h*sin^b
    def hull(s,X,T):
        """X stations (0..1), T 0..2pi ; returns (nx,nt,3)"""
        w,ht,hb=[bell(v,X)[:,None] for v in (s.vw,s.vt,s.vb)]; zc=s.mid(X)[:,None]
        c,n=np.cos(T)[None],np.sin(T)[None]
        up=n>=0; e=np.where(up,ex(s.eu,X)[:,None],ex(s.el,X)[:,None])
        y=w*np.sign(c)*np.abs(c)**(2/e); h=np.where(up,ht,hb)
        z=zc+h*np.sign(n)*np.abs(n)**(2/e)
        return np.stack([np.broadcast_to((X*L)[:,None],y.shape),y,np.broadcast_to(z,y.shape)],-1)
    def deck(s,x,y):
        X=np.asarray(x)/L
        w,ht,zc=bell(s.vw,X),bell(s.vt,X),s.mid(X)
        q=np.clip(np.abs(y)/np.maximum(w,1e-6),0,1); e=ex(s.eu,X); return zc+ht*(1-q**e)**(1/e)
    def belly(s,x,y):
        X=np.asarray(x)/L
        w,hb,zc=bell(s.vw,X),bell(s.vb,X),s.mid(X)
        q=np.clip(np.abs(y)/np.maximum(w,1e-6),0,1); e=ex(s.el,X); return zc-hb*(1-q**e)**(1/e)
    def canopy(s,U,T):
        """U 0..1 along the canopy, T 0..pi; from the deck up to the crest"""
        x=s.c0+(s.c1-s.c0)*U; w=spl(CK,s.cw,U)[:,None]; H=np.abs(spl(CK,s.cz,U))[:,None]
        c,n=np.cos(T)[None],np.sin(T)[None]
        y=w*np.sign(c)*np.abs(c)**(2/s.ce)
        X=np.broadcast_to(x[:,None],y.shape); base=s.deck(X,y)
        top=s.deck(x,0*x)[:,None]+H; 
        b0=s.deck(x[:,None]*1.0,w)          # height of the base line
        z=b0+(top-b0)*np.abs(n)**(2/s.ce)
        return np.stack([X,y,np.maximum(z,base-.0)],-1)

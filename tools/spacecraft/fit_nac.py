"""Engine nacelle (blister on the rear deck) and tail fin."""
from cast import *
import json
B=lambda X,a,b:(np.clip(X,0,1)/(a/(a+b)))**a*((1-np.clip(X,0,1))/(b/(a+b)))**b
U=np.linspace(0,1,41); TT=np.linspace(0,np.pi,25)
def nac(v,U=U,TT=TT):
    """slanted front rim at xa + k*(z above deck) + m*(y-yc); half ellipse sections; tail closes on the deck at xb"""
    yc,sy,xa,xb,k,m,a0,a1,h0,h1,pa,ph,e=v
    y0=yc+sy*(U-.0); a=(a0+(a1-a0)*U*4*(1-U))*np.maximum(1-U**pa,0)**.5; h=(h0+(h1-h0)*U*4*(1-U))*np.maximum(1-U**ph,0)**.5
    c,n=np.cos(TT)[None],np.sin(TT)[None]
    Y=y0[:,None]+a[:,None]*np.sign(c)*np.abs(c)**(2/e); Hh=h[:,None]*np.abs(n)**(2/e)
    X=xa+(xb-xa)*U[:,None]+(1-U[:,None])*(k*Hh+m*(Y-y0[:,None]))
    xc=xa+(xb-xa)*U; base=s.deck(np.clip(X,1,299),Y)
    return np.stack([X,Y,base*0+s.deck(np.clip(xc,1,299),y0)[:,None]*np.abs(n)**.7+base*(1-np.abs(n)**.7)+Hh],-1)
def res(v,parts=False):
    N=nac(v); q=cam(N)
    r=[np.nan_to_num(cross(q,NACT[:,0],True)-NACT[:,1],nan=30)[:,None],lined(q[:,0],NACB),lined(q[0],NACO[:7])]
    if parts: return r
    return np.r_[np.concatenate([x.ravel() for x in r]),(v[1])*.03,(v[4]-.6)*.3,v[5]*.5,(v[9]-v[8])*.05,(v[7]-v[6])*.05,(v[12]-2)*2,(v[10]-2)*.3,(v[11]-2)*.3]
if __name__=='__main__':
    lo=[20,-60,140,240,-1,-1.2,6,6,5,5,1.,1.,1.6]; hi=[80,60,200,299,2.5,1.2,40,45,40,45,6,6,3]
    best=None
    for yc in(35,50,60):
        o=least_squares(res,[yc,-5,165,275,.6,0,18,20,18,20,2,2,2],bounds=(lo,hi),x_scale='jac',max_nfev=150)
        if best is None or o.cost<best.cost: best=o
    np.set_printoptions(precision=2,suppress=True); v=best.x; print(v)
    for n,q in zip(('top','base','rim'),res(v,True)): print(n,'rms %.2f max %.2f'%(np.sqrt((q**2).sum(1).mean()),np.sqrt((q**2).sum(1)).max()))
    np.save('nac.npy',v)
    m=nac(v)*[1,-1,1]; q=cam(m); xs=np.arange(400,640,15.); top=np.fmin(cross(cam(s.hull(X,T)),xs,True),cross(cam(s.canopy(CU,CT)),xs,True)); print('far mirror over silhouette',np.c_[xs,cross(q,xs,True),top].T)

"""The spacecraft as a list of the app's own steps, run on the app's geometry core. python3 build.py [part...] -> /tmp/w/b/*.bin, scene.json;
then node view.js /tmp/w/b/scene.json out.png draws it as the app does. Parts: ship pods lines grid land base."""
import json,sys,os,time
import core as K
from scene import *
from sections import sect
from fit_pods import frame
from fit_nac import nac
OUT='/tmp/w/b/'; os.makedirs(OUT,exist_ok=True)
WHITE,STEEL,DARK,GLOW=0xe8ebef,0xc9ced4,0x1f2328,0x35e6ff
B={}                                    # name -> [mesh, colour, wire]
def add(n,m,c=WHITE,wire=True): B[n]=[m,c,wire]
def cut(n,m): B[n][0]=K.boolean(B[n][0],m,1)
def scale(L,k): c=L.mean(0); return c+(L-c)*k
MIR=np.diag([1,-1,1,1.])
def closed(P,n=60):
    """a closed smooth line through the traced points, n points evenly spaced"""
    P=P[~np.isnan(P[:,0])]; P=np.r_[P,P[:1]]; t=np.r_[0,np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1))]
    return CubicSpline(t,P,bc_type='periodic')(np.linspace(0,t[-1],n,endpoint=False))
def pocket(L,out,deep,k):
    """a cutter for a sunk opening: the outline a little outside the skin, lofted to a k times smaller one, deep inside"""
    c=L.mean(0); n=np.linalg.svd(L-c)[2][2]; n*=np.sign(n@(cam.C-c)); return K.loft([L+n*out,scale(L,k)-n*deep],False),n
def ship():
    add('hull',K.loft([sect(v) for v in np.load(os.path.dirname(os.path.abspath(__file__))+'/sections.npy')]))
    for x in (108.4,165.5): B['hull'][0]=K.ring(B['hull'][0],[1,0,0],x,.7)
    T=np.linspace(0,np.pi,29); L=[]
    for u in (.004,.04,.12,.24,.38,.52,.66,.8,.92,.985):
        q=s.canopy(A([u]),T)[0]; w=abs(q[0,1]); b=q[0,2]-5-0*T[1:-1]; L.append(np.r_[q,np.c_[q[1:-1,0],q[1:-1,1][::-1],b][::4]])
    add('canopy',K.loft(L))
    for n in('win1','win2'): B['canopy'][0]=K.groove(B['canopy'][0],closed(surf(FE[n],True),70),1.0,True)
    lo,li=closed(surf(FE['lensO'])),closed(surf(FE['lensI']))
    c,n=pocket(lo,.6,0,1); K.lib.ss_mesh_free(c); cut('hull',K.loft([lo+n*2.5,lo-n*0.2,li-n*2.2],False)); cut('hull',K.loft([li+n*3,li-n*4.5],False))
    for k,dp in(('slotN',.7),('slotR',.9),('slotT',.9),('oval',.8),('oval2',1.5)): cut('hull',pocket(closed(surf(FE[k]),36),1.5,dp,.85)[0])
    B['hull'][0]=K.groove(B['hull'][0],surf(FE['slotL']),.9,False)
    v,vi=closed(surf(FE['vent']),48),closed(surf(FE['ventI']),48); c,n=pocket(v,3,2.5,.9); cut('hull',c)
    a,b=surf(FE['ventI'][[0,1]]); a2,b2=surf(FE['ventI'][[3,2]])
    for i,t in enumerate(np.linspace(.03,.97,16)):
        p,q=a+(b-a)*t,a2+(b2-a2)*t; e=(b-a)/np.linalg.norm(b-a)*.45; add(f'slat{i}',K.loft([A([p-e,p+e,q+e,q-e])-n*.4,A([p-e,p+e,q+e,q-e])-n*3],False),WHITE)
    # engine nacelle: rings along it, closed below the deck, the open intake hollowed
    v=np.load('nac.npy'); U=A([0,.06,.2,.4,.6,.78,.9,.97,.995]); TT=np.linspace(0,np.pi,21); N=nac(v,U,TT)
    def low(r,z=6): return np.r_[r,(r[1:-1][::-1]-[0,0,0])*[1,1,0]+[0,0,r[:,2].min()-z]]
    m=K.loft([low(r) for r in N])
    M=nac(v,A([0,.05,.2,.38]),TT); M[0]-=[3,0,0]; k=[.9,.88,.7,.3]; m=K.boolean(m,K.loft([low(scale(r,q),1) for r,q in zip(M,k)]),1)
    add('nacelle',m); add('nacelle2',K.xf(m,MIR))
    F0=plane(FIN,[0,1,0],0); F0=np.r_[F0,F0[-1:]-[0,0,14],F0[:1]-[0,0,14]]; add('fin',K.loft([F0+[0,1.5,0],F0-[0,1.5,0]],False))
def pods_():
    for i,(v,far) in enumerate([(pods[0],1),(pods[1],1),(pods[2],0)]):
        x,y,z,ax,ay,R,r,h=v; n,e,f=frame(ax,ay)
        L=[(0,-14),(R*.97,-14),(R,0),(R*.995,.6),(r*1.02,h),(r*.9,h+.25),(r*.86,h-.3),(r*.8,h-1),(r*.62,h-1.6),(0,h-1.6)]
        m=[('pod',K.revolve(L,[x,y,z],e,f,n),WHITE)]
        for j,(p,q,t) in enumerate([(.88,.79,.0),(.66,.62,-.9),(.52,.48,-.9),(.38,.33,-.9),(.18,.0,-.9)]):
            w=[(r*q,h-1.7),(r*p,h-1.7),(r*p,h+t),(r*q,h+t)]; m.append((f'ring{j}',K.revolve(w,[x,y,z],e,f,n),GLOW))
        for k,b,c in m:
            add(f'{k}_{i}',b,c)
            if far: add(f'{k}_{i}m',K.xf(b,MIR),c)
def lines():
    for i,(pod,k,L,Q) in enumerate(lines3()):
        t=[np.linalg.norm(L-q,axis=1).argmin()/(len(L)-1) for q in Q]
        r,th,sp={'m':(.75,4,4.),'t':(.32,1,1.2),'l':(.3,0,0.)}[k]
        add(f'line{i}',K.line(L,r,th,sp,f0,t),GLOW)
def grid_():
    for i,(a,b) in enumerate(grid()): add(f'grid{i}',K.line([a,b],.35 if i in(8,25) else .13),DARK,False)
def land():
    c=xyz(A([-HALF]),A([DNEAR]),A([GZ]))[0]; R=ridges3()
    add('land',K.terrain(c,r0*2*HALF,f0*(DFAR-DNEAR),110,66,30,[q for q,_ in R],[w for _,w in R],.45,3),STEEL)
def base():
    Rz=A([[np.cos(BANG),-np.sin(BANG)],[np.sin(BANG),np.cos(BANG)]])
    for nm,k,p,w,l,h in BASE:
        u,v=at(p); m=lambda x:mm(v,x); H,W,D=m(h),m(w),m(l); o=xyz(A([u]),A([v]),A([GZ]))[0]; Z=A([0,0,1.])
        X=r0*Rz[0,0]+f0*Rz[1,0]; Y=r0*Rz[0,1]+f0*Rz[1,1]
        rev=lambda L:K.revolve(L,o,A([1.,0,0]),A([0,1.,0]),Z)
        if k=='box': q=A([(-1,-1),(1,-1),(1,1),(-1,1)])/2.; q=o+q[:,:1]*W*X+q[:,1:]*D*Y; b=K.loft([q-Z*3,q+Z*H],False)
        elif k=='vault':
            t=np.linspace(0,np.pi,13); a=np.r_[[(W/2,-3)],np.c_[W/2*np.cos(t),H*np.sin(t)],[(-W/2,-3)]]; q=lambda s_:o+a[:,:1]*X+a[:,1:]*Z+s_*D/2*Y; b=K.loft([q(-1),q(1)],False)
        elif k=='dome': t=np.linspace(0,np.pi/2,7); b=rev([(0,-3),(W,-3)]+[(W*np.cos(a),H*.35+H*.65*np.sin(a)) for a in t[:-1]]+[(0,H)])
        elif k=='rocket': b=rev([(0,-3),(W*.7,-3),(W*.7,H*.1),(W,H*.18),(W,H*.65),(W*.6,H*.85),(0,H)])
        elif k=='tower': T=m(l); b=rev([(0,-3),(W,-3),(W*.8,H*.04),(T*1.1,H*.1),(T*.9,H*.62),(W*.62,H*.68),(W*.68,H*.74),(W*.5,H*.8),(T*.5,H*.83),(T*.18,H*.9),(0,H)])
        else: b=rev([(0,-3),(W,-3),(W,H),(0,H)])
        add('b_'+nm,b,STEEL)
PARTS=dict(ship=ship,pods=pods_,lines=lines,grid=grid_,land=land,base=base)
if __name__=='__main__':
    for n in sys.argv[1:] or PARTS: t=time.time(); PARTS[n](); print(n,'%.1f s'%(time.time()-t))
    bodies=[]; N=0
    for n,(m,c,w) in B.items():
        a=K.tris(m); a.astype(np.float32).tofile(OUT+n+'.bin'); N+=len(a)//18; bodies.append(dict(file=OUT+n+'.bin',color=c))
        if w and c!=GLOW: K.wires(m).astype(np.float32).tofile(OUT+n+'.w.bin'); bodies[-1]['wires']=OUT+n+'.w.bin'
    print(len(B),'bodies',N,'triangles')
    json.dump(dict(w=748,h=1152,eye=list(cam.C*K.FLIP),target=list((cam.C+cam.f*300)*K.FLIP),fov=float(np.degrees(2*np.arctan(576/F))),bodies=bodies),open(OUT+'scene.json','w'))

"""The spacecraft as a list of the app's own steps, run on the app's geometry core. python3 build.py [part...] -> /tmp/w/b/*.bin, scene.json;
then node view.js /tmp/w/b/scene.json out.png draws it as the app does. Parts: ship pods lines grid land base."""
import json,sys,os,time
import core as K
from scene import *
from sections import sect
from fit_pods import frame
from fit_nac import nac
OUT='/tmp/w/b/'; os.makedirs(OUT,exist_ok=True)
WHITE,STEEL,DARK,GLOW,GRAPH,BLUE=0xe8ebef,0xc9ced4,0x1f2328,0x35e6ff,0x5c6166,0x1f6f92
B={}                                    # name -> [mesh, colour, wire]
def add(n,m,c=WHITE,wire=True): B[n]=[m,c,wire]
def cut(n,m): B[n][0]=K.boolean(B[n][0],m,1)
def scale(L,k): c=L.mean(0); return c+(L-c)*k
MIR=np.diag([1,-1,1,1.])
def closed(P,n=60):
    """a closed smooth line through the traced points, n points evenly spaced"""
    P=P[~np.isnan(P[:,0])]; P=np.r_[P,P[:1]]; t=np.r_[0,np.cumsum(np.linalg.norm(np.diff(P,axis=0),axis=1))]
    return CubicSpline(t,P,bc_type='periodic')(np.linspace(0,t[-1],n,endpoint=False))
def cornered(P,n=60,it=3):
    """a closed line through the points with small round corners"""
    P=P[~np.isnan(P[:,0])]
    for k in range(it): N=np.roll(P,-1,0); f=.12 if k==0 else .25; P=np.stack([P+(N-P)*f,N-(N-P)*f],1).reshape(-1,3)
    Q=np.r_[P,P[:1]]; t=np.r_[0,np.cumsum(np.linalg.norm(np.diff(Q,axis=0),axis=1))]; return np.stack([np.interp(np.linspace(0,t[-1],n,endpoint=False),t,Q[:,i]) for i in range(3)],-1)
def pointed(P,i,j,n=14):
    """a closed line smooth but for two sharp ends, points i and j"""
    out=[]
    for q in (P[i:j+1],np.r_[P[j:],P[:i+1]]):
        t=np.r_[0,np.cumsum(np.linalg.norm(np.diff(q,axis=0),axis=1))]; out.append(CubicSpline(t,q)(np.linspace(0,t[-1],n,endpoint=False)))
    return np.concatenate(out)
def pocket(L,out,deep,k):
    """a cutter for a sunk opening: the outline a little outside the skin, lofted to a k times smaller one, deep inside"""
    c=L.mean(0); n=np.linalg.svd(L-c)[2][2]; n*=np.sign(n@(cam.C-c)); return K.loft([L+n*out,scale(L,k)-n*deep],False),n
def ship():
    add('hull',K.loft([sect(v) for v in np.load(os.path.dirname(os.path.abspath(__file__))+'/sections.npy')]))
    for x,w in ((108.4,.55),(165.5,.55),(167.4,.2)): B['hull'][0]=K.ring(B['hull'][0],[1,0,0],x,w)
    T=np.linspace(0,np.pi,21); L=[]
    for u in (.004,.06,.2,.4,.62,.82,.94,.985):
        q=s.canopy(A([u]),T)[0]; w=abs(q[0,1]); b=q[0,2]-5-0*T[1:-1]; L.append(np.r_[q,np.c_[q[1:-1,0],q[1:-1,1][::-1],b][::4]])
    add('canopy',K.loft(L))
    W=surf(FE['win1'],True); W=cornered(W,80,2)
    for P in (W,closed(surf(FE['win2'],True),60)):   # each window: a bold line and a thin one round it
        B['canopy'][0]=K.groove(B['canopy'][0],P,.5,True); c=P.mean(0); B['canopy'][0]=K.groove(B['canopy'][0],P+(P-c)/np.linalg.norm(P-c,axis=1)[:,None]*1.5,.2,True)
    lo,li=pointed(surf(FE['lensO']),0,6),pointed(surf(FE['lensI']),0,5)
    for P,w in((lo,.55),(scale(li,1.09),.3)): B['hull'][0]=K.groove(B['hull'][0],P,w,True)
    c,n=pocket(li,1,1,1); K.lib.ss_mesh_free(c); U,V=li[:15],np.r_[li[14:],li[:1]][::-1]; t=np.linspace(0,1,7)[:,None]    # the eye: quads across it
    e=[np.r_[[u+n*3],u+(v-u)*t-n*(2.4*np.sin(np.pi*np.clip(i/14,.06,.94))**.5*(1-t)+.15),[v+n*3]] for i,(u,v) in enumerate(zip(U,V))]; h=(V[7]-U[7])*.012; e[0][4:]+=h; e[-1][4:]+=h; cut('hull',K.loft(e,False))
    for k,dp in(('slotN',.7),('slotR',.9),('slotT',.9),('oval',.8),('oval2',1.5)): cut('hull',pocket(closed(surf(FE[k]),16) if 'oval' in k else cornered(surf(FE[k]),14,1),1.5,dp,.85)[0])
    B['hull'][0]=K.groove(B['hull'][0],surf(FE['slotL']),.9,False)
    px=lambda L:surf(A(L,float)); v=cornered(px([(417,504.6),(476,506.6),(536,509.8),(520,517),(502.5,522.6),(465,521.2),(428,518.6),(419,512)]),48,2)
    vi=px([(421,505.3),(520,509.4),(506,518.4),(429,515.6)]); c,n=pocket(v,3,.6,.985); cut('hull',c); vi=cornered(vi,40,2); cut('hull',pocket(vi,3,1.5,1)[0]); add('vent',K.loft([scale(vi,.995)-n*1.45,scale(vi,.995)-n*2.2],False),STEEL,False)
    B['hull'][0]=K.groove(B['hull'][0],scale(v,1.03),.3,True)
    for i,x in enumerate(np.linspace(442,513,15)):
        y=506.1+(x-441)*.045; r=min(1,(521.5-x)/9.) if x>512 else 1; p,q=px([(x,y),(x-10*r,y+10*r)]); e=px([(x+.45,y)])[0]-p; add(f'slat{i}',K.loft([A([p-e,p+e,q+e,q-e])-n*.9,A([p-e,p+e,q+e,q-e])-n*1.45],False),DARK,False)
    # engine nacelle: rings along it, closed below the deck, the open intake hollowed
    v=np.load('nac.npy'); U=A([0,.07,.18,.31,.44,.57,.7,.82,.92,.985]); TT=np.linspace(0,np.pi,9); N=nac(v,U,TT)
    def low(r,z=6): return np.r_[r,(r[1:-1][::-1]-[0,0,0])*[1,1,0]+[0,0,r[:,2].min()-z]]
    m=K.loft([low(r) for r in N],False)
    M=nac(v,A([0,.05,.2,.38]),TT); M[0]-=[3,0,0]; k=[.95,.93,.76,.4]; m=K.boolean(m,K.loft([low(scale(r,q),1) for r,q in zip(M,k)]),1)
    c=K.loft([low(scale(r,q-.02),1) for r,q in zip(M,k)]); T=np.eye(4); T[2,3]=.35; h=K.boolean(K.loft([low(scale(r,q),1) for r,q in zip(M,k)]),c,1); d=K.xf(K.boolean(c,B['hull'][0],2),T)
    for n_,b in(('intake',h),('deck',d)): add(n_,b,GRAPH); add(n_+'2',K.xf(b,MIR),GRAPH)
    add('nacelle',m); add('nacelle2',K.xf(m,MIR))
    F0=plane(FIN,[0,1,0],0); lo=np.r_[F0[:1]-[4,0,14],F0[:3]]; hi=np.r_[F0[-1:]+[2,0,-14],F0[::-1][:2]]; L=[]
    for z in np.linspace(F0[0,2]-10,F0[3,2]+.8,6):
        a=np.interp(z,lo[:,2],lo[:,0]); b=np.interp(z,hi[:,2],hi[:,0]); t=np.linspace(0,1,6); w=1.6*np.sin(np.pi*t)**.6
        L.append(np.r_[np.c_[a+(b-a)*t,w,0*t+z],np.c_[a+(b-a)*t,-w,0*t+z][1:-1][::-1]])
    add('fin',K.loft(L,False))
def pods_():
    for i,(v,far) in enumerate([(pods[0],1),(pods[1],1),(pods[2],0)]):
        x,y,z,ax,ay,R,r,h=v; n,e,f=frame(ax,ay)
        q=np.linspace(0,2*np.pi,32,endpoint=False); at=lambda rr,hh:A([x,y,z])+rr*(np.cos(q)[:,None]*e+np.sin(q)[:,None]*f)+hh*n
        d=h*1.25; rings=[(R*.95,-14),(R*.97,-.6),(R,.0),(r+(R-r)*.6,d*.9),(r+(R-r)*.45,d),(r*1.02,d*1.02)]
        m=[('pod',K.boolean(K.loft([at(*v_) for v_ in rings],False),K.loft([at(r*1.0,d-1.1),at(r*1.02,d*1.5)],False),1),WHITE)]
        w=[(0,d-1.6),(r*.99,d-1.6),(r*.99,d-1.),(0,d-1.)]; m.append(('well',K.revolve(w,[x,y,z],e,f,n),BLUE))
        for j,(p,q_) in enumerate([(.985,.84),(.76,.745),(.66,.64),(.52,.51),(.36,.345)]):
            w=[(r*q_,d-1.2),(r*p,d-1.2),(r*p,d-.4),(r*q_,d-.4)]; m.append((f'ring{j}',K.revolve(w,[x,y,z],e,f,n),GLOW if j in (0,2,4) else DARK))
        for k,b,c in m:
            add(f'{k}_{i}',b,c,k=='pod')
            if far: add(f'{k}_{i}m',K.xf(b,MIR),c,k=='pod')
def lines():
    for i,(pod,k,L,Q) in enumerate(lines3()):
        t=[np.linalg.norm(L-q,axis=1).argmin()/(len(L)-1) for q in Q]
        r,th,sp={'m':(.5,12,7.),'t':(.26,3,2.),'l':(.22,0,0.)}[k]
        add(f'line{i}',K.line(L,r,th,sp,f0,t),GLOW)
def grid_():
    for i,(a,b) in enumerate(grid()): add(f'grid{i}',K.line([a,b],.14 if i in(8,25) else .03),DARK,False)
def land():
    c=xyz(A([-HALF]),A([DNEAR]),A([GZ]))[0]; R=ridges3()
    add('land',K.terrain(c,r0*2*HALF,f0*(DFAR-DNEAR),320,250,30,[q for q,_ in R],[w for _,w in R],.55,3),STEEL)
    # the roads lie on the ground: every point is put on the terrain's own surface
    t=K.tris(B['land'][0],40.).reshape(-1,6)[:,:3]; t=t[t[:,2]>GZ-1]; from scipy.spatial import cKDTree; k=cKDTree(t[:,:2])
    for i,L in enumerate(roads3()):
        n=max(2,int(np.linalg.norm(np.diff(L,axis=0),axis=1).sum()/6)); s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(L,axis=0),axis=1))]; L=np.stack([np.interp(np.linspace(0,s[-1],n),s,c) for c in L.T],1)
        L[:,2]=t[k.query(L[:,:2]*K.FLIP[:2],k=8)[1],2].max(1)+.7; add(f'road{i}',K.line(L,.03),DARK,False)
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
        elif k=='flare': T=m(l); b=rev([(0,-3),(W,-3),(W,H*.12),(W*.72,H*.22),(T*1.35,H*.5),(T*1.05,H*.8),(T,H),(0,H)])
        else: b=rev([(0,-3),(W,-3),(W,H),(0,H)])
        add('b_'+nm,b,STEEL)
PARTS=dict(ship=ship,pods=pods_,lines=lines,grid=grid_,land=land,base=base)
if __name__=='__main__':
    for n in sys.argv[1:] or PARTS: t=time.time(); PARTS[n](); print(n,'%.1f s'%(time.time()-t))
    bodies=[]; N=0
    for n,(m,c,w) in B.items():
        a=K.tris(m,180. if c in(GLOW,DARK) else 40.); a.astype(np.float32).tofile(OUT+n+'.bin'); N+=len(a)//18; bodies.append(dict(file=OUT+n+'.bin',color=c))
        if c not in(GLOW,DARK): K.wires(m,'feature_edges').astype(np.float32).tofile(OUT+n+'.e.bin'); bodies[-1]['edges']=OUT+n+'.e.bin'
        if w and c!=GLOW: K.wires(m).astype(np.float32).tofile(OUT+n+'.w.bin'); bodies[-1]['wires']=OUT+n+'.w.bin'
    print(len(B),'bodies',N,'triangles')
    json.dump(dict(w=1182,h=1820,dp=648,eye=list(cam.C*K.FLIP),target=list((cam.C+cam.f*300)*K.FLIP),fov=float(np.degrees(2*np.arctan(576/F))),bodies=bodies),open(OUT+'scene.json','w'))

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
KEY={WHITE:0,STEEL:1,DARK:3,GLOW:6,GRAPH:7,BLUE:8}
def add(n,m,c=WHITE,wire=True):
    B[n]=[m,c,wire]
    if K.key(m) not in K.NM: return
    K.REC.append(f'name {K.nm(m)} {n}'); K.NM[K.key(m)]=n
    if c!=GLOW or n[:4]!='line': K.REC.append(f'paint2 {KEY[c]} {n}')
def say(t): K.REC.append('say '+t)
K.CAM=cam.C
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
def sink(n,P,deep,slope=.1): B[n][0]=K.opening(B[n][0],P,deep,slope)
def ship():
    say('1 · بدن المركبة: مقاطع مرسومة ثم Loft'); over()
    v=np.load(os.path.dirname(os.path.abspath(__file__))+'/sections.npy')[2:-2]; add('hull',K.loft([sect(q,48,np.pi/4) for q in v],True,True))
    say('2 · خطوط حول البدن: Groove · Around')
    for x,w in ((108.4,.2),(165.5,.2)): B['hull'][0]=K.ring(B['hull'][0],[1,0,0],x,w)
    T=np.linspace(0,np.pi,21); L=[]
    for u in (.004,.06,.2,.4,.62,.82,.94,.985):
        q=s.canopy(A([u]),T)[0]; w=abs(q[0,1]); b=q[0,2]-5-0*T[1:-1]; L.append(np.r_[q,np.c_[q[1:-1,0],q[1:-1,1][::-1],b][::4]])
    say('3 · قبة الكابينة: Loft'); over(0,500); add('canopy',K.loft(L))
    say('4 · الشبابيك: Groove بالإصبع')
    W=surf(FE['win1'],True); W=cornered(W,80,2)
    for P in (W,closed(surf(FE['win2'],True),60)):   # each window: a bold line and a thin one round it
        B['canopy'][0]=K.groove(B['canopy'][0],P,.2,True)
    say('5 · العين الجانبية: Groove ثم Subtract')
    lo,li=pointed(surf(FE['lensO']),0,6),pointed(surf(FE['lensI']),0,5)
    for P,w in((lo,.2),): B['hull'][0]=K.groove(B['hull'][0],P,w,True)
    c=li.mean(0); n=np.linalg.svd(li-c)[2][2]; n*=np.sign(n@(cam.C-c)); U,V=li[:15],np.r_[li[14:],li[:1]][::-1]; t=np.linspace(0,1,7)[:,None]    # the eye: quads across it
    ix=np.r_[.3,1:14,13.7]; U,V=[np.stack([np.interp(ix,np.arange(15),q[:,j]) for j in range(3)],1) for q in (U,V)]
    e=[np.r_[[u+n*3],u+(v-u)*t-n*(2.4*np.sin(np.pi*np.clip(i/14,.06,.94))**.5*(1-t)+.15),[v+n*3]] for i,(u,v) in enumerate(zip(U,V))]; cut('hull',K.loft(e,False))
    say('6 · الفتحات: Opening')
    for k,dp in(('slotN',.7),('slotR',.9),('slotT',.9),('oval',.8),('oval2',1.5)): sink('hull',closed(surf(FE[k]),24) if 'oval' in k else cornered(surf(FE[k]),24,1),dp,.15)
    B['hull'][0]=K.groove(B['hull'][0],surf(FE['slotL']),.9,False)
    px=lambda L:surf(A(L,float)); v=cornered(px([(417,504.6),(476,506.6),(536,509.8),(520,517),(502.5,522.6),(465,521.2),(428,518.6),(419,512)]),48,2)
    vi=px([(421,505.3),(520,509.4),(506,518.4),(429,515.6)]); c=v.mean(0); n=np.linalg.svd(v-c)[2][2]; n*=np.sign(n@(cam.C-c)); sink('hull',v,.6,.02); vi=cornered(vi,40,2); sink('hull',vi,.9,0); add('vent',K.loft([scale(vi,.995)-n*1.45,scale(vi,.995)-n*2.2],False),STEEL,False)
    B['hull'][0]=K.groove(B['hull'][0],scale(v,1.03),.15,True)
    say('7 · شرائح التهوية: Loft')
    for i,x in enumerate(np.linspace(442,513,15)):
        y=506.1+(x-441)*.045; r=min(1,(521.5-x)/9.) if x>512 else 1; p,q=px([(x,y),(x-10*r,y+10*r)]); e=px([(x+.45,y)])[0]-p; add(f'slat{i}',K.loft([A([p-e,p+e,q+e,q-e])-n*.9,A([p-e,p+e,q+e,q-e])-n*1.45],False),DARK,False)
    say('8 · المحرك: Loft ثم Subtract و Mirror'); over(-25,560)
    # engine nacelle: rings along it, closed below the deck, the open intake hollowed
    v=np.load('nac.npy'); U=A([0,.07,.18,.31,.44,.57,.7,.82,.92,.985]); TT=np.linspace(0,np.pi,13); N=nac(v,U,TT)
    def low(r,z=6): return np.r_[r,(r[1:-1][::-1]-[0,0,0])*[1,1,0]+[0,0,r[:,2].min()-z]]
    m=K.loft([low(r) for r in N],False)
    M=nac(v,A([0,.05,.2,.38]),TT); M[0]-=[3,0,0]; k=[.95,.93,.76,.4]; m=K.boolean(m,K.loft([low(scale(r,q),1) for r,q in zip(M,k)]),1)
    M[0]=nac(v,A([.012]),TT)[0]
    c=K.loft([low(scale(r,q-.07),1) for r,q in zip(M,k)]); T=np.eye(4); T[2,3]=1.; h=K.boolean(K.loft([low(scale(r,q),1) for r,q in zip(M,k)]),c,1,True); d=K.xf(K.boolean(c,B['hull'][0],2,True),T)
    for n_,b,c_ in(('intake',h,WHITE),('deck',d,GRAPH)): add(n_,b,c_); add(n_+'2',K.xf(b,MIR),c_)
    add('nacelle',m); add('nacelle2',K.xf(m,MIR))
    # the ramp into the intake: its edge as in the picture, 6 px over the deck
    q=lambda L:A(L,float)/7+[480,390]
    t=q([(-70,296),(-30,288),(10,277),(55,298),(100,320),(150,343),(200,365),(243,384),(285,402),(345,425)]); e=A([.4,2.6,5,6,6.4,6.4,6.2,5.8,5,2.])
    lo=px(q([(-66,306),(-12,322),(38,350),(82,378),(128,400),(180,420),(232,436),(280,449),(330,458),(385,460)])); hi=px(t+e[:,None]*[0,1])
    up=e*np.linalg.norm(hi-cam.C,axis=1)/F/.94
    mi=px((cam(lo)+cam(hi))/2); a=K.loft([A([b-[0,0,.5],m+[0,0,.3+z*.45],h+[0,0,z],h-[0,0,1.5]]) for b,m,h,z in list(zip(lo,mi,hi,up))[::3]],False); add('ramp',a); add('ramp2',K.xf(a,MIR))
    # the dark slot below it, on the picture's own rays just over the ramp
    a=px([(488,442.6),(495,442.4),(503,443.8),(511,446),(518,448.4)]); a=a+(cam.C-a)*(20/np.linalg.norm(cam.C-a,axis=1))[:,None]; w=A([.1,.55,.55,.35,.1]); a=K.loft([A([p+cam.u*s-cam.f*.1,p-cam.u*s-cam.f*.1,p-cam.u*s+cam.f*.2,p+cam.u*s+cam.f*.2]) for p,s in zip(a,w)],False); add('slot',a,DARK,False); add('slot2',K.xf(a,MIR),DARK,False)
    say('9 · الزعنفة: Loft'); over()
    F0=plane(FIN,[0,1,0],0); lo=np.r_[F0[:1]-[4,0,14],F0[:3]]; hi=np.r_[F0[-1:]+[2,0,-14],F0[::-1][:2]]; L=[]
    for z in np.linspace(F0[0,2]-10,F0[3,2]+.8,6):
        a=np.interp(z,lo[:,2],lo[:,0]); b=np.interp(z,hi[:,2],hi[:,0]); t=np.linspace(0,1,6); w=1.6*np.sin(np.pi*t)**.6
        L.append(np.r_[np.c_[a+(b-a)*t,w,0*t+z],np.c_[a+(b-a)*t,-w,0*t+z][1:-1][::-1]])
    add('fin',K.loft(L,False))
def pods_():
    say('10 · المحركات السفلية: Loft و Revolve و Mirror'); over(0,900,.05)
    fit=np.load('pods3.npy')
    for i,(v,far) in enumerate([(pods[0],1),(pods[1],1),(pods[2],0)]):
        if far: x,y,z,ax,ay,R,R1,h1,R2,h2,r,h=fit[i]
        else: x,y,z,ax,ay,R,r,h=v; R1,h1,R2,h2,h=R*.98,1.2,R*.88,h*1.1,h*1.35
        n,e,f=frame(ax,ay)
        q=np.linspace(0,2*np.pi,48,endpoint=False); at=lambda rr,hh:A([x,y,z])+rr*(np.cos(q)[:,None]*e+np.sin(q)[:,None]*f)+hh*n
        d=h; rings=[(R*.95,-14),(R*.985,-.8),(R,0),(R1,h1),((R1+R2)/2+.25,(h1+h2)/2+.1),(R2,h2),((R2+r)/2+.5,h2+(d-h2)*.72),(r*1.05,d+.05),(r*1.0,d)]
        m=[('pod',K.boolean(K.loft([at(*v_) for v_ in rings],False),K.loft([at(r*.99,d-1.1),at(r*1.01,d*1.5)],False),1),WHITE)]
        w=[(0,d-1.6),(r*.99,d-1.6),(r*.99,d-1.),(0,d-1.)]; m.append(('well',K.revolve(w,[x,y,z],e,f,n),BLUE))
        for j,(p,q_) in enumerate([(.985,.82),(.71,.695),(.61,.585),(.56,.55)]):
            w=[(r*q_,d-1.2),(r*p,d-1.2),(r*p,d-.4),(r*q_,d-.4)]; m.append((f'ring{j}',K.revolve(w,[x,y,z],e,f,n),GLOW if j in (0,2) else DARK))
        for k,b,c in m:
            add(f'{k}_{i}',b,c,k=='pod')
            if far: add(f'{k}_{i}m',K.xf(b,MIR),c,k=='pod')
def skin():
    """the picture's own line work, drawn on the bodies it lies on (Surface lines), and their mesh lines hidden (Clean lines)"""
    say('11 · خطوط السطح: Surface lines بالإصبع')
    d=np.load('traced.npz'); X,n,w=d['X'],d['n'],d['w']; on={k:b[0] for k,b in B.items() if b[1] in(WHITE,STEEL,GRAPH) and not k.endswith('2') and not (k.startswith('pod') and k.endswith('m')) and k!='vent'}; seen={k:b[0] for k,b in B.items() if not k.startswith('line')}
    who,P,face=K.rays(seen,cam.C,X,px=cam); names=list(seen); at=np.r_[0,np.cumsum(n)]; got={}
    for i in range(len(n)):
        r=range(at[i],at[i+1]); run=[]
        for j in list(r)+[None]:
            good=j is not None and who[j]>=0 and names[who[j]] in on and face[j]>.02
            if run and (not good or who[j]!=who[run[-1]] or np.linalg.norm(P[j]-P[run[-1]])>14*np.linalg.norm(X[j]-X[run[-1]])/F*np.linalg.norm(P[j]-cam.C)):
                q=P[run]
                if len(q)>1 and np.linalg.norm(np.diff(q,axis=0),axis=1).sum()>.9: got.setdefault(names[who[run[0]]],[]).append((q,w[i]))
                run=[]
            if good: run.append(j)
    for k,L in got.items():
        L.sort(key=lambda q:q[0][:,0].mean()); V={j:(lambda j=j,L=L:K.look(np.concatenate([q for q,_ in L[j:j+25]]))) for j in range(0,len(L),25)}
        add('ink_'+k,K.surface(B[k][0],[q for q,_ in L],[round(float(x),2) for _,x in L],V),DARK,False)
        if k+'2' in B or k+'m' in B: add('ink_'+k+'2',K.xf(B['ink_'+k][0],MIR),DARK,False)
    say('12 · إخفاء خطوط الشبكة: Clean lines'); over()
    for k,b in B.items():
        if b[1] in(WHITE,STEEL,GRAPH): b[0]=K.clean(b[0])
def view(name,eye,target,fov=45,ms=0): K.REC.append('cam '+K.f3(np.r_[A(eye,float)*K.FLIP,A(target,float)*K.FLIP])+' %g'%fov)
def over(turn=0,far=800.,up=.32):
    """the whole ship, from the picture's side turned by [turn] degrees"""
    c=A([150,0,5.]); e=(cam.C-c)*[1,1,0]; e/=np.linalg.norm(e); a=np.radians(turn); e=A([e[0]*np.cos(a)-e[1]*np.sin(a),e[0]*np.sin(a)+e[1]*np.cos(a),up]); view('',c+e/np.linalg.norm(e)*far,c)
def picture(): view('',cam.C,cam.C+cam.f*300,float(np.degrees(2*np.arctan(1170/(F*1080/683)))))   # the picture's own view, 683 px of it across the phone
def lines():
    look=K.Eye({n:b[0] for n,b in B.items()},cam.C); near=sorted([(x,y) for x in range(-14,15) for y in range(-14,15)],key=lambda q:q[0]**2+q[1]**2); picture()
    say('13 · خطوط المجال: Field line بالإصبع')
    for i,(pod,k,L,Q) in enumerate(lines3()):
        r,th,sp={'m':(.5,12,6.5),'t':(.24,3,2.),'l':(.22,1,.6),'a':(.3,4,2.5),'h':(.14,0,0.)}[k]
        # a line starts on its pod, where the finger touches it: on the light of the near ones, on the rim of the far ones
        px=L[0]; z=(px-cam.C)@cam.f; c0=PODC[pod]; h=None
        if pod[1]=='n':
            i_={'fn':0,'rn':1}[pod]; v=pods[i_]; n,e,f=frame(v[3],v[4]); w=(L[0]-c0)@cam.r; g=np.array([cam.r@e,cam.r@f]); u=(g[0]*e+g[1]*f)/np.linalg.norm(g)
            q=c0+n*(v[7]*1.25-1.)+u*np.clip(w*.72,-.8*v[6],.8*v[6]); h=look.hit(q); d=0 if h else 1; j=int(np.searchsorted(np.cumsum(np.linalg.norm(np.diff(L,axis=0),axis=1)),6.)); L=np.r_[[q],L[j:]]
            if abs(w)>v[6]*1.15 or not h or h[0][:3] not in('pod','rin','wel') or abs(h[1]/h[2]-1)>.17: h=None
        if h is None:
            for tol,y_,(x,y) in [(a,b,q) for a,b in(((.09,-9),(.17,-9),(.17,-4)) if k in 'ma' and pod[1]=='f' else ())+((.09,99),(.17,99)) for q in near]:
                if y>y_: continue
                q=px+(x*cam.r-y*cam.u)*z/F; h=look.hit(q)
                if h and h[0][:3] in('pod','rin','wel') and abs(h[1]/h[2]-1)<tol: break
            else: raise RuntimeError(f'line {i}: no pod at its start')
            if x or y: L=np.r_[[q],L]
        at=h[0]
        # the app lays a finger's line in the upright plane that faces the eye, through the point first touched: the same here
        s_=np.linspace(0,1,81); u_=np.r_[0,np.cumsum(np.linalg.norm(np.diff(L,axis=0),axis=1))]; L=np.stack([np.interp(s_*u_[-1],u_,x) for x in L.T],1)
        if pod[1]=='n' and k!='h':
            # the finger goes down on the upper lip of the pod's rim, the part nearest to the eye, and runs over the light: the line then passes in front of the lower rim
            z=(L[0]-cam.C)@cam.f; up=None; lit=False
            for y in range(1,60):
                q=L[0]+y*cam.u*z/F; g=look.hit(q); n_=g[0][:3] if g else ''
                if n_ in('rin','wel'): lit=True
                elif lit and n_=='pod': up=q; break
            if up is not None: L=np.r_[[up],L]; u_=np.r_[0,np.cumsum(np.linalg.norm(np.diff(L,axis=0),axis=1))]; L=np.stack([np.interp(s_*u_[-1],u_,x) for x in L.T],1)
        h=look.hit(L[0]); at=h[0]; d_=L-cam.C; p0=cam.C+d_[0]*h[1]/h[2]; n0=(p0-cam.C)*[1,1,0]; n0/=np.linalg.norm(n0); L=cam.C+d_*(((p0-cam.C)@n0)/(d_@n0))[:,None]
        u_=np.r_[0,np.cumsum(np.linalg.norm(np.diff(L,axis=0),axis=1))]; t=[u_[np.linalg.norm(np.cross(L-cam.C,(q-cam.C)/np.linalg.norm(q-cam.C)),axis=1).argmin()]/u_[-1] for q in Q]
        add(f'line{i}',K.line(L,r,th,sp,n0,t,at),GLOW)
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
PARTS=dict(ship=ship,pods=pods_,skin=skin,lines=lines,grid=grid_,land=land,base=base)
if __name__=='__main__':
    for n in sys.argv[1:] or PARTS: t=time.time(); PARTS[n](); print(n,'%.1f s'%(time.time()-t))
    bodies=[]; N=0
    for n,(m,c,w) in B.items():
        a=K.tris(m,180. if c in(GLOW,DARK) else 40.); a.astype(np.float32).tofile(OUT+n+'.bin'); N+=len(a)//18; bodies.append(dict(file=OUT+n+'.bin',color=c))
        if c not in(GLOW,DARK): K.wires(m,'feature_edges').astype(np.float32).tofile(OUT+n+'.e.bin'); bodies[-1]['edges']=OUT+n+'.e.bin'
        if w and c!=GLOW: K.wires(m).astype(np.float32).tofile(OUT+n+'.w.bin'); bodies[-1]['wires']=OUT+n+'.w.bin'
    print(len(B),'bodies',N,'triangles')
    # a field line's depth comes from the finger's own plane in the app: same picture, a little longer or shorter
    K.REC.append('ui-close'); picture(); K.REC+=['studio 1','say ']+[f'expect {n} {K.volume(m):.6g}'+' 20'*(n[:4]=='line') for n,(m,c,w) in B.items()]
    open(OUT+'recipe.txt','w').write('\n'.join(K.REC)+'\n'); print(len(K.REC),'recipe lines')
    json.dump(dict(w=1182,h=1820,dp=648,eye=list(cam.C*K.FLIP),target=list((cam.C+cam.f*300)*K.FLIP),fov=float(np.degrees(2*np.arctan(576/F))),bodies=bodies),open(OUT+'scene.json','w'))

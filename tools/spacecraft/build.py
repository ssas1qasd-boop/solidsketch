"""The spacecraft as a list of the app's own steps, run on the app's geometry core. python3 build.py [part...] -> /tmp/w/b/*.bin, scene.json;
then node view.js /tmp/w/b/scene.json out.png draws it as the app does. Parts: ship pods lines grid land base."""
import json,sys,os,time
import core as K
from scene import *
from sections import sect,props
import hand as H
from fit_pods import frame
from fit_nac import nac
OUT='/tmp/w/b/'; os.makedirs(OUT,exist_ok=True)
WHITE,STEEL,DARK,GLOW,GRAPH,BLUE,BAND,ICE,DEEP=0xe8ebef,0xc9ced4,0x1f2328,0x35e6ff,0x5c6166,0x1f6f92,0xeef0f3,0x5f9fb6,0x1b5468
B={}                                    # name -> [mesh, colour, wire]
KEY={WHITE:0,BAND:9,STEEL:1,DARK:3,GLOW:6,GRAPH:7,BLUE:8,ICE:10,DEEP:11}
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
mm_=lambda x:('%.1f'%x).rstrip('0').rstrip('.')
def on(P,pl,ar,en,corner=(),dims=(),m=None): q=pl.uv(A(P)*K.FLIP); return H.sketch(q if m is None else H.inside(B[m][0],q,pl,corner),pl,ar,en,corner,dims)   # P in the measuring frame
def where(pl): return ('x = %s' if pl.base=='Side' else 'z = %s' if pl.base=='Top' else 'y = %s')%mm_(pl.d)+(' · %s° / %s°'%(mm_(pl.tilt),mm_(pl.turn)) if pl.tilt or pl.turn else '')
def onto(q,pl):
    """picture points on a plane of the app, along the picture's own rays"""
    R=ray(q)*K.FLIP; o=cam.C*K.FLIP; return (o+R*(((pl.o-o)@pl.n)/(R@pl.n))[:,None])*K.FLIP
PR={int(k):v for k,v in json.load(open('profiles.json')).items()}   # the 65 measured profiles: plane, taps (the plane's own mm), corners
def pl_(k): p=PR[k]; return H.Plane(p['base'],p['d'],p['tilt'],p['turn'])
def P_(k,ar,en): return H.sketch(PR[k]['taps'],pl_(k),ar,en,PR[k]['corner'])
_mm=lambda w,u:' · '.join([w.split(' · ')[0]+' '+u]+w.split(' · ')[1:])
def group(r,ar,en): return [P_(k,f'{ar}: بروفايل {i+1} على {_mm(where(pl_(k)),"مم")}',f'{en} {i+1} of {len(r)} on plane {_mm(where(pl_(k)),"mm")}') for i,k in enumerate(r)]
def proj(k,body,kind,ar,en,**o):
    """one outline drawn on its page, then projected on the body, both sides"""
    q=P_(k,f'{ar} على {where(pl_(k))}',f'{en} on plane {_mm(where(pl_(k)),"mm")}'); n=o.get('width') if kind=='Groove' else o['depth']
    H.say(f'Project على الجسم: {kind} {n} مم',f'Project it onto the body: {kind} {n} mm'); over(0,300,.8 if PR[k]['base']=='Top' else .1); B[body][0]=H.project(B[body][0],[q],pl_(k),kind,**o)
def ship():
    over(); L=group(range(1,14),'البدن','Hull profile')
    H.say('البدن: Loft ناعم يعدّي على كل البروفايلات','Hull: smooth Loft through all the profiles'); over(); add('hull',H.loft(L,True,True))
    L=group(range(14,22),'الكابينة','Canopy profile'); H.say('الكابينة: Loft','Canopy: Loft'); over(0,500); add('canopy',H.loft(L))
    g=dict(width=.2); o=lambda d,s_: dict(depth=d,slope=s_)
    for k,b,kind,a,e,p in ((22,'canopy','Groove','الشباك الأمامي','Front window',g),(23,'canopy','Groove','الشباك الجانبي','Side window',g),
        (24,'hull','Groove','العين الجانبية: الحد الخارجي','Side eye: outer outline',g),(25,'hull','Opening','العين الجانبية: الحد الداخلي','Side eye: inner outline',o(1.,.25)),
        (26,'hull','Opening','فتحة التهوية: الحد الخارجي','Vent: outer outline',o(.6,.05)),(27,'hull','Opening','فتحة التهوية: الحد الداخلي','Vent: inner outline',o(.9,.05)),
        (28,'hull','Opening','الفتحة البيضاوية الخلفية','Rear oval opening',o(1.5,.05)),(29,'hull','Opening','الشق الأمامي','Front slot',o(.7,.15)),(30,'hull','Opening','الشق الخلفي','Rear slot',o(.9,.15)),
        (31,'hull','Opening','شق الذيل','Tail slot',o(.9,.15)),(32,'hull','Opening','الفتحة البيضاوية العلوية','Upper oval opening',o(.8,.15)),(33,'hull','Opening','الشق الطويل تحت الكابينة','Long slit under the canopy',o(.5,.05)),
        (34,'hull','Opening','الشق تحت فتحة السحب','Slit under the intake',o(.5,.05)),(35,'hull','Groove','وصلة البدن الأمامية','Front hull seam',g),(36,'hull','Groove','وصلة البدن الخلفية','Rear hull seam',g)): proj(k,b,kind,a,e,**p)
    # upper engine: its sections; a duct through seven sections is the cutter, a dark lining is what stays inside
    ks=range(37,44)
    L=group(ks,'المحرك العلوي','Upper engine profile'); H.say('المحرك العلوي: Loft','Upper engine: Loft'); over(-25,560); add('nacelle',H.loft(L))
    L=group(range(44,51),'مجرى السحب','Intake duct section'); H.say('المجرى: Loft مستقيم، ده قالب القطع','Intake duct: straight Loft, this is the cutter'); c=H.loft(L,False); K.NM[K.key(c)]='cutter'; K.REC.append('name %s cutter'%('b%d'%K._n[0]))
    L=group(range(51,57),'بطانة المجرى','Duct lining section'); H.say('البطانة: Loft مستقيم','Duct lining: straight Loft'); add('intake',H.loft(L,False),STEEL)
    H.say('Subtract: تفريغ المجرى من المحرك والبطانة والبدن','Subtract the duct from the engine, the lining and the hull'); cm=K.xf(c,MIR); h=B['hull'][0]; n=B['nacelle'][0]; i=B['intake'][0]
    n=K.boolean(n,c,1,True); i=K.boolean(i,c,1,True); h=K.boolean(h,c,1,True); h=K.boolean(h,cm,1)
    n=K.boolean(n,i,1,True); h=K.boolean(h,i,1,True); K.REC.append('gone cutter'); B['nacelle'][0]=n; B['intake'][0]=i
    H.say('Mirror للناحية التانية','Mirror to the other side')
    for k in('nacelle','intake'): add(k+'2',K.xf(B[k][0],MIR),B[k][1])
    B['hull'][0]=K.boolean(h,B['intake2'][0],1,True)
    L=group(range(57,61),'الزعنفة','Fin profile'); H.say('الزعنفة: Loft مستقيم','Fin: straight Loft'); over(); add('fin',H.loft(L,False))
def glass():
    """thin panes in the openings: a slice of the hull under the outline, lifted .3 mm off the opening's bottom"""
    for name,k,c,ar,en in (('lens',25,STEEL,'زجاج العين الجانبية','Side eye pane'),('port',32,STEEL,'زجاج الفتحة العلوية','Upper oval pane'),('belly',28,STEEL,'زجاج الفتحة الخلفية','Rear oval pane')):
        base=PR[k]['base']; p0=H.Plane(base,0); T=A(PR[k]['taps']); co=PR[k]['corner']; t=(H.cast(B['hull'][0],p0.at(H.curve(T,co)),p0.n)-p0.o)@p0.n; M=[]; u=T.mean(0)+(T-T.mean(0))*.985
        for z in (np.floor(t.min())-3,np.ceil(t.max())+2):
            pl=H.Plane(base,z); M.append(H.sketch(u,pl,f'{ar} على {where(pl)}',f'{en} on {where(pl)}',co))
        H.say(f'{ar}: Loft ثم Intersect مع البدن',f'{en}: Loft, then Intersect with the hull'); over(); m=H.loft(M,False); m=K.boolean(m,B['hull'][0],2,True)
        S=np.eye(4); S[:3,3]=p0.n*.3; add(name,K.xf(m,S),c); add(name+'2',K.xf(B[name][0],MIR),c)
def pods_():
    for (n_,ar,en),k in zip((('0','الأمامي القريب','Front near'),('1','الخلفي القريب','Rear near'),('2','الذيل','Tail'),('0m','الأمامي البعيد','Front far'),('1m','الخلفي البعيد','Rear far')),range(61,66)):
        p=PR[k]; pl=pl_(k); t=A(p['taps']); ax=t[0]-t[10]; ax/=np.linalg.norm(ax); x,y,z=pl.at((t[0]+ax*((t[7]-t[0])@ax))[None])[0]   # the middle of the rim
        H.say(f'المحرك السفلي {ar}: المركز x = {x:.1f} ، y = {y:.1f} ، z = {z:.1f}',f'{en} engine: centre x = {x:.1f}, y = {y:.1f}, z = {z:.1f}'); H.go(pl)
        S=[(t,p['corner'],True)]+[(A(q),(0,1,2,3),True) for _,q in p['rings']]; H.page(pl,S,f'المحرك السفلي {ar}',f'{en} lower engine'); a0,b0=t[0],t[10]
        q=H.taps(*S[0][:2]); H.say('Revolve حوالين المحور 360°','Revolve 360° round the axis'); add('pod_'+n_,H.turned(q,pl,a0,b0),BAND if k<63 else STEEL)
        H.say('قاع الإضاءة والحلقات: Revolve لكل واحدة','Glow floor and rings: Revolve each one')
        for j,(s_,(c,_)) in enumerate(zip(S[1:],p['rings'])): q=H.taps(*s_[:2]); add(('ring%d_'%(j-1) if j else 'well_')+n_,H.turned(q,pl,a0,b0),dict(blue=BLUE,glow=ICE,dark=DEEP)[c],False)
        H.quiet(['drop'])
def unseen(got):
    """mesh lines for the far side and the back, from the traced ones on (unseen.py)"""
    from unseen import lines as net,tri
    T={k:K.tris(b[0]).reshape(-1,6)[:,:3]*K.FLIP for k,b in B.items() if b[1] in(WHITE,STEEL,BAND) and k[:4] not in('lens','port','bell')}; sg=float(np.sign(cam.C[1])); out={}
    E3=np.eye(3)
    for k,M,st,al,half,sq in (('hull',E3,np.r_[2.5,6,11,17,np.arange(25,300,8.5),300],26,sg,1),('canopy',E3,np.arange(38,231,8.5),14,sg,1),('nacelle',E3,np.arange(169,247,7.5),22,0,1),('fin',E3[[2,0,1]],np.arange(41,69,5.),14,0,1)):
        P=np.concatenate([q for q,_ in got.get(k,[])] or [np.zeros((1,3))-999]); P=np.r_[P,P*[1,-1,1]] if half else P
        out[k]=net(T[k],M,st,al,P,P,[tri(t) for n,t in T.items() if n!=k],half,5.,sq)
    for n_,k in zip(('0','1','2','0m','1m'),range(61,66)):
        t=A(PR[k]['taps']); ax=t[0]-t[10]; pl=pl_(k); o,a=pl.at(np.array([t[10],t[0]]))*K.FLIP; a=a-o; h=np.linalg.norm(a); a/=h; u=np.cross(a,[0,1.,0]); u/=np.linalg.norm(u); M=np.array([a,u,np.cross(a,u)])
        z=(pl.at(t)*K.FLIP)@a; zs=np.sort([z[3]+(z[7]-z[3])*q for q in (.12,.55,.95)]); name='pod_'+n_; P=np.concatenate([q for q,_ in got.get(name,[])] or [np.zeros((1,3))-999])
        out[name]=net(T[name],M,zs,30,P,P,[tri(t) for n,t in T.items() if n!=name],0,3.,1)
    return {k:v for k,v in out.items() if v}
def skin():
    """the picture's own line work, drawn on the bodies it lies on (Surface lines), and their mesh lines hidden (Clean lines)"""
    K.REC.append('tidy')
    H.say('خطوط السطح: ارسم كل خط بصباعك','Surface lines: draw each line with a finger')
    d=np.load('traced.npz'); X,n,w=d['X'],d['n'],np.minimum(d['w'],.3)
    # the slats of the vent, from its lower edge up to its upper one
    S=[np.linspace((432.5+71*t,514.2+3*t),(441+78*t,505.6+3.6*t),5) for t in np.linspace(0,1,17)]; X=np.concatenate([X]+S); n=np.r_[n,[5]*17]; w=np.r_[w,[.24]*17]
    on={k:b[0] for k,b in B.items() if b[1] in(WHITE,STEEL,GRAPH,BAND) and (k=='pod_2' or not k.endswith('2'))}; seen={k:b[0] for k,b in B.items() if not k.startswith('line')}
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
    if os.environ.get('NOINK'): got={}
    else: far=unseen(got); far.pop('pod_2',None)
    from shots import Shots
    S_=Shots({k:b[0] for k,b in B.items() if not k.startswith('line')},cam.C)
    for k,L in got.items():
        L.sort(key=lambda q:q[0][:,0].mean())
        add('ink_'+k,K.surface(B[k][0],*S_.plan(k,[q for q,_ in L],[round(float(x),2) for _,x in L],True)),DARK,False)
        if k in far:   # the sides the picture does not show
            H.say('تكملة الخطوط على الجنب التاني والضهر','The same lines carried on over the far side and the back')
            L=sorted(far[k],key=lambda q:q.mean(0)@[1,.2,.1]); add('mesh_'+k,K.surface(B[k][0],*S_.plan(k,L,[.1]*len(L))),DARK,False)
            if k+'2' in B or k in('hull','canopy'): add('mesh_'+k+'2',K.xf(B['mesh_'+k][0],MIR),DARK,False)
        if k+'2' in B or k in('hull','canopy'): add('ink_'+k+'2',K.xf(B['ink_'+k][0],MIR),DARK,False)
    H.say('إخفاء خطوط الشبكة: Clean lines','Clean lines: hide the mesh lines'); over()
    for k,b in B.items():
        if b[1] in(WHITE,STEEL,GRAPH,BAND): b[0]=K.clean(b[0])
def view(name,eye,target,fov=45,ms=0): K.REC.append('cam '+K.f3(np.r_[A(eye,float)*K.FLIP,A(target,float)*K.FLIP])+' %g'%fov)
def over(turn=0,far=800.,up=.32):
    """the whole ship, from the picture's side turned by [turn] degrees"""
    c=A([150,0,5.]); e=(cam.C-c)*[1,1,0]; e/=np.linalg.norm(e); a=np.radians(turn); e=A([e[0]*np.cos(a)-e[1]*np.sin(a),e[0]*np.sin(a)+e[1]*np.cos(a),up]); view('',c+e/np.linalg.norm(e)*far,c)
def picture(): view('',cam.C,cam.C+cam.f*300,float(np.degrees(2*np.arctan(1170/(F*1080/683)))))   # the picture's own view, 683 px of it across the phone
def lines():
    look=K.Eye({n:b[0] for n,b in B.items()},cam.C); near=sorted([(x,y) for x in range(-14,15) for y in range(-14,15)],key=lambda q:q[0]**2+q[1]**2); picture()
    H.say('خطوط المجال: Field line بصباعك من المحرك','Field line: draw each one from its engine')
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
PARTS=dict(ship=ship,pods=pods_,glass=glass,skin=skin,lines=lines,grid=grid_,land=land,base=base)
if __name__=='__main__':
    for n in sys.argv[1:] or PARTS: t=time.time(); PARTS[n](); print(n,'%.1f s'%(time.time()-t))
    bodies=[]; N=0
    for n,(m,c,w) in B.items():
        a=K.tris(m,180. if c in(GLOW,DARK) else 40.); a.astype(np.float32).tofile(OUT+n+'.bin'); N+=len(a)//18; bodies.append(dict(file=OUT+n+'.bin',color=c))
        if c not in(GLOW,DARK): K.wires(m,'feature_edges').astype(np.float32).tofile(OUT+n+'.e.bin'); bodies[-1]['edges']=OUT+n+'.e.bin'
        if w and c!=GLOW: K.wires(m).astype(np.float32).tofile(OUT+n+'.w.bin'); bodies[-1]['wires']=OUT+n+'.w.bin'
    print(len(B),'bodies',N,'triangles')
    # a field line's depth comes from the finger's own plane in the app: same picture, a little longer or shorter
    trim=lambda n:K.volume(K.ok(K.lib.ss_boolean(B[n][0],B['pod_'+n[6:]][0],1)))  # the lip's line crosses this ring's: the app takes the part outside the engine's body
    def vol(n):  # thin lines: the two sides' own volumes differ by the triangles they lie on, so a pair is held to its middle
        t=[K.volume(B[x][0]) for x in (n.rstrip('2'),n.rstrip('2')+'2') if x in B] if n[:4] in('ink_','mesh') and not n.startswith(('ink_pod','mesh_pod')) else []
        return sum(t)/len(t) if len(t)==2 else trim(n) if n.startswith('ring5_') else K.volume(B[n][0])
    H.finish(); K.REC.insert(0,'pdf reference.pdf'); K.REC+=['ui-close','tidy','hide']; picture(); K.REC+=['studio 1','say المركبة كاملة|The finished ship','cam -190 -560 190 150 0 8 45','orbit 360 24','cam -150 -520 -70 150 0 5 45','orbit 360 24']; picture(); K.REC+=['say ']+[f'expect {n} {vol(n):.6g}'+(' 20' if n[:4]=='line' else ' 10' if n[:4] in('ink_','mesh') else '') for n,(m,c,w) in B.items()]
    open(OUT+'recipe.txt','w').write('\n'.join(K.REC)+'\n'); print(len(K.REC),'recipe lines')
    json.dump(dict(w=1182,h=1820,dp=648,eye=list(cam.C*K.FLIP),target=list((cam.C+cam.f*300)*K.FLIP),fov=float(np.degrees(2*np.arctan(576/F))),bodies=bodies),open(OUT+'scene.json','w'))

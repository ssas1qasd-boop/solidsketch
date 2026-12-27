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
WHITE,STEEL,DARK,GLOW,GRAPH,BLUE,BAND=0xe8ebef,0xc9ced4,0x1f2328,0x35e6ff,0x5c6166,0x1f6f92,0xeef0f3
B={}                                    # name -> [mesh, colour, wire]
KEY={WHITE:0,BAND:9,STEEL:1,DARK:3,GLOW:6,GRAPH:7,BLUE:8}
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
HULLX=[1,3,8,18,35,60,97,140,195,245,275,291,298]
RIM=A([(808,695),(828,665),(848,610),(858,550),(852,495),(825,445),(775,412),(710,400),(640,411),(560,434),(480,463),(398,497)],float)/10+[440,380]
MOUTH=A([(803,680),(825,625),(838,570),(838,515),(815,470),(770,435),(710,420),(640,428),(560,445),(480,470),(413,500),(460,545),(530,585),(610,625),(690,655),(760,672)],float)/10+[440,380]
DEEP=float(os.environ.get('DEEP','22'))
def ship():
    over(); L=[]
    for k,x in enumerate(HULLX):
        pl=H.Plane('Side',x); L.append(on(sect(np.r_[x,props(np.r_[x])[0]],20,0),pl,f'البدن: بروفايل {k+1} على مستوى x = {x} مم',f'Hull profile {k+1} of {len(HULLX)} on plane x = {x} mm',(0,10)))
    H.say('البدن: Loft ناعم يعدّي على كل البروفايلات','Hull: smooth Loft through all the profiles'); over(); add('hull',H.loft(L,True,True))
    H.say('خطين حوالين البدن عند x = 108.4 و 165.5','Two grooves round the hull at x = 108.4 and 165.5')
    for x,w in ((108.4,.2),(165.5,.2)): B['hull'][0]=K.ring(B['hull'][0],[1,0,0],x,w)
    T=np.linspace(0,np.pi,9); L=[]
    for k,u in enumerate((.004,.06,.2,.4,.62,.82,.94,.985)):
        q=s.canopy(A([u]),T)[0]; q[:,0]=q[0,0]; w=abs(q[0,1]); b=q[0,2]-5; pl=H.Plane('Side',q[0,0]); L.append(on(np.r_[q,[[q[0,0],-w*np.sign(q[0,1]),b],[q[0,0],w*np.sign(q[0,1]),b]]],pl,f'الكابينة: بروفايل {k+1} على {where(pl)} مم',f'Canopy profile {k+1} of 8 on plane {where(pl)} mm',(0,8,9,10)))
    H.say('الكابينة: Loft','Canopy: Loft'); over(0,500); add('canopy',H.loft(L))
    F_=H.Plane('Front',120); T_=H.Plane('Top',80)
    W=[on(surf(FE[k],True),F_,a,e,m='canopy') for k,a,e in (('win1','الشباك الأمامي على مستوى قدام المركبة y = 120','Front window, plane y = 120 mm'),('win2','الشباك الجانبي على نفس المستوى','Side window, same plane'))]
    H.say('إسقاط الشبابيك على الكابينة: Groove ثم Project','Project the windows onto the canopy: Groove 0.2 mm'); over(0,300); B['canopy'][0]=H.project(B['canopy'][0],W,F_,'Groove',width=.2)
    lo=on(surf(FE['lensO']),F_,'العين الجانبية: الحد الخارجي','Side eye: outer outline',(0,6),m='hull')
    H.say('Project للحد الخارجي: Groove','Project the outer outline: Groove 0.2 mm'); over(0,300,.1); B['hull'][0]=H.project(B['hull'][0],[lo],F_,'Groove',width=.2)
    li=on(surf(FE['lensI']),F_,'العين الجانبية: الحد الداخلي','Side eye: inner outline',(0,5),m='hull')
    H.say('Project للحد الداخلي: Opening عمق 1','Project the inner outline: Opening 1 mm deep'); over(0,300,.1); B['hull'][0]=H.project(B['hull'][0],[li],F_,'Opening',depth=1.,slope=.25)
    px=lambda L:surf(A(L,float)); v=px([(417,504.6),(476,506.6),(536,509.8),(520,517),(502.5,522.6),(465,521.2),(428,518.6),(419,512)]); vi=px([(421,505.3),(520,509.4),(506,518.4),(429,515.6)])
    for P,co,dp,a,e in ((v,(2,),.6,'فتحة التهوية: الحد الخارجي','Vent: outer outline'),(vi,(0,1,2,3),.9,'فتحة التهوية: الحد الداخلي','Vent: inner outline'),(surf(FE['oval2']),(),.7,'الفتحة البيضاوية الخلفية','Rear oval opening')):
        q=on(P,F_,a,e,co,m='hull'); H.say(f'Project: Opening عمق {dp}',f'Project it: Opening {dp} mm deep'); over(0,300,.1); B['hull'][0]=H.project(B['hull'][0],[q],F_,'Opening',depth=dp,slope=.05)
    for k,dp,co,a,e in (('slotN',.7,range(5),'الشق الأمامي','Front slot'),('slotR',.9,range(4),'الشق الخلفي','Rear slot'),('slotT',.9,range(4),'شق الذيل','Tail slot'),('oval',.8,(),'الفتحة البيضاوية العلوية','Upper oval opening')):
        q=on(surf(FE[k]),T_,a+' على مستوى z = 80',e+' on plane z = 80 mm',co,m='hull'); H.say(f'Project: Opening عمق {dp}',f'Project it: Opening {dp} mm deep'); over(0,300,.8); B['hull'][0]=H.project(B['hull'][0],[q],T_,'Opening',depth=dp,slope=.15)
    # engine nacelle: the rim of its intake as in the picture, then its sections; the mouth is one outline at two distances
    v=np.load('nac.npy'); TT=np.linspace(0,np.pi,61); N=nac(v,A([0.,.2,.42,.64,.82,.93,.985]),TT)
    bs=surf(RIM[:1])[0]; tp=surf(RIM[-1:],True)[0]; R_=ray(RIM[7:8])[0]; top=cam.C+R_*((N[0][30,1]-cam.C[1])/R_[1]); P0=A([bs,tp,top]); n0=np.cross(P0[1]-P0[0],P0[2]-P0[0]); n0*=np.sign(n0[0])/np.linalg.norm(n0); P0=np.r_[P0,P0-n0*0]
    fp=H.plane_of(P0*K.FLIP,'Side'); L=[]
    for k,r in enumerate(N):
        pl=fp if k==0 else H.plane_of(r*K.FLIP,'Side'); q=onto(RIM,pl) if k==0 else r; a=H.spread(pl.uv(q*K.FLIP),9,False); z=a[:,1].min()-6; a=np.r_[a,[[a[-1,0],z],[a[0,0],z]]]
        L.append(H.sketch(a,pl,f'جسم المحرك العلوي: بروفايل {k+1} على {where(pl)}',f'Upper engine profile {k+1} of {len(N)} on {where(pl)}',(0,8,9,10)))
    H.say('جسم المحرك العلوي: Loft','Upper engine: Loft'); over(-25,560); add('nacelle',H.loft(L))
    M=[]
    # the bottom starts at the mouth's front tip and runs deeper to the back, so the engine is hollow from every side
    e=onto(MOUTH,fp)*K.FLIP; i=np.argmin(cam(e*K.FLIP)[:,0]); bk=H.Plane('Side',0,fp.tilt,fp.turn+DEEP); D=[round((e[i]@bk.n+g)/bk.n[0],1) for g in (0,1.5,3)]; back=[H.Plane('Side',d,fp.tilt,fp.turn+DEEP) for d in D]
    print('intake depth %.1f..%.1f mm'%tuple(np.sort([(p_-q_)@fp.n for p_,q_ in zip(onto(MOUTH,back[0])*K.FLIP,e)])[[0,-1]]))
    for k,(pl,a) in enumerate(((back[1],'جوه'),(H.Plane('Side',fp.d-4,fp.tilt,fp.turn),'بره'))):
        M.append(H.sketch(pl.uv(onto(MOUTH,pl)*K.FLIP),pl,f'فتحة السحب {a} الحافة على {where(pl)}',f'Intake mouth {k+1} of 2 on {where(pl)}',(0,10)))
    print('mouth',fp.key())
    H.say('Loft يعمل قالب القطع','Loft makes the cutter'); c=H.loft(M); K.NM[K.key(c)]='cutter'; K.REC.append('name %s cutter'%('b%d'%K._n[0]))
    M=[M[1]]; pl=back[0]; M.append(H.sketch(pl.uv(onto(MOUTH,pl)*K.FLIP),pl,f'قاع الفتحة على {where(pl)}',f'Bottom of the mouth on {where(pl)}',(0,10)))
    q=back[2]; M=[H.sketch(q.uv(onto(MOUTH,q)*K.FLIP),q,f'وش القاع على {where(q)}',f'Face of the bottom on {where(q)}',(0,10)),M[1]]
    H.say('Loft للقاع','Loft the bottom'); add('intake',H.loft(M),STEEL)
    H.say('Subtract: تفريغ فتحة السحب','Subtract: hollow the intake'); m=K.boolean(B['nacelle'][0],c,1,True); m=K.boolean(m,B['intake'][0],1,True); B['nacelle'][0]=m
    H.say('Mirror للناحية التانية','Mirror to the other side')
    for k in('cutter',): pass
    h=B['hull'][0]; h=K.boolean(h,c,1,True); cm=K.xf(c,MIR); B['hull'][0]=K.boolean(h,cm,1); K.REC.append('gone cutter')
    for k in('nacelle','intake'): add(k+'2',K.xf(B[k][0],MIR),B[k][1])
    F0=plane(FIN,[0,1,0],0); lo=np.r_[F0[:1]-[4,0,14],F0[:3]]; hi=np.r_[F0[-1:]+[2,0,-14],F0[::-1][:2]]; L=[]
    for k,z in enumerate(np.linspace(np.round(F0[0,2]-10),np.round(F0[3,2]+.8,1),4)):
        z=round(z,1); a=np.interp(z,lo[:,2],lo[:,0]); b=np.interp(z,hi[:,2],hi[:,0]); t=A([0,.12,.35,.65,.88,1]); w=1.6*np.sin(np.pi*t)**.6
        pl=H.Plane('Top',z); L.append(on(np.r_[np.c_[a+(b-a)*t,w,0*t+z],np.c_[a+(b-a)*t,-w,0*t+z][1:-1][::-1]],pl,f'الزعنفة: بروفايل {k+1} على {where(pl)}',f'Fin profile {k+1} of 4 on {where(pl)}',(0,5)))
    H.say('الزعنفة: Loft','Fin: Loft'); over(); add('fin',H.loft(L,False))
def glass():
    """thin panes in the openings: a slice of the hull under the outline, lifted .3 mm off the opening's bottom"""
    for name,P,base,c,ar,en in (('lens',FE['lensI'],'Front',STEEL,'زجاج العين الجانبية','Side eye pane'),('port',FE['oval'],'Top',STEEL,'زجاج الفتحة العلوية','Upper oval pane'),('belly',FE['oval2'],'Front',STEEL,'زجاج الفتحة الخلفية','Rear oval pane')):
        q=surf(P)*K.FLIP; ax=1 if base=='Front' else 2; p0=H.Plane(base,0); t=(q-p0.o)@p0.n; M=[]
        for z in (np.floor(t.min())-3,np.ceil(t.max())+2):
            pl=H.Plane(base,z); u=pl.uv(q); u=u.mean(0)+(u-u.mean(0))*.985; M.append(H.sketch(u,pl,f'{ar} على {where(pl)}',f'{en} on {where(pl)}'))
        H.say(f'{ar}: Loft ثم Intersect مع البدن',f'{en}: Loft, then Intersect with the hull'); over(); m=H.loft(M,False); m=K.boolean(m,B['hull'][0],2,True)
        S=np.eye(4); S[:3,3]=(p0.n if base=='Top' else -np.sign((q*K.FLIP)[:,1].mean())*A([0,1,0.]))*.3; add(name,K.xf(m,S),c); add(name+'2',K.xf(B[name][0],MIR),c)
def pods_():
    fit=np.load('pods3.npy'); names=('الأمامي','الخلفي','الذيل'); en=('Front','Rear','Tail')
    for i,(v,far) in enumerate([(pods[0],1),(pods[1],1),(pods[2],0)]):
        if far: x,y,z,ax,ay,R,R1,h1,R2,h2,r,h=fit[i]
        else: x,y,z,ax,ay,R,r,h=v; R1,h1,R2,h2,h=R*.98,1.2,R*.88,h*1.1,h*1.35
        n,_e,_f=frame(ax,ay); n=n*K.FLIP; o=A([x,y,z])*K.FLIP; d=h
        # an upright plane that holds the engine's axis: only tilted
        _,fv,fn=map(A,H.BASE['Front']); tilt=np.degrees(np.arctan((n@fn)/(n@fv))); pl=H.Plane('Front',0,round(2*tilt)/2); pl=H.Plane('Front',round(((o-pl.o)@pl.n)/(pl.n@H.BASE['Front'][2]),1),pl.tilt)
        c=pl.uv(o); ax_=A([n@pl.u,n@pl.v]); ax_/=np.linalg.norm(ax_); out=A([-ax_[1],ax_[0]]); out*=np.sign(out[0]); at=lambda L:c+A(L)[:,:1]*out+A(L)[:,1:]*ax_
        prof=[(0,d-1.1),(r*.99,d-1.1),(r,d),((R2+r)/2+.5,h2+(d-h2)*.72),(R2,h2),((R1+R2)/2+.25,(h1+h2)/2+.1),(R1,h1),(R,0),(R*.965,-.5),(R*.9,-14),(0,-14)]
        if len(H.PAGES)+1 in H.FIT:   # the measured outline: its own axis, mouth and depths
            t=A(H.FIT[len(H.PAGES)+1]); ax_=t[0]-t[10]; ax_/=np.linalg.norm(ax_); out=A([-ax_[1],ax_[0]]); out*=np.sign(out[0]); c=t[0]+ax_*((t[7]-t[0])@ax_); d=(t[0]-c)@ax_+1.1; r=(t[2]-c)@out; prof=[((q-c)@out,(q-c)@ax_) for q in t]; x,y,z=pl.at(c[None])[0]*K.FLIP
        H.say(f'المحرك السفلي {names[i]}: المركز x = {x:.1f} ، y = {y:.1f} ، z = {z:.1f}',f'{en[i]} engine: centre x = {x:.1f}, y = {y:.1f}, z = {z:.1f}'); H.go(pl)
        rings=[('well',(.25/r,.98),d-1.0,d-.7,BLUE)]+[(f'ring{j}',(q_,p),d-.6,d-.2,GLOW if j in(0,3) else DARK) for j,(p,q_) in enumerate([(.975,.80),(.755,.735),(.63,.61),(.585,.555),(.47,.455),(.30,.285)])]
        S=[(at(prof),(0,1,2,4,6,7,9,10),True)]+[(at([(a*r,lo),(b*r,lo),(b*r,hi),(a*r,hi)]),(0,1,2,3),True) for _k,(a,b),lo,hi,_c in rings]
        S=[(np.round(q,1),k,c_) for q,k,c_ in S]; H.page(pl,S,f'المحرك {names[i]}',f'{en[i]} engine'); a0,b0=S[0][0][0],S[0][0][-1]
        q=H.taps(S[0][0],S[0][1]); H.say('Revolve حوالين المحور 360°','Revolve 360° round the axis'); add(f'pod_{i}',H.turned(q,pl,a0,b0),BAND if far else STEEL)
        H.say('قاع الإضاءة والحلقات: Revolve لكل واحدة','Glow floor and rings: Revolve each one')
        for (k,_,_,_,c_),t in zip(rings,S[1:]): q=H.taps(t[0],t[1]); add(f'{k}_{i}',H.turned(q,pl,a0,b0),c_,False)
        H.quiet(['drop']); H.ON[0]=None
        if far:
            H.say('Mirror للناحية التانية','Mirror to the other side'); over(0,900,.05)
            for k in ['pod']+[q[0] for q in rings]: add(f'{k}_{i}m',K.xf(B[f'{k}_{i}'][0],MIR),STEEL if k=='pod' else B[f'{k}_{i}'][1],k=='pod')
def skin():
    """the picture's own line work, drawn on the bodies it lies on (Surface lines), and their mesh lines hidden (Clean lines)"""
    say('11 · خطوط السطح: Surface lines بالإصبع')
    d=np.load('traced.npz'); X,n,w=d['X'],d['n'],np.minimum(d['w'],.3)
    # the slats of the vent, from its lower edge up to its upper one
    S=[np.linspace((431+80*t,515.4+2.5*t),(425+97*t,505.9+3.6*t),5) for t in np.linspace(0,1,17)]; X=np.concatenate([X]+S); n=np.r_[n,[5]*17]; w=np.r_[w,[.13]*17]
    on={k:b[0] for k,b in B.items() if b[1] in(WHITE,STEEL,GRAPH,BAND) and not k.endswith('2') and not (k.startswith('pod') and k.endswith('m')) and k!='vent'}; seen={k:b[0] for k,b in B.items() if not k.startswith('line')}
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
    for k,L in got.items():
        L.sort(key=lambda q:q[0][:,0].mean()); V={j:(lambda j=j,L=L:K.look(np.concatenate([q for q,_ in L[j:j+25]]))) for j in range(0,len(L),25)}
        add('ink_'+k,K.surface(B[k][0],[q for q,_ in L],[round(float(x),2) for _,x in L],V),DARK,False)
        if k+'2' in B or k+'m' in B: add('ink_'+k+'2',K.xf(B['ink_'+k][0],MIR),DARK,False)
    say('12 · إخفاء خطوط الشبكة: Clean lines'); over()
    for k,b in B.items():
        if b[1] in(WHITE,STEEL,GRAPH,BAND): b[0]=K.clean(b[0])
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
    H.finish(); K.REC.insert(0,'pdf reference.pdf'); K.REC.append('ui-close'); picture(); K.REC+=['studio 1','say ']+[f'expect {n} {K.volume(m):.6g}'+' 20'*(n[:4]=='line') for n,(m,c,w) in B.items()]
    open(OUT+'recipe.txt','w').write('\n'.join(K.REC)+'\n'); print(len(K.REC),'recipe lines')
    json.dump(dict(w=1182,h=1820,dp=648,eye=list(cam.C*K.FLIP),target=list((cam.C+cam.f*300)*K.FLIP),fov=float(np.degrees(2*np.arctan(576/F))),bodies=bodies),open(OUT+'scene.json','w'))

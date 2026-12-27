"""The build drawn by hand: every profile is a page of the reference PDF on a plane at a typed distance, traced over with taps (Curve),
then Make profile. sketch() writes the finger's steps and the page, and gives back the profile's points just as the app keeps them."""
import json, os, numpy as np, core as K
A=np.array
BASE=dict(Top=A([[1,0,0],[0,1,0],[0,0,1.]]),Front=A([[1,0,0],[0,0,1],[0,-1,0.]]),Side=A([[0,1,0],[0,0,1],[1,0,0.]]))
CHIP=dict(Top='Top (horizontal)',Front='Front (elevation)',Side='Side (elevation)'); AR=dict(Top='الأفقي',Front='الأمامي',Side='الجانبي')
FRONT=6  # the PDF's sheets before the first profile
PAGES=[]; STEP=[0]; ON=[None]
class Plane:
    def __init__(s,base,d=0.,tilt=0.,turn=0.):
        s.base,s.d,s.tilt,s.turn=base,round(float(d),1),round(float(tilt),1),round(float(turn),1); u,v,n=BASE[base]; a,b=np.radians([s.tilt,s.turn]); s.o=n*s.d
        s.v=v*np.cos(a)+n*np.sin(a); m=n*np.cos(a)-v*np.sin(a); s.u=u*np.cos(b)-m*np.sin(b); s.n=m*np.cos(b)+u*np.sin(b)
    def key(s): return s.base,s.d,s.tilt,s.turn
    def uv(s,P): P=np.asarray(P,float)-s.o; return np.stack([P@s.u,P@s.v],-1)
    def at(s,q): q=np.asarray(q,float); return s.o+q[...,:1]*s.u+q[...,1:]*s.v
def plane_of(P,base,flat=False):
    """the plane of the app nearest to the points (app's frame), its numbers rounded: distance .5 mm, angles .5 degrees"""
    c=P.mean(0); u,v,n0=BASE[base]; n=np.linalg.svd(P-c,full_matrices=False)[2][2]; n=n*np.sign(n@n0) if not flat else n0
    r=lambda x:round(2*x)/2; tilt=r(np.degrees(np.arctan2(-(n@v),n@n0))); turn=r(np.degrees(np.arcsin(np.clip(n@u,-1,1)))); q=Plane(base,0,tilt,turn); return Plane(base,r(c@q.n/(q.n@n0)),tilt,turn)
def curve(p,corner=(),closed=True):
    """SketchOps.curve: the smooth line through the taps, 4 pieces a span, straight between two corners"""
    p=np.asarray(p,float); n=len(p); m=n if closed else n-1; N=lambda i:p[i%n]; h=[max(1e-9,np.hypot(*(N(i+1)-p[i]))**.5) for i in range(m)]
    sharp=lambda i:i%n in corner or (not closed and i in(0,n-1)); sl=lambda s:(N(s+1)-p[s])/h[s]
    def mid(i): a,b=(i-1)%m,i%m; x,y=sl(a),sl(b); return x-(x*h[a]+y*h[b])/(h[a]+h[b])+y
    o=[]
    for s in range(m):
        a,b=p[s],N(s+1); o.append(a)
        if sharp(s) and sharp(s+1): continue
        e=sl(s); m1=None if sharp(s+1) else mid(s+1); m0=1.5*e-m1/2 if sharp(s) else mid(s); m2=1.5*e-m0/2 if m1 is None else m1
        for k in(1,2,3): t=k/4; o.append((2*t**3-3*t*t+1)*a+(t**3-2*t*t+t)*h[s]*m0+(3*t*t-2*t**3)*b+(t**3-t*t)*h[s]*m2)
    return np.array(o if closed else o+[p[-1]])
def spread(P,n,closed=True):
    """n points evenly along the line P"""
    Q=np.r_[P,P[:1]] if closed else P; s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(Q,axis=0),axis=1))]; t=np.linspace(0,s[-1],n,endpoint=not closed); return np.stack([np.interp(t,s,Q[:,i]) for i in range(Q.shape[1])],1)
def say(ar,en): STEP[0]+=1; K.REC.append(f'say {STEP[0]}/#|{ar}|{en}')
def go(pl,img=None):
    """the finger opens the plane: its base, then the typed distance and angles, Sketch"""
    if ON[0]==pl.key(): return
    R=K.REC; R.append('fold 0')
    if ON[0] is not None: R.append('chip Change plane')
    R.append('chip '+CHIP[pl.base])
    if pl.d or pl.tilt or pl.turn:
        R.append('chip Offset plane'); R.append('type Distance=%g'%pl.d)
        if pl.tilt: R.append('type Tilt °=%g'%pl.tilt)
        if pl.turn: R.append('type Turn °=%g'%pl.turn)
        R.append('chip Sketch')
    ON[0]=pl.key()
def page(pl,shapes,ar,en,dims=()):
    """a page of the PDF: shapes = [(taps, corners, closed)]; its paper is laid with its centre on (cu, cv) of the plane"""
    q=np.concatenate([curve(*s) for s in shapes]); lo,hi=q.min(0),q.max(0); size=np.maximum(np.ceil((hi-lo+[56,56])/10)*10,[120,100]); c=np.round((lo+hi)/2/5)*5
    c[np.abs(c)+(hi-lo)/2+24<size/2]=0
    for k in(0,1):
        if (hi-lo)[k]/2+abs(((lo+hi)/2)[k])+26<=size[k]/2+8: c[k]=0
    PAGES.append(dict(no=len(PAGES)+1,plane=pl,shapes=shapes,ar=ar,en=en,size=size,centre=c,dims=dims)); R=K.REC; R.append('chip Image*')
    R+=['chip Page ›']*(1 if len(PAGES)>1 else FRONT)
    if c[0]: R.append('type Move across=%g'%c[0])
    if c[1]: R.append('type Move up=%g'%c[1])
    R.append('chip Done')
def taps(T,corner=(),closed=True,frame=True):
    T=np.round(np.asarray(T,float),1); q=curve(T,corner,closed); R=K.REC; R+=['fold 0','chip Curve','fold 1']
    if frame: lo,hi=q.min(0),q.max(0); m=(hi-lo)*.06+2; R.append('frame %.1f %.1f %.1f %.1f'%(*(lo-m),*(hi+m)))
    R.append('taps '+' '.join('%g,%g%s'%(*p,',c' if i in corner else '') for i,p in enumerate(T))); return q
FIT={int(k):v for k,v in json.load(open('fitted.json')).items() if int(k) in eval(os.environ.get('FIT','range(99)'))}   # taps moved until the outline lands on the picture's (the owner's drawing set), by page
def sketch(T,pl,ar,en,corner=(),dims=(),caption=True):
    """one profile on its own page: T taps in the plane's u,v. -> its points, app's frame"""
    T=np.round(np.asarray(FIT.get(len(PAGES)+1,T),float),1)
    if caption: say(ar,en)
    go(pl); page(pl,[(T,tuple(corner),True)],ar,en,dims); q=taps(T,corner); K.REC+=['fold 0','chip Make profile']; return pl.at(K.region(np.round(q,6)))
def quiet(L): K.REC+=L
def loft(L,smooth=True,ends=False):
    """Loft through the profiles there are, then they go"""
    R=K.REC; R+=['fold 0','tapprofiles','chip Loft','chip '+('Smooth' if smooth else 'Straight')]
    if ends: R.append('chip Round ends')
    p=np.concatenate(L).ravel(); n=(K.C.c_int*len(L))(*map(len,L)); m=K.call(K.lib.ss_loft,K._(p),n,len(L),int(smooth)+2*ends)
    K.born(m,'chip Apply'); R.append('made '+K.nm(m)); return m
def turned(q,pl,a,b):
    """Revolve of the closed taps q round the line a-b of the same page (both already drawn on it)"""
    a,b=np.round(A([a,b]),1); d=(b-a)/np.linalg.norm(b-a); r=A([d[1],-d[0]]); q=K.region(np.round(q,6)); s=np.sign(((q-a)@r).mean()); r=r*s
    loop=np.stack([(q-a)@r,(q-a)@d],1); loop[np.abs(loop)<1e-9]=0; o,D,E=pl.at(a),d[0]*pl.u+d[1]*pl.v,r[0]*pl.u+r[1]*pl.v
    m=K.call(K.lib.ss_revolve,K._(K.num(loop)),len(loop),360.,0.,K._(K.num(o)),K._(K.num(E)),K._(K.num(np.cross(D,E))),K._(K.num(D)))
    K.REC+=['fold 0','chip Revolve','tapplane %.2f,%.2f'%tuple(a+(b-a)*.4)]; K.born(m,'chip Done'); K.REC.append('made '+K.nm(m)); return m
def cast(m,W,n,ask=False):
    """SceneRules.projected: the closed line W straight along the plane's normal n onto the body, both in the app's frame"""
    T=K.tris(m).reshape(-1,3,6)[:,:,:3]; bb=T.reshape(-1,3); step=np.linalg.norm(np.ptp(bb,axis=0))/400; Q=[]
    for a,b in zip(W,np.roll(W,-1,0)): k=max(1,int(np.ceil(np.linalg.norm(b-a)/step))); Q+=[a+(b-a)*j/k for j in range(k)]
    e,f=T[:,1]-T[:,0],T[:,2]-T[:,0]; d=-n; h=np.cross(d,f); D=(e*h).sum(1); D[np.abs(D)<1e-12]=1e-12; out=[]
    for q in Q:
        w=q+1e4*n-T[:,0]; u=(w*h).sum(1)/D; c=np.cross(w,e); v=(c@d)/D; t=(f*c).sum(1)/D; k=(u>=-1e-9)&(v>=-1e-9)&(u+v<=1+1e-9)
        if ask: out.append(k.any()); continue
        if not k.any(): raise RuntimeError('the outline does not lie over the body')
        out.append(q+1e4*n+d*t[k].min())
    return (A(Q),A(out)) if ask else A(out)
def inside(m,P,pl,corner=()):
    """taps whose curve lies wholly over the body, seen along the plane's normal: the ones over the edge come in a little"""
    P=np.round(P,1); n=pl.n if pl.d>=0 else -pl.n; c=P.mean(0)
    for _ in range(40):
        W=pl.at(curve(P,corner,True)); Q,k=cast(m,W,n,True); k=k.astype(bool)
        if k.all(): return P
        B=pl.uv(Q[~k])
        for i in {int(np.argmin(np.linalg.norm(P-b,axis=1))) for b in B}: P[i]=np.round(P[i]+(c-P[i])*min(.3/np.linalg.norm(c-P[i]),1),1)
    raise RuntimeError('the outline does not come inside')
def project(m,L,pl,kind,both=True,width=.2,depth=1.,slope=.1):
    """Project the profiles L (drawn on pl) as a Groove or an Opening, on both sides of the ship"""
    R=K.REC; name=K.nm(m); R+=['fold 0','tapbody %s 2'%name,'chip '+kind]
    if kind=='Groove': R.append('type Width=%g'%width)
    else: R+=['type Depth=%g'%depth,'type Wall slope %%=%g'%(100*slope)]
    if both: R.append('chip Both sides')
    n=pl.n if (pl.d>=0) else -pl.n
    for W in [cast(m,w,n) for w in L]:
        for q in (W,W*[1,-1,1]) if both else (W,):
            p=K.num(q); m=K.call(K.lib.ss_mesh_groove,m,K._(p),len(q),1,float(width)) if kind=='Groove' else K.call(K.lib.ss_mesh_opening,m,K._(p),len(q),float(depth),float(slope))
    K.born(m,'chip Project*',name); R+=['chip Done','drop']; return m
def finish():
    for i,l in enumerate(K.REC): K.REC[i]=l.replace('/#|','/%d|'%STEP[0],1)

"""The build drawn by hand: every profile is a page of the reference PDF on a plane at a typed distance, traced over with taps (Curve),
then Make profile. sketch() writes the finger's steps and the page, and gives back the profile's points just as the app keeps them."""
import numpy as np, core as K
A=np.array
BASE=dict(Top=A([[1,0,0],[0,1,0],[0,0,1.]]),Front=A([[1,0,0],[0,0,1],[0,-1,0.]]),Side=A([[0,1,0],[0,0,1],[1,0,0.]]))
CHIP=dict(Top='Top (horizontal)',Front='Front (elevation)',Side='Side (elevation)'); AR=dict(Top='الأفقي',Front='الأمامي',Side='الجانبي')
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
    if len(PAGES)>1: R.append('chip Page ›')
    if c[0]: R.append('type Move across=%g'%c[0])
    if c[1]: R.append('type Move up=%g'%c[1])
    R.append('chip Done')
def taps(T,corner=(),closed=True,frame=True):
    T=np.round(np.asarray(T,float),1); q=curve(T,corner,closed); R=K.REC; R+=['fold 0','chip Curve','fold 1']
    if frame: lo,hi=q.min(0),q.max(0); m=(hi-lo)*.06+2; R.append('frame %.1f %.1f %.1f %.1f'%(*(lo-m),*(hi+m)))
    R.append('taps '+' '.join('%g,%g%s'%(*p,',c' if i in corner else '') for i,p in enumerate(T))); return q
def sketch(T,pl,ar,en,corner=(),dims=(),caption=True):
    """one profile on its own page: T taps in the plane's u,v. -> its points, app's frame"""
    T=np.round(np.asarray(T,float),1)
    if caption: say(ar,en)
    go(pl); page(pl,[(T,tuple(corner),True)],ar,en,dims); q=taps(T,corner); K.REC+=['fold 0','chip Make profile']; return pl.at(K.region(np.round(q,6)))
def pick(): K.REC+=['fold 0','tapprofiles']
def loft(L,smooth=True,ends=False):
    pick(); R=K.REC; R.append('chip Loft'); R.append('chip '+('Smooth' if smooth else 'Straight'))
    if ends: R.append('chip Round ends')
    p=np.concatenate(L).ravel(); n=(K.C.c_int*len(L))(*map(len,L)); m=K.call(K.lib.ss_loft,K._(p),n,len(L),int(smooth)+2*ends)
    K.born(m,'chip Apply'); R.append('made '+K.nm(m)); R+=['tapprofiles','chip Delete']; ON[0]=ON[0]; return m
def finish():
    for i,l in enumerate(K.REC): K.REC[i]=l.replace('/#|','/%d|'%STEP[0],1)

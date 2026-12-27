"""The app's own geometry core (sscore) from Python: SS_LIB = the shared library built for this machine."""
import ctypes as C, os, numpy as np
lib=C.CDLL(os.environ.get('SS_LIB','/tmp/w/ss.so')); P=C.c_void_p; D=C.POINTER(C.c_double); I=C.POINTER(C.c_int); S=C.c_char_p; d=C.c_double; i=C.c_int
for n,r,a in [('ss_box',P,[d]*6),('ss_cylinder',P,[d]*5+[i]),('ss_boolean',P,[P,P,i]),('ss_mesh_transform',P,[P,D]),('ss_last_error',S,[]),
 ('ss_revolve',P,[D,i,d,d,D,D,D,D,S,i]),('ss_loft',P,[D,I,i,i,S,i]),('ss_mesh_render_data',C.POINTER(C.c_float),[P,d,I]),('ss_free',None,[P]),
 ('ss_mesh_feature_edges',C.POINTER(C.c_float),[P,I]),('ss_mesh_wire_data',C.POINTER(C.c_float),[P,I]),('ss_mesh_opening',P,[P,D,i,d,d,S,i]),('ss_mesh_free',None,[P]),('ss_mesh_smooth',P,[P,d,i,S,i]),('ss_field_line',P,[D,i,d,i,d,D,D,i,S,i]),
 ('ss_terrain',P,[D,D,D,i,i,d,D,I,D,i,d,C.c_uint,S,i]),('ss_mesh_groove',P,[P,D,i,i,d,S,i]),('ss_mesh_ring_groove',P,[P,D,d,d,S,i]),('ss_surface_lines',P,[P,D,I,D,i,S,i]),('ss_mesh_clean',P,[P,d,S,i]),
 ('ss_sketch_new',P,[]),('ss_sketch_free',None,[P]),('ss_sketch_add_line',i,[P,d,d,d,d,i]),('ss_sketch_regions',P,[P]),('ss_regions_free',None,[P]),('ss_regions_count',i,[P]),('ss_region_loop',i,[P,i,i,D,i])]:
    f=getattr(lib,n); f.restype=r; f.argtypes=a
_=lambda a:np.ascontiguousarray(a,float).ravel().ctypes.data_as(D)
def ok(m,e=None):
    if not m: raise RuntimeError((e.value if e is not None and e.value else lib.ss_last_error() or b'refused').decode())
    return m
def call(f,*a): e=C.create_string_buffer(256); return ok(f(*a,e,256),e)
FLIP=np.array([1,-1,1.])   # the measuring frame has y toward the viewer; the app's Y goes the other way (right-handed)
def num(a): return np.ascontiguousarray(a,float).ravel()
def hold(a): return num(np.asarray(a,float).reshape(-1,3)*FLIP)
# The recipe (docs/SCENE-TOOLS.md, "Replaying a build"): every step is also written as one line of the app's own commands.
REC=[]; NM={}; _n=[0]
f3=lambda v:' '.join(('%.3f'%x).rstrip('0').rstrip('.') for x in np.asarray(v,float).ravel()); f6=lambda v:' '.join('%.7g'%x for x in np.asarray(v,float).ravel())
def key(m): return C.cast(m,C.c_void_p).value
def born(m,line,name=None):
    """m is the result of the step [line]; a new body gets the next name, '@' in the line"""
    if name is None: _n[0]+=1; name='b%d'%_n[0]
    NM[key(m)]=name; REC.append(line.replace('@',name)); return m
def nm(m): return NM[key(m)]
def region(q):
    """the closed region of a sketch of these lines, as the app finds it"""
    s=lib.ss_sketch_new()
    for a,b in zip(q,np.roll(q,-1,0)): lib.ss_sketch_add_line(s,a[0],a[1],b[0],b[1],0)
    r=lib.ss_sketch_regions(s); n=lib.ss_region_loop(r,0,0,None,0) if lib.ss_regions_count(r) else 0
    if lib.ss_regions_count(r)!=1 or n!=len(q): raise RuntimeError('section: %d regions, %d of %d points'%(lib.ss_regions_count(r),n,len(q)))
    o=np.zeros(2*n); lib.ss_region_loop(r,0,0,_(o),n); lib.ss_regions_free(r); lib.ss_sketch_free(s); return o.reshape(-1,2)
def section(L):
    """the points as a profile of the app: on their own best plane, drawn as a closed line there; returned as the app keeps it"""
    L=np.asarray(L,float)*FLIP; c=L.mean(0); n=np.linalg.svd(L-c,full_matrices=False)[2][2]; k=np.abs(n).argmax(); n=n*np.sign(n[k])
    if abs(n[k])>1-1e-9: n=np.eye(3)[k]
    u=np.cross([0,0,1.],n) if abs(n[2])<.9 else np.cross([0,1.,0],n); u/=np.linalg.norm(u); v=np.cross(n,u); q=np.round(np.stack([(L-c)@u,(L-c)@v],1),4)
    B=np.array([float('%.7g'%x) for x in np.r_[c,u,v,n]]).reshape(4,3); REC.append('section '+f6(B)+' '+f6(q)); q=region(q)
    return B[0]+q[:,:1]*B[1]+q[:,1:]*B[2]
def loft(L,smooth=True,ends=False):
    L=list(map(section,L)); p=np.concatenate(L).ravel(); n=(C.c_int*len(L))(*map(len,L))
    return born(call(lib.ss_loft,_(p),n,len(L),int(smooth)+2*ends),'loft2 @ '+('smooth' if smooth else 'straight')+' ends'*ends)
def look(P,dirn=None,near=12):
    """the view the stroke P is drawn in: from the picture's eye, moved in until the stroke fills the screen (or along dirn)"""
    P=np.asarray(P,float)*FLIP; c=(P.min(0)+P.max(0))/2; e=(CAM*FLIP-c) if dirn is None else np.asarray(dirn,float)*FLIP; e/=np.linalg.norm(e)
    r=np.cross(-e,[0,0,1.]); r/=np.linalg.norm(r); w=np.cross(r,-e); d=max(np.abs((P-c)@r).max()/(.34*1080/2340*2*.4142),np.abs((P-c)@w).max()/(.2*2*.4142),near)
    REC.append('cam '+f3(np.r_[c+e*d,c])+' 45')
def stroke(P,closed):
    P=np.asarray(P,float)*FLIP; P=np.r_[P,P[:1]] if closed else P; REC.append('stroke %d '%min(1600,max(500,16*len(P)))+f3(P))
CAM=np.zeros(3)
def revolve(loop,o,U,V,N):
    B=np.r_[hold(o),hold(U),hold(N),np.cross(hold(U),hold(N))]; loop=region(np.asarray(loop,float)); REC.append('section2 '+f6(B)+' '+f6(loop))
    return born(call(lib.ss_revolve,_(num(loop)),len(loop),360.,0.,_(hold(o)),_(hold(U)),_(hold(V)),_(hold(N))),'revolve2 @')
def boolean(a,b,op,keep=False):
    """0 union 1 subtract 2 intersect; the result takes a's name, b goes unless keep"""
    return born(ok(lib.ss_boolean(a,b,op)),'bool %s %s %s%s'%(('union','subtract','intersect')[op],nm(a),nm(b),' keep' if keep else ''),nm(a))
def xf(m,M):
    M=np.asarray(M,float); r=ok(lib.ss_mesh_transform(m,_(num(M.T))))   # column by column
    if M[1,1]<0: return born(r,'mirror2 @ '+nm(m))
    return born(r,'shift '+nm(m)+' '+f3(M[:3,3]),nm(m))
def groove(m,path,width,closed):
    look(path); REC.append('scene Groove '+nm(m)); REC.append('scene-set around=0 width=%g'%width); stroke(path,closed)
    p=hold(path); return born(call(lib.ss_mesh_groove,m,_(p),len(p)//3,int(closed),float(width)),'scene-end done',nm(m))
def opening(m,path,depth,slope=.1):
    look(path); REC.append('scene Opening '+nm(m)); REC.append('scene-set depth=%g slope=%g'%(depth,slope)); stroke(path,True)
    p=hold(path); return born(call(lib.ss_mesh_opening,m,_(p),len(p)//3,float(depth),float(slope)),'scene-end done',nm(m))
def ring(m,n,dd,width):
    """n is the length axis: drawn across the body from the side"""
    a=tris(m,40.).reshape(-1,6)[:,:3]*FLIP; a=a[np.abs(a[:,0]-dd)<6]; z=a[:,2]; P=np.c_[np.full(9,dd),np.full(9,a[:,1].max()),np.linspace(z.min()+.25*np.ptp(z),z.max()-.12*np.ptp(z),9)]
    look(P,dirn=[0,1,0],near=150); REC.append('scene Groove '+nm(m)); REC.append('scene-set around=1 width=%g'%width); stroke(P,False)
    return born(call(lib.ss_mesh_ring_groove,m,_(hold(n)),float(dd),float(width)),'scene-end done',nm(m))
def surface(m,L,W,V):
    """thin lines drawn on the body (app's frame, shots.py's order): one body of all of them; V: {line number: the eye and target it and the next ones are drawn from}"""
    REC.append('scene SurfaceLines '+nm(m)); w0=None
    for k,(q,w) in enumerate(zip(L,W)):
        if k in V: REC.append('cam '+f3(np.r_[V[k]])+' 45')
        if w!=w0: REC.append('scene-set width=%g'%w); w0=w
        REC.append('stroke %d '%max(200,12*len(q))+f3(q))
    p=num(np.concatenate(L)); n=(C.c_int*len(L))(*map(len,L)); return born(call(lib.ss_surface_lines,m,_(p),n,_(num(W)),len(L)),'scene-end apply @')
def clean(m,angle=40.): return born(call(lib.ss_mesh_clean,m,float(angle)),'clean %s %g'%(nm(m),angle),nm(m))
def line(P_,r,threads=0,spread=0.,side=None,arrows=(),start=None):
    """a field line; start: the body it is drawn from (the recipe draws it in the picture's own view)"""
    if start is not None:
        REC.append('scene FieldLine '+start); REC.append('scene-set thickness=%g threads=%d spread=%g arrows=%s'%(2*r,threads,spread,','.join('%.3f'%t for t in arrows) or '-')); stroke(P_,False)
    p=hold(P_); a=num(arrows if len(arrows) else [0.]); m=call(lib.ss_field_line,_(p),len(p)//3,float(r),threads,float(spread),_(hold(side)) if side is not None else None,_(a),len(arrows))
    return born(m,'scene-end done @') if start is not None else m
def terrain(c,u,v,nu,nv,thick,L,slope,rough,seed=1):
    p=hold(np.concatenate(L)); n=(C.c_int*len(L))(*map(len,L)); return call(lib.ss_terrain,_(hold(c)),_(hold(u)),_(hold(v)),nu,nv,float(thick),_(p),n,_(num(slope)),len(L),float(rough),seed)
def wires(m,f="wire_data"):
    n=C.c_int(); q=getattr(lib,"ss_mesh_"+f)(m,C.byref(n)); a=np.ctypeslib.as_array(q,(n.value,)).copy(); lib.ss_free(q); return a
def tris(m,crease=40.):
    n=C.c_int(); q=lib.ss_mesh_render_data(m,crease,C.byref(n)); a=np.ctypeslib.as_array(q,(n.value,)).copy(); lib.ss_free(q); return a
def volume(m): a=tris(m).reshape(-1,3,6)[:,:,:3]; return abs(np.einsum('ij,ij',a[:,0],np.cross(a[:,1],a[:,2])))/6
def rays(bodies,o,Q,cell=6.,px=None):
    """what the eye o sees at each picture point: Q picture points, px the picture's own projection. -> names, points, facing (0 edge on .. 1)"""
    T=[tris(m).reshape(-1,3,6)[:,:,:3]*FLIP for m in bodies.values()]; who=np.repeat(np.arange(len(T)),[len(t) for t in T]); T=np.concatenate(T); n=np.cross(T[:,1]-T[:,0],T[:,2]-T[:,0]); k=((T[:,0]-o)*n).sum(1)>0; T,who,n=T[k],who[k],n[k]
    S=px(T.reshape(-1,3)).reshape(-1,3,2); lo=np.floor(S.min(1)/cell).astype(int); hi=np.floor(S.max(1)/cell).astype(int); G={}; want={tuple(c) for c in np.floor(Q/cell).astype(int)}
    for t,(a,b) in enumerate(zip(lo,hi)):
        for x in range(a[0],b[0]+1):
            for y in range(a[1],b[1]+1):
                if (x,y) in want: G.setdefault((x,y),[]).append(t)
    G={c:np.array(v) for c,v in G.items()}; z=np.linalg.norm(T-o,axis=2); N,P_,F_=[],[],[]
    for q in Q:
        t=G.get(tuple(np.floor(q/cell).astype(int))); best=None
        if t is not None:
            a,b,c=S[t,0],S[t,1],S[t,2]; cr=lambda u,v:u[...,0]*v[...,1]-u[...,1]*v[...,0]; A=cr(b-a,c-a); A=np.where(np.abs(A)<1e-12,1e-12,A); w1=cr(q-a,c-a)/A; w2=cr(b-a,q-a)/A; w0=1-w1-w2; j=np.where((w0>=-1e-6)&(w1>=-1e-6)&(w2>=-1e-6))[0]
            if len(j): W=np.stack([w0,w1,w2],1)[j]; i=(W*z[t[j]]).sum(1).argmin(); best=t[j[i]],W[i]
        if best is None: N.append(-1); P_.append([np.nan]*3); F_.append(0.); continue
        t,W=best; N.append(who[t]); W=W/z[t]; W/=W.sum(); p=W@T[t]; P_.append(p); F_.append(abs((p-o)@n[t])/np.linalg.norm(p-o)/np.linalg.norm(n[t]))
    return np.array(N),np.array(P_),np.array(F_)
class Eye:
    """what a finger at a point of the picture touches first: rays from the picture's eye on the bodies {name: mesh}"""
    def __init__(s,bodies,o):
        T=[tris(m).reshape(-1,3,6)[:,:,:3] for m in bodies.values()]; s.n=np.repeat(list(bodies),[len(q) for q in T]); T=np.concatenate(T); s.o=o*FLIP; s.a=T[:,0]; s.e=T[:,1]-s.a; s.f=T[:,2]-s.a
    def hit(s,p):
        """(body, distance, distance of p) along the ray to p, or None"""
        d=np.asarray(p,float)*FLIP-s.o; L=np.linalg.norm(d); d/=L; h=np.cross(d,s.f); A=(s.e*h).sum(1); A[np.abs(A)<1e-12]=1e-12; w=s.o-s.a; u=(w*h).sum(1)/A; q=np.cross(w,s.e); v=(q@d)/A; t=(s.f*q).sum(1)/A
        k=np.where((u>=0)&(v>=0)&(u+v<=1)&(t>1))[0]
        if not len(k): return None
        j=k[t[k].argmin()]; return str(s.n[j]),t[j],L

"""The app's own geometry core (sscore) from Python: SS_LIB = the shared library built for this machine."""
import ctypes as C, os, numpy as np
lib=C.CDLL(os.environ.get('SS_LIB','/tmp/w/ss.so')); P=C.c_void_p; D=C.POINTER(C.c_double); I=C.POINTER(C.c_int); S=C.c_char_p; d=C.c_double; i=C.c_int
for n,r,a in [('ss_box',P,[d]*6),('ss_cylinder',P,[d]*5+[i]),('ss_boolean',P,[P,P,i]),('ss_mesh_transform',P,[P,D]),('ss_last_error',S,[]),
 ('ss_revolve',P,[D,i,d,d,D,D,D,D,S,i]),('ss_loft',P,[D,I,i,i,S,i]),('ss_mesh_render_data',C.POINTER(C.c_float),[P,d,I]),('ss_free',None,[P]),
 ('ss_mesh_feature_edges',C.POINTER(C.c_float),[P,I]),('ss_mesh_wire_data',C.POINTER(C.c_float),[P,I]),('ss_mesh_opening',P,[P,D,i,d,d,S,i]),('ss_mesh_free',None,[P]),('ss_mesh_smooth',P,[P,d,i,S,i]),('ss_field_line',P,[D,i,d,i,d,D,D,i,S,i]),
 ('ss_terrain',P,[D,D,D,i,i,d,D,I,D,i,d,C.c_uint,S,i]),('ss_mesh_groove',P,[P,D,i,i,d,S,i]),('ss_mesh_ring_groove',P,[P,D,d,d,S,i])]:
    f=getattr(lib,n); f.restype=r; f.argtypes=a
_=lambda a:np.ascontiguousarray(a,float).ravel().ctypes.data_as(D)
def ok(m,e=None):
    if not m: raise RuntimeError((e.value if e is not None and e.value else lib.ss_last_error() or b'refused').decode())
    return m
def call(f,*a): e=C.create_string_buffer(256); return ok(f(*a,e,256),e)
FLIP=np.array([1,-1,1.])   # the measuring frame has y toward the viewer; the app's Y goes the other way (right-handed)
def num(a): return np.ascontiguousarray(a,float).ravel()
def hold(a): return num(np.asarray(a,float).reshape(-1,3)*FLIP)
def loft(L,smooth=True):
    p=hold(np.concatenate(L)); n=(C.c_int*len(L))(*map(len,L)); return call(lib.ss_loft,_(p),n,len(L),int(smooth))
def revolve(loop,o,U,V,N): return call(lib.ss_revolve,_(num(loop)),len(loop),360.,0.,_(hold(o)),_(hold(U)),_(hold(V)),_(hold(N)))
def boolean(a,b,op): return ok(lib.ss_boolean(a,b,op))
def xf(m,M): return ok(lib.ss_mesh_transform(m,_(num(M))))
def groove(m,path,width,closed): p=hold(path); return call(lib.ss_mesh_groove,m,_(p),len(p)//3,int(closed),float(width))
def opening(m,path,depth,slope=.1): p=hold(path); return call(lib.ss_mesh_opening,m,_(p),len(p)//3,float(depth),float(slope))
def ring(m,n,dd,width): return call(lib.ss_mesh_ring_groove,m,_(hold(n)),float(dd),float(width))
def line(P_,r,threads=0,spread=0.,side=None,arrows=()):
    p=hold(P_); a=num(arrows if len(arrows) else [0.]); return call(lib.ss_field_line,_(p),len(p)//3,float(r),threads,float(spread),_(hold(side)) if side is not None else None,_(a),len(arrows))
def terrain(c,u,v,nu,nv,thick,L,slope,rough,seed=1):
    p=hold(np.concatenate(L)); n=(C.c_int*len(L))(*map(len,L)); return call(lib.ss_terrain,_(hold(c)),_(hold(u)),_(hold(v)),nu,nv,float(thick),_(p),n,_(num(slope)),len(L),float(rough),seed)
def wires(m,f="wire_data"):
    n=C.c_int(); q=getattr(lib,"ss_mesh_"+f)(m,C.byref(n)); a=np.ctypeslib.as_array(q,(n.value,)).copy(); lib.ss_free(q); return a
def tris(m,crease=40.):
    n=C.c_int(); q=lib.ss_mesh_render_data(m,crease,C.byref(n)); a=np.ctypeslib.as_array(q,(n.value,)).copy(); lib.ss_free(q); return a

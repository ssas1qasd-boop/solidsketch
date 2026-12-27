"""width of every traced line from the render: python3 fitw.py n  (repeats build + render)"""
import sys,subprocess,cv2,numpy as np
sys.path.insert(0,'/tmp/w'); import oridge as O
T='/home/claude/solidsketch/tools/spacecraft/'
def st(F,X):
    x=(X[:,0]-O.X0+.5)*O.K-.5; y=(X[:,1]-O.Y0+.5)*O.K-.5; d=np.gradient(X,axis=0); a=np.arctan2(d[:,1],d[:,0]); i=np.round(a/np.pi*O.N).astype(int)%O.N; best=np.full(len(X),-99.)
    for o in(-3,-2,-1,0,1,2,3):
        xx=np.clip(np.round(x-np.sin(a)*o).astype(int),0,F.shape[2]-1); yy=np.clip(np.round(y+np.cos(a)*o).astype(int),0,F.shape[1]-1)
        for s in(-1,0,1): best=np.maximum(best,F[(i+s)%O.N,yy,xx])
    return best
R=np.load('/tmp/w/F.npy')
def ours():
    o=cv2.imread('/tmp/w/b/out.png'); o=cv2.resize(o,(748,1152),interpolation=cv2.INTER_AREA); im=O.img.copy(); im[:,:748]=o; return O.field(im)
if __name__=='__main__':
    for it in range(int(sys.argv[1])):
        F=ours(); d=dict(np.load(T+'traced.npz')); at=np.r_[0,np.cumsum(d['n'])]; r=[]
        for k in range(len(d['n'])):
            X=d['X'][at[k]:at[k+1]]; a,b=np.percentile(st(R,X),60),np.percentile(st(F,X),60); r.append((a,b)); d['w'][k]=np.clip(d['w'][k]*np.clip((a+1)/max(b+1,1),.6,1.8)**.9,.03,.3)
        r=np.array(r); print(it,'err',np.abs(r[:,0]-r[:,1]).mean(),'bias',(r[:,1]-r[:,0]).mean(),'w',np.percentile(d['w'],[5,50,95])); np.savez(T+'traced.npz',**d)
        subprocess.run('cd %s; python3 build.py ship pods glass skin >/tmp/w/l.txt && node view.js /tmp/w/b/scene.json /tmp/w/b/out.png >/dev/null 2>&1'%T,shell=True,check=True)

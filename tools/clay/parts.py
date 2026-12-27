# the parts of a ship.pkl as triangle lists for tools/clay: every triangle turned the same way (outwards)
import sys,os
from up import *
def orient(T):
    v=np.round(T.reshape(-1,3),5); u,idx=np.unique(v,axis=0,return_inverse=True); F=idx.reshape(-1,3); ok=(F[:,0]!=F[:,1])&(F[:,1]!=F[:,2])&(F[:,2]!=F[:,0]); T=T[ok].copy(); F=F[ok].copy()
    E={}
    for i,f in enumerate(F):
        for k in range(3): a,b=f[k],f[(k+1)%3]; E.setdefault((min(a,b),max(a,b)),[]).append((i,a<b))
    seen=np.full(len(F),-1); flip=np.zeros(len(F),bool); open_=sum(len(x)!=2 for x in E.values()); n=0
    for s in range(len(F)):
        if seen[s]>=0: continue
        st=[s]; seen[s]=n
        while st:
            i=st.pop()
            for k in range(3):
                a,b=F[i][k],F[i][(k+1)%3]; d=a<b
                for j,e in E[(min(a,b),max(a,b))]:
                    if j!=i and seen[j]<0: seen[j]=n; flip[j]=flip[i]^(e==d); st.append(j)
        n+=1
    T[flip]=T[flip][:,::-1]
    vol=0
    for c in range(n):
        s=seen==c; t=T[s]; w=np.einsum('ij,ij->i',t[:,0],np.cross(t[:,1],t[:,2])).sum()/6
        if w<0: T[s]=t[:,::-1]; w=-w
        vol+=w
    return T,vol,open_,n,int(flip.sum())
if __name__=='__main__':
    S=load(sys.argv[1]); os.makedirs(sys.argv[2],exist_ok=True)
    for k,b in S['bodies'].items():
        T,w,o,n,fl=orient(b['T'])
        np.savetxt(f'{sys.argv[2]}/{k}.txt',T.reshape(-1,9),fmt='%.6f'); np.savetxt(f'{sys.argv[2]}/{k}.rings',b['rings'].reshape(len(b['rings']),-1),fmt='%.6f')
        if '_' not in k or k.endswith('_0'): print(k,'volume %.0f open edges %d pieces %d turned %d'%(w,o,n,fl))

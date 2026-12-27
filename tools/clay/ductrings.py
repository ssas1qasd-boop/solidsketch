import sys
from up import *
S=load(sys.argv[1]); out=sys.argv[2]
def ring(p): c=p['shapes'][0][3]; return p['o']+c[:,:1]*p['u']+c[:,1:]*p['v']
D=[ring(p) for p in S['pages'] if p['en'].startswith('Intake duct')]; L=[ring(p) for p in S['pages'] if p['en'].startswith('Duct lining')]
np.savetxt(out+'/duct.rings',np.array(D).reshape(len(D),-1),fmt='%.6f'); np.savetxt(out+'/lining.rings',np.array(L).reshape(len(L),-1),fmt='%.6f')
from parts import orient
T,w,o,n,f=orient(np.asarray(S['cutter'])); np.savetxt(out+'/duct.txt',T.reshape(-1,9),fmt='%.6f'); print('duct volume',round(w),o,n)

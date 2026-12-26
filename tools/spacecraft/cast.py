import numpy as np
from fit import *
p=np.load('fit.npy'); s=Ship(p); cam=Cam(s.yaw,s.cam); A=np.array
def ray(q):
    q=np.atleast_2d(np.asarray(q,float)); return cam.f+(q[:,:1]-CX)/F*cam.r-(q[:,1:]-CY)/F*cam.u
def plane(q,n,d): R=ray(q); t=(d-cam.C@np.asarray(n,float))/(R@np.asarray(n,float)); return cam.C+t[:,None]*R
def cantop(x,y):
    U=(x-s.c0)/(s.c1-s.c0); w=spl(CK,s.cw,np.clip(U,0,1)); H=np.abs(spl(CK,s.cz,np.clip(U,0,1)))
    b0=s.deck(x,w); top=s.deck(x,0*x)+H; k=np.clip(np.abs(y)/np.maximum(w,1e-6),0,1)
    z=b0+(top-b0)*(1-k**s.ce)**(1/s.ce); return np.where((U>0)&(U<1)&(np.abs(y)<w),z,-1e3)
def surf(q,canopy=False):
    out=[]
    for R in ray(q):
        t=np.linspace(150,700,11001); P=cam.C+t[:,None]*R; x,y,z=P.T; ok=(x>.5)&(x<299.5)
        xx=np.clip(x,.5,299.5); w=bell(s.vw,xx/L); top=s.deck(xx,y)
        if canopy: top=np.maximum(top,cantop(xx,y))
        inn=ok&(np.abs(y)<w)&(z<top)&(z>s.belly(xx,y))
        if canopy: inn|=ok&(z<cantop(xx,y))&(z>s.belly(xx,y))
        out.append(P[inn.argmax()] if inn.any() else np.full(3,np.nan))
    return A(out)
a_=lambda P:A(P,float)/5+[70,360]; b_=lambda P:A(P,float)/5+[380,360]
FE=dict(
 win1=a_([(530,352),(640,285),(760,225),(900,172),(1050,128),(1200,103),(1330,95),(1385,115),(1405,170),(1400,235),(1370,280),(1300,300),(1100,315),(900,335),(700,350)]),
 win2=np.r_[a_([(1465,150),(1455,200),(1465,265),(1510,295)]),b_([(60,302),(180,302),(260,300),(310,275),(340,235),(345,200),(310,170),(200,145),(80,132),(0,128)]),a_([(1490,132)])],
 lensO=a_([(650,585),(750,525),(870,503),(1000,500),(1130,510),(1230,535),(1300,572),(1220,625),(1100,655),(950,662),(800,645),(710,615)]),
 lensI=a_([(752,582),(830,555),(950,542),(1080,545),(1160,558),(1212,575),(1150,595),(1050,608),(930,612),(820,602)]),
 slotN=a_([(370,535),(395,524),(420,520),(410,532),(385,541)]), slotL=a_([(1085,388),(1220,376),(1360,365)]),
 oval=a_([(1383,402),(1420,392),(1500,392),(1568,412),(1540,428),(1440,425)]),
 slotR=b_([(80,380),(120,376),(230,455),(205,450)]), slotT=b_([(640,455),(680,458),(745,495),(715,492)]),
 seam1=SEAM1, seam2=SEAM2,
 vent=b_([(188,722),(775,748),(700,782),(610,815),(270,795),(215,765)]), ventI=b_([(235,728),(690,748),(630,782),(265,775)]),
 oval2=b_([(985,890),(1080,835),(1170,808),(1270,815),(1200,850),(1100,878)]))
FIN=b_([(374,182),(440,142),(480,140),(605,182),(637,280)])
NACB=b_([(740,460),(880,475),(1060,510),(1200,550),(1240,565)]); NACT=b_([(660,300),(760,308),(860,340),(960,375),(1060,420),(1150,475),(1210,525),(1245,570)])
NACO=b_([(500,350),(560,325),(640,308),(690,320),(718,360),(715,400),(700,440),(620,420),(540,385)])
if __name__=='__main__':
    np.set_printoptions(precision=1,suppress=True)
    for k,v in FE.items(): print(k); print(surf(v,k.startswith('win')).T)
    print('fin y=0');F0=plane(FIN,[0,1,0],0);print(F0.T); print('crest',np.maximum(cantop(F0[:,0],0*F0[:,0]),s.deck(F0[:,0],0*F0[:,0])))
    print('nac base',surf(NACB).T); q=plane(NACT,[0,1,0],0); print('nac top y0',q.T,'deck',s.deck(q[:,0],0*q[:,0])); print('open deck',surf(NACO).T); print('open x=?',plane(NACO,[0,1,0],10).T)
    print('cam',cam.C,'fwd',cam.f)
    G=A([(43,781),(392,738),(716,785),(398,891)],float)
    P=plane(G,[0,0,1],-100); print('grid at -100',P.T, 'sides',np.linalg.norm(P-np.roll(P,-1,0),axis=1),'mid',P.mean(0), 'diagX',plane([[(392*0+385),788]],[0,0,1],-100))

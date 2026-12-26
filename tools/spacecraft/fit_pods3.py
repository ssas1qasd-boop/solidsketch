"""The pods as coaxial circles fitted to the picture: contact with the hull, upper edge, middle mesh line, light. -> pods3.npy
rows: x y z ax ay, then (radius, height) of the contact, the upper edge, the middle line, the light"""
from fit_pods import *
import scipy.spatial as sp
P=lambda t:A([float(v) for v in t.split()]).reshape(-1,2)
D=[dict(c=[P('293.5 544.5 295.5 538.5 303.5 533 315.5 527.5 328.5 523.5 343.5 520.8 360.5 520 373.5 521 385.5 523 396.5 527.5 403 534.5'),
 P('296 542.5 304.5 535.7 315.5 530.3 335.5 525.7 361.5 523.8 383.5 526 396.5 530 401.5 535.5'),
 P('301.5 553.5 307.5 545.5 316.5 540 326.5 536.3 347.5 533 361.5 532.5 375.5 533.3 387.5 536 394.5 540.5 397.5 546.5'),ell((349.3,554),39,14.2,-3.5)],
 o=P('294.5 551.5 300.5 558.5 306.5 563.5 316.5 567.5 400.5 546.5 396.5 553.5 389.5 557.5 378.5 563 330 570 350 570'),f=F1),
 dict(c=[P('451 557.5 456.5 552.5 463.5 548.5 478.5 542.5 493.5 537.5 508.5 534.5 523.5 533.5 538.5 533.7 547.5 535.5 550.3 539'),
 P('454.5 558.5 466.5 549.5 485.5 544 507.5 539 529.5 536.3 543.5 537.5'),
 P('462.5 563.5 476.5 553.5 488.5 550 508.5 546.3 529.5 544 539.5 545 544.5 548.5'),ell((504,561.5),35.2,9.4,-12)],
 o=P('455.5 563.5 460.5 569.5 466 574 548 545.5 546.5 551.5 543.5 557.5 480 574.5 505 573'),f=F2)]
def circles(v,mir=False):
    n,e,f=frame(v[3],v[4]); return [circ(v[:3]+n*h,r,n,e,f)*([1,-1,1] if mir else [1,1,1]) for r,h in np.r_[v[5],0,v[6:12]].reshape(4,2)]
def hull(v,mir=False):
    q=np.concatenate([cam(c) for c in circles(v,mir)]+([] if 0 else [])); h=q[sp.ConvexHull(q).vertices]; return np.r_[h,h[:1]]
def res3(v,i,full=False):
    d=D[i]; C=circles(v); r=[lined(cam(c),t) for c,t in zip(C,d['c'])]+[lined(hull(v),d['o']),lined(hull(v,True),d['f'])*.6]
    if full: return r
    return np.r_[np.concatenate(r).ravel(),(v[2]-s.belly(v[0],v[1]))*.05,(v[4]-.28)*2]
if __name__=='__main__':
    out=[]
    for i,v in enumerate(np.load('pods.npy')[:2]):
        x,y,z,ax,ay,R,r,h=v; o=least_squares(res3,[x,y,z,ax,ay,R,R*.97,1,(R+r)/2,h*.8,r,h*1.2],args=(i,),x_scale='jac',max_nfev=400,loss='soft_l1'); v=o.x; out.append(v)
        print(np.round(v,2),'belly',round(float(s.belly(v[0],v[1])),2),[round(float(np.sqrt((q**2).sum(-1).mean())),2) for q in res3(v,i,True)])
    np.save('pods3.npy',np.array(out))

from scene import *
import cv2
np.set_printoptions(precision=1,suppress=True)
print('C',cam.C,'r',r0,'f0',f0); G=grid(); print('grid corners',G[0],G[16],'sides',[np.linalg.norm(G[i][1]-G[i][0]) for i in (0,8,16,17,25,33)])
for Q,w in ridges3(): print(w,'h',(Q[:,2]-GZ),'uv0',uv(Q[:1]))
im=cv2.imread('/tmp/w/ref.jpg'); im=cv2.resize(im,None,fx=2,fy=2)
for pod,k,P,Q in lines3(): cv2.polylines(im,[np.int32(cam(P)*2)],False,(0,0,255) if k=='m' else (0,160,255),1,16)
for Q,w in ridges3(): cv2.polylines(im,[np.int32(cam(Q)*2)],False,(0,0,255),1,16)
for P in grid(): cv2.polylines(im,[np.int32(cam(P)*2)],False,(0,200,0),1,16)
W=lambda P:cv2.polylines(im,[np.int32(cam(P)*2)],True,(255,0,255),1,16)
for nm,k,p,w,l,h in BASE:
    u,v=at(p); m=lambda x:mm(v,x); hh=m(h)
    if k in('box','vault'):
        C_=A([(-1,-1),(1,-1),(1,1),(-1,1)],float)/2*[m(w),m(l)]; R=A([[np.cos(BANG),-np.sin(BANG)],[np.sin(BANG),np.cos(BANG)]]); q=C_@R.T+[u,v]
    else: t=np.linspace(0,2*np.pi,24); q=np.c_[u+m(w)*np.cos(t),v+m(w)*np.sin(t)]
    for z in (GZ,GZ+hh): W(xyz(q[:,0],q[:,1],np.full(len(q),z)))
cv2.imwrite('/tmp/w/city.png',cv2.resize(im[1720:2160,900:1440],None,fx=2,fy=2))
cv2.imwrite('/tmp/w/sc.png',im[1040:2160,60:1440])

import cv2,sys,numpy as np
from fit import *
p=np.load('fit.npy'); r,s,cam,H,C,S=resid(p,True)
im=cv2.imread('/tmp/w/ref.jpg'); k=3; im=cv2.resize(im,None,fx=k,fy=k,interpolation=cv2.INTER_CUBIC)
def pl(q,c,t=1): cv2.polylines(im,[np.round(q*k).astype(np.int32)],False,c,t,cv2.LINE_AA)
for i in range(0,H.shape[1],3): pl(H[:,i],(0,140,255))
for i in range(0,H.shape[0],4): pl(H[i],(0,200,255))
for i in range(0,C.shape[1],2): pl(C[:,i],(255,120,0))
for i in range(0,C.shape[0],4): pl(C[i],(255,120,0))
for q in S: pl(q,(0,0,255),2)
pl(H[:,0],(0,255,0),2)
cv2.imwrite('/tmp/w/ov.png',im[360*k:600*k,70*k:700*k])

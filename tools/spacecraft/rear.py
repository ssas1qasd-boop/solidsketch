"""The mesh lines of the rear, behind the seam: whole ones digitised by eye from the picture (image pixels) and pulled onto the dark line beside them, in place of the broken strokes.
python3 rear.py picture.jpg traced_before.npz"""
import numpy as np, cv2, sys
from scipy.interpolate import PchipInterpolator
from scipy.ndimage import map_coordinates, gaussian_filter, gaussian_filter1d
OUT=[[(541,455.5),(560,457.8),(580,461.3),(600,465.3),(620,470.3),(628,473.5),(645,479.5),(660,486),(672,492),(680,499),(681.5,503),(676,509),(665,515),(650,520.5),(636,524),(632,520.5),(620,519.6),(605,522.6),(590,528),(578,534),(566,538),(557,537),(554,531),(545,527),(536,526.5),(536,511),(542,507.7),(552,501.7),(562,495.7),(567,490),(569,483),(567,476.5),(561.5,469.5),(551,462.5)],
     [(540,512.5),(522,524),(508,531),(520,531.2),(540,531.2),(549,534),(551.5,541),(549.5,548),(575,541),(577,536),(556,537),(545,527),(536,526)],
     [(431,524),(470,525.6),(495,527.8),(496,531.5),(486,536),(470,542),(455,551),(450,556),(431,551)]]
W='''
.15 547,459 560,464 570,468.5 578,473 583,477 584.5,481 584.5,487 581,491.5 574,497 562,505 550,514 540,520 533,524.5 522,530
.15 562,459.5 570,462 580,466.5 588,471 595,476 600,480 602,483.5 602,488 600,493 590,500 580,507 567,515 552,524 545,527
.15 576,461.5 590,466 600,470.5 609,475.5 615,480 618,486 617.5,491 616,494 610,498 600,504.5 592,509.5 580,517 570,522 560,527 556,529.5
.15 594,465 610,470.5 618,474.5 625,478.5 630,483 633,489 632,493 629,497 622,501 611,508.5 600,515 590,520 578,526.5 570,531 560,536
.15 611,469 622,474 630,477.5 637,481 642,484 645,487 646,490 644,496 640,500 634,504 620,511.5 610,517 600,521.5 590,526 574,534
.15 626,473.5 638,478.5 646,482 652,485.5 655.5,488 657,491 657,494 654.5,499 648,503.5 640,508 630,513 620,518 612,521.5
.14 652,482.5 659,486 664,489 666,492.5 666,496 664,500 658,504.5 650,509 640,513.5 630,518 625,520
.14 664,488 670,491.5 672.5,495 672,499 670,502 665,506 658,510 648,515 636,520.5
.12 675,494 677.5,497.5 677,501 674,504.5 668,509 658,514 645,520
.15 565,489.7 585,491.5 601,493 617,494.5 631,496.5 645,498.5 656,500.3 670,503 679,506
.15 560.5,495 574,497 592,498.7 608,500.5 620,501 640,503.5 655,506 665,508 674,510
.15 547,503.2 563,505 578,507 596,508.3 612,509.5 625,511 640,512 652,512.5 664,514.5
.14 536,515 550,516 568,517 580,517.5 595,518.5 606,520.5
.14 536,525 553,525.5 568,526 580,527 591,527
.25 568,483 590,485.3 618,488 633,490 650,492.5 666,496.3 676,499.8 681.5,502
.12 566.8,478.1 583,479 601,481 616,483 632,486 645,488 656,490 666,493 677,497
.12 564.5,474.5 575,475.5 590,477 608,479 622,481.5 638,485 650,487.5 662,490.5 671,493.5
.12 557.5,468.8 580,471.5 600,474 618,477 632,480.5 645,484 658,488 667,490.5
.12 546.5,461.3 562,463 580,466 597,469.5 612,473 628,477 642,481.5 655,486
.12 540,532.3 550,533 555,535 556.5,537.5 554.5,540.7
.12 548,534.2 552,536 553.7,538.7 552.5,541.5
.12 516,530.2 527,530.2 538,530.6 549,531.2
.12 448.7,523.5 437.5,530 430,535.6
.12 463.7,524.8 453.7,531 442.5,538.7 430,546
.12 478.7,525.8 467.5,533.7 455,541.9 445,548.7
.12 495,527.5 488.7,532.5 477.5,539.4 466,546 455,552.5
.12 430,531.9 455,533 472.5,534.6 488,535.4
.12 430,538.7 448.7,540 460,540.4 472,541
'''
def dark(f):
    g=cv2.imread(f,0).astype(float); g=gaussian_filter(g,.6); return np.minimum(gaussian_filter(g,3)-g,14)   # an outline must not pull more than a mesh line does
def pull(p,D,r=1.3,turns=2):
    'moves the line sideways onto the darkest ridge within r pixels; neighbours move together'
    for k in range(turns):
        t=np.gradient(p,axis=0); t/=np.linalg.norm(t,axis=1)[:,None]+1e-9; n=np.c_[-t[:,1],t[:,0]]; o=np.linspace(-r,r,19)
        v=np.array([map_coordinates(D,[p[:,1]+a*n[:,1],p[:,0]+a*n[:,0]],order=1,mode='nearest') for a in o]); v=gaussian_filter1d(v,4,axis=1)-4*o[:,None]**2
        p=p+n*gaussian_filter1d(o[np.argmax(v,0)],5)[:,None]; r*=.6
    return p
def replace(src,out,lines,Z=8):
    'traced lines of src without what lies inside the polygons out, and with lines [(points, width)]'
    z=np.load(src); cut=np.r_[0,np.cumsum(z['n'])]; M=np.zeros((1152*Z,864*Z),np.uint8); [cv2.fillPoly(M,[np.int32(np.array(o)*Z)],1) for o in out]; X,ws,gone=[],[],0
    for i,w in enumerate(z['w']):
        p=z['X'][cut[i]:cut[i+1]]; k=np.int32(p*Z); inn=M[k[:,1],k[:,0]]>0; gone+=inn.sum(); j=0
        while j<len(p):
            e=j
            while e<len(p) and inn[e]==inn[j]: e+=1
            if not inn[j] and e-j>2: X.append(p[j:e]); ws.append(w)
            j=e
    X+=[p for p,w in lines]; ws+=[w for p,w in lines]
    print('points taken out',gone,'lines',len(z['n']),'->',len(X)); np.savez('traced.npz',X=np.concatenate(X),n=np.array([len(x) for x in X]),w=np.array(ws))
def curve(q):
    q=np.array([[float(v) for v in t.split(',')] for t in q]); s=np.r_[0,np.cumsum(np.linalg.norm(np.diff(q,axis=0),axis=1))]; return PchipInterpolator(s,q)(np.linspace(0,s[-1],int(s[-1])+1))
if __name__=='__main__':
    D=dark(sys.argv[1]); L=[(pull(curve(r.split()[1:]),D),float(r.split()[0])) for r in W.strip().split('\n')]; replace(sys.argv[2],OUT,L)
    if len(sys.argv)>3:
        im=cv2.imread(sys.argv[1])[450:562,420:690]; S=5; im=cv2.resize(im,None,fx=S,fy=S,interpolation=cv2.INTER_CUBIC)
        for p,w in L: cv2.polylines(im,[np.int32((p-[420,450]+.5)*S)],False,(0,0,255),1,cv2.LINE_AA)
        cv2.imwrite(sys.argv[3],im)

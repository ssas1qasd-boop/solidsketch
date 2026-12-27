"""Cell by cell comparison of the render with the picture: every square of 1 mm of the ship (at its own scale) against the same square.
python3 scan.py [render.png] -> /tmp/w/scan.png (picture | render | difference map), a table by area. Tone: grey levels 0..255 in the cell's mean colour.
Lines: how much of the picture's lines has one of ours within 1 px, and the other way round."""
import sys,cv2,numpy as np
R=cv2.imread('/tmp/w/ref.jpg')[:,:748]; O=cv2.imread(sys.argv[1] if len(sys.argv)>1 else '/tmp/w/b/out.png'); O=cv2.resize(O,(748,1152),interpolation=cv2.INTER_AREA)
AREAS=dict(nose=(80,425,235,560),canopy=(180,370,360,470),eye=(195,455,330,520),vent=(405,480,550,535),chine=(330,470,560,545),intake=(440,405,620,500),seam=(480,480,580,590),rear=(560,390,748,560),pod_f=(275,510,430,600),pod_r=(455,500,600,590),under=(200,500,300,560))
def lines(i):
    g=cv2.cvtColor(i,cv2.COLOR_BGR2GRAY).astype(float); return (cv2.GaussianBlur(g,(0,0),2.5)-cv2.GaussianBlur(g,(0,0),.6))>7
def tone(i): return cv2.blur(i.astype(float),(3,3))          # 1 mm is about 2.6 px
def scan(R=R,O=O):
    D=np.abs(tone(R)-tone(O)).mean(-1); a,b=lines(R),lines(O); k=np.ones((3,3),np.uint8); da,db=cv2.dilate(a.astype(np.uint8),k)>0,cv2.dilate(b.astype(np.uint8),k)>0; rows=[]
    for n,(x0,y0,x1,y1) in AREAS.items():
        s=np.s_[y0:y1,x0:x1]; rows.append((n,D[s].mean(),(D[s]<16).mean()*100,(a&db)[s].sum()/max(1,a[s].sum())*100,(b&da)[s].sum()/max(1,b[s].sum())*100))
    return D,rows
if __name__=='__main__':
    D,rows=scan(); print('area      tone  cells<16  their lines found  our lines right')
    for r in rows+[('ALL',*np.mean([q[1:] for q in rows],0))]: print('%-8s %5.1f %8.1f%% %15.1f%% %15.1f%%'%r)
    m=cv2.applyColorMap(np.clip(D*3,0,255).astype(np.uint8),cv2.COLORMAP_INFERNO); s=np.s_[360:620,60:748]; cv2.imwrite('/tmp/w/scan.png',cv2.resize(np.vstack([R[s],O[s],m[s]]),None,fx=2,fy=2,interpolation=cv2.INTER_CUBIC))

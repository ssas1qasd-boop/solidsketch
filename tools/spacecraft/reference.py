"""The reference PDF of the hand-drawn build: overview, planes, sections, engines, openings, steps, then one 1:1 page a profile
(traced over in the app), then the data sheets with every point. Same numbers as recipe.txt: both come from build.py.
python3 reference.py OUT.pdf"""
import sys; OUT=(sys.argv[1:] or ['/tmp/w/reference.pdf'])[0]; sys.argv=['x']
import numpy as np, cv2, matplotlib; matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.backends.backend_pdf import PdfPages
import core as K, build as M, hand as H
A=np.array; plt.rcParams.update({'font.family':'DejaVu Sans','font.size':7}); RD,BL,GY='#b3261e','#0a4fa3','#777777'; mm=2.8346
M.ship(); NS=len(K.REC); M.pods_(); M.glass(); M.skin(); M.lines(); H.finish()
P=H.PAGES; F0=H.FRONT; B={k:v[0] for k,v in M.B.items()}; SAY=[l[4:].split('|') for l in K.REC if l.startswith('say ') and '|' in l]
g=lambda x:('%.1f'%(x+0.)).replace('-0.0','0.0')
T={k:K.tris(m).reshape(-1,3,6)[:,:,:3]*K.FLIP for k,m in B.items() if k[:4]!='line' and k!='skin'}
pdf=PdfPages(OUT); NP=[0]; NAME=dict(Side='Side · الجانبي',Front='Front · الأمامي',Top='Top · الأفقي')
def outline(m,i,j,k=12.):
    """the outer line of a body seen straight on: its triangles filled, then the border"""
    q=T[m][:,:,[i,j]]; lo=q.min((0,1))-2; hi=q.max((0,1))+2; im=np.zeros(np.ceil((hi-lo)*k).astype(int)[::-1],np.uint8)
    for t in np.round((q-lo)*k*16).astype(np.int32): cv2.fillConvexPoly(im,t,255,cv2.LINE_8,4)
    c,_=cv2.findContours(im,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_NONE); return [x[:,0]/k+lo for x in c if len(x)>30]
def cut(m,ax,d):
    """where the plane coordinate ax = d cuts the body: line pieces"""
    t=T[m]; s=t[:,:,ax]-d-1e-7; k=(s.min(1)<0)&(s.max(1)>0); out=[]
    for a,b in zip(t[k],s[k]):
        q=[a[i]+(a[(i+1)%3]-a[i])*b[i]/(b[i]-b[(i+1)%3]) for i in range(3) if (b[i]<0)!=(b[(i+1)%3]<0)]
        if len(q)==2: out.append(q)
    return A(out).reshape(-1,2,3)
def sheet(en,ar,note=''):
    f=plt.figure(figsize=(16.535,11.693)); NP[0]+=1; a=f.add_axes([0,0,1,1]); a.axis('off'); a.set_xlim(0,420); a.set_ylim(0,297)
    a.add_patch(plt.Rectangle((8,8),404,281,fill=False,lw=1.2)); a.add_patch(plt.Rectangle((262,8),150,20,fill=False,lw=.8))
    a.text(265,21,en,fontsize=10.5,weight='bold'); a.text(409,20.5,ar,fontsize=12,ha='right',weight='bold')
    a.text(265,14.5,'SolidSketch · hovering spacecraft · mm · x from the nose, y from the centre plane, z up',fontsize=6); a.text(265,10.5,f'Page {NP[0]} / {TOTAL} · A3',fontsize=6)
    a.text(12,11,note,fontsize=6.5,color=GY,va='bottom'); f.bg=a; return f
def view(f,box,xl,yl,title):
    l,b,k=box; a=f.add_axes([l/420,b/297,(xl[1]-xl[0])*k/420,(yl[1]-yl[0])*k/297]); a.set_xlim(*xl); a.set_ylim(*yl); a.axis('off'); a.text((xl[0]+xl[1])/2,yl[1],f'{title}   ({k:g}:1)',ha='center',va='bottom',weight='bold',fontsize=8); return a
def dim(a,p,q,off,txt=None,v=False,c=RD,fs=6.,lw=.35,ms=5):
    p,q=np.asarray(p,float),np.asarray(q,float); X,Y=([off,p[1]],[off,q[1]]) if v else ([p[0],off],[q[0],off]); val=abs(p[1]-q[1]) if v else abs(p[0]-q[0])
    for s,e in((p,X),(q,Y)): a.plot([s[0],e[0]],[s[1],e[1]],c=c,lw=lw)
    a.annotate('',xy=X,xytext=Y,arrowprops=dict(arrowstyle='<|-|>',lw=lw*1.4,color=c,mutation_scale=ms,shrinkA=0,shrinkB=0))
    a.text((X[0]+Y[0])/2,(X[1]+Y[1])/2,txt or g(val),color=c,fontsize=fs,ha='center',va='center',rotation=90 if v else 0,bbox=dict(fc='white',ec='none',pad=.5))
def table(f,x,y,w,head,rows,h=4.6,fs=5.6):
    """x, y: its top left corner on the sheet; w: the columns' widths"""
    a=f.bg; X=x+np.r_[0,np.cumsum(w)]; a.add_patch(plt.Rectangle((x,y-h),sum(w),h,fc='#e8eef7',ec='none'))
    for r,row in enumerate([head]+rows):
        for c,t in enumerate(row): a.text(X[c]+.9,y-h*(r+.5),str(t),fontsize=fs,va='center',weight='bold' if r==0 else None)
        a.plot([x,X[-1]],[y-h*(r+1)]*2,c='#bbbbbb',lw=.3)
    for q in X: a.plot([q,q],[y,y-h*(len(rows)+1)],c='#bbbbbb',lw=.3)
def segs(a,S,i,j,**k):
    if len(S): z=np.full((len(S)*3,2),np.nan); z[::3]=S[:,0][:,[i,j]]; z[1::3]=S[:,1][:,[i,j]]; a.plot(z[:,0],z[:,1],**k)
def props(p):
    S=[H.curve(*s) for s in p['shapes']][:1][0]; x,y=S.T; return np.ptp(x),np.ptp(y),abs(x@np.roll(y,-1)-y@np.roll(x,-1))/2,np.linalg.norm(S-np.roll(S,-1,0),axis=1).sum()
def part(p): return p['en'].split(' on ')[0].split(',')[0].split(' of ')[0]
DATA=[P[i:i+6] for i in range(0,len(P),6)]; ink=np.load('traced.npz'); LN=[l.split()[1:] for l in K.REC if l.startswith('scene-set thickness=')]
ROWS=130; SK=np.split(np.arange(len(ink['n'])),range(ROWS,len(ink['n']),ROWS)); TOTAL=F0+len(P)+len(DATA)+len(SK)+5
SOLID=[k for k in T if k.split('_')[0] in('hull','canopy','nacelle','nacelle2','fin','pod')]; cl=dict(c=GY,lw=.4,ls=(0,(12,3,2,3)))
def marks(a,base,axis,where,step):
    """the numbered planes of one base as lines with the page number in a balloon"""
    L=[p for p in P if p['plane'].base==base and not(p['plane'].tilt or p['plane'].turn)]; last=-99; lift=0
    for p in sorted(L,key=lambda p:p['plane'].d):
        d=p['plane'].d; lift=(lift+1)%3 if d-last<step else 0; last=d; y0,y1=where; y=y1+lift*step*.95
        a.plot([d,d],[y0,y],c=BL,lw=.35); a.text(d,y,str(p['no']+F0),fontsize=5,color='white',ha='center',va='center',bbox=dict(boxstyle='circle,pad=.18',fc=BL,ec='none'))
# 1 ---- overview
f=sheet('1 Overview and plane numbers','المسقط العام وأرقام المستويات','Blue balloon = the page where that profile is drawn, on the plane it stands on.   Far side = near side mirrored (y → −y).')
a=view(f,(22,170,.74),(-20,325),(-52,98),'Side view · المسقط الجانبي')
for k in SOLID:
    for c in outline(k,0,2): a.plot(*c.T,c='k',lw=.8)
for p in P:
    if p['plane'].base=='Front' and 22<=p['no']<=36:
        for s in p['shapes']: q=H.curve(*s); a.plot(*np.r_[q,q[:1]].T,c=BL,lw=.6)
marks(a,'Side',0,(-40,-46),7); a.plot([-10,310],[0,0],**cl); h=T['hull'].reshape(-1,3); c=T['canopy'].reshape(-1,3)
dim(a,(h[:,0].min(),0),(h[:,0].max(),0),90); dim(a,(c[:,0].min(),10),(c[:,0].max(),10),80); allz=np.concatenate([T[k].reshape(-1,3) for k in SOLID]); [a.plot([p_,q_],[z_,z_],c=RD,lw=.25) for p_,q_,z_ in((-14,140,h[:,2].max()),(-14,140,h[:,2].min()),(210,316,allz[:,2].max()),(255,316,allz[:,2].min()))]; dim(a,(-14,0),(-14,h[:,2].max()),-14,v=True); dim(a,(-14,0),(-14,h[:,2].min()),-14,v=True); dim(a,(316,allz[:,2].min()),(316,allz[:,2].max()),316,v=True)
a=view(f,(22,42,.5),(-20,325),(-112,112),'Top view · المسقط الأفقي')
for k in SOLID:
    if k[-1]=='m' or k[:4]=='pod_' : 
        for c in outline(k,0,1): a.plot(*c.T,c=GY,lw=.5,ls='--')
        continue
    for c in outline(k,0,1): a.plot(*c.T,c='k',lw=.8)
for p in P:
    if p['plane'].base=='Top' and 22<=p['no']<=36:
        for s in p['shapes']:
            q=H.curve(*s)
            for sg in(1,-1): a.plot(*np.r_[q,q[:1]].T*A([[1],[sg]]),c=BL,lw=.6)
a.plot([-10,310],[0,0],**cl); dim(a,(140,h[:,1].min()),(140,h[:,1].max()),318,v=True)
C=[(n,A([l.split(' ')[0].strip(',') for l in [ar.split('x = ')[1],ar.split('y = ')[1],ar.split('z = ')[1]]],float)*K.FLIP) for _,_,ar in SAY for n in [ar.split(' engine: ')[0]] if ' engine: centre' in ar]
for i,(n,c) in enumerate(C): a.plot(c[0],c[1],'+',c=RD,ms=6); dim(a,(0,0),(c[0],c[1]),-78-8*i,f'{n} engine {g(c[0])}')
for i,(n,c) in enumerate(C):
    if abs(c[1])>1: dim(a,(c[0],0),(c[0],c[1]),c[0]+(9 if 'ear' in n[:4] and 'R' in n else -9),v=True)
a=view(f,(222,42,.72),(-112,112),(-52,98),'Front view · المسقط الأمامي')
for k in SOLID:
    for c in outline(k,1,2): a.plot(*c.T,c='k',lw=.8)
a.plot([0,0],[-48,88],**cl); dim(a,(h[:,1].min(),0),(h[:,1].max(),0),-48)
E_=lambda m:(T[m].reshape(-1,3).min(0),T[m].reshape(-1,3).max(0)); rows=[]
for n,ks in (('Hull',['hull']),('Canopy',['canopy']),('Upper engine',['nacelle']),('Fin',['fin']),('Front near engine',['pod_0']),('Rear near engine',['pod_1']),('Tail engine',['pod_2']),('Front far engine',['pod_0m']),('Rear far engine',['pod_1m'])): lo,hi=E_(ks[0]); v=abs(K.volume(B[ks[0]])); rows.append([n]+[g(x) for x in np.c_[lo,hi].ravel()]+[f'{v/1000:.1f}'])
f.bg.text(286,281,'Size of every part · حدود كل جزء',fontsize=8,weight='bold'); table(f,286,278,[24]+[13]*6+[18],['Part','x from','x to','y from','y to','z from','z to','Volume cm³'],rows)
f.bg.text(286,222,'How to use this file',fontsize=8,weight='bold')
for i,t in enumerate(('1. Pick the plane written on the page (Side, Front or Top).','2. Offset plane: type Distance, then Tilt and Turn when given.','3. Image: open this PDF, go to the page (it lies at true size, 1:1).','4. Move across / Move up: type the paper centre when it is not 0, 0.','5. Curve: tap the points in order; tap twice at a square (corner).','6. Make profile, then the next page; Loft / Revolve / Project as in the steps sheet.')): f.bg.text(286,215-5*i,t,fontsize=6.8)
pdf.savefig(f); plt.close(f)
# 2 ---- planes
f=sheet('2 Planes and profiles','جدول المستويات والبروفايلات','Distance is typed in Offset plane. Tilt turns the plane round its across line, Turn round its up line. Paper centre = Move across, Move up.')
rows=[[p['no']+F0,part(p),p['plane'].base,g(p['plane'].d),g(p['plane'].tilt),g(p['plane'].turn),'%g, %g'%tuple(p['centre']+0.),'%g × %g'%tuple(p['size']),sum(len(s[0]) for s in p['shapes']),sum(len(s[1]) for s in p['shapes'])]+[g(x) for x in props(p)] for p in P]
for i in(0,1): table(f,12+200*i,284,[9,42,11,14,10,12,18,19,11,12,12,12,15],['Page','Profile','Plane','Distance','Tilt °','Turn °','Paper cen.','Paper','Points','Corners','Width','Height','Area mm²'],[r[:-1] for r in rows[i*36:i*36+36]],h=5.9)
dd=[p['plane'].d for p in P[:13]]; f.bg.text(12,58,'Hull: spacing between planes · المسافات بين مستويات البدن',fontsize=7.5,weight='bold'); a=view(f,(20,32,.75),(-3,303),(-5,22),'')
for i,d in enumerate(dd): a.plot([d,d],[0,10],c=BL,lw=.8); a.text(d,14 if i%2 else 11,g(d),fontsize=5,ha='center',color=BL)
for i,(x,y) in enumerate(zip(dd,dd[1:])): a.text((x+y)/2,(-1.5 if i%2 else 2),g(y-x),fontsize=5,ha='center',color=RD)
a.plot([0,300],[6,6],**cl); pdf.savefig(f); plt.close(f)
# 3 ---- sections
f=sheet('3 Sections','القطاعات الطولية والعرضية','Cut through the finished model: hull, canopy, upper engines, fin, lower engines.')
a=view(f,(22,182,.7),(-20,325),(-52,80),'Longitudinal section y = 0 · قطاع طولي')
COL=dict(hull='k',canopy=BL,nacelle='#00796b',nacelle2='#00796b',fin='#6a1b9a',pod=RD)
for k in SOLID: segs(a,cut(k,1,0.),0,2,c=COL[k.split('_')[0]],lw=.9)
for x in(35,97,140,195,245):
    z=[q[:,:,2] for q in (cut('hull',0,x),cut('canopy',0,x) if 38<x<232 else np.zeros((0,2,3)))]; a.plot([x,x],[-46,72],c=GY,lw=.4,ls=(0,(8,2,2,2))); a.text(x,74,f'x = {x}',fontsize=6,ha='center',color=GY); hi=max(q.max() for q in z if q.size); lo=z[0].min(); a.text(x+1,lo-4,g(lo),fontsize=5.5,color=RD); a.text(x+1,hi+1.5,g(hi),fontsize=5.5,color=RD)
a=view(f,(278,190,.41),(-5,305),(-52,80),'Section y = 39.7, through the front engine')
for k in SOLID: segs(a,cut(k,1,39.7),0,2,c=COL[k.split('_')[0]],lw=.8)
for i,x in enumerate((35,97,140,189,245)):
    a=view(f,(14+133*(i%3),106-72*(i//3),.5),(-112,112),(-52,80),f'Cross-section x = {x}'); a.plot([-105,105],[0,0],**cl); a.plot([0,0],[-46,72],**cl); w=0
    for k in SOLID:
        S=cut(k,0,x); segs(a,S,1,2,c=COL[k.split('_')[0]],lw=.8)
        if k=='hull': w=S[:,:,1].max(); lo,hi=S[:,:,2].min(),S[:,:,2].max(); q=S.reshape(-1,3)[S[:,:,1].argmax()]
    dim(a,(-w,q[2]),(w,q[2]),-49,fs=5.5); dim(a,(0,lo),(0,hi),-108,v=True,fs=5.5); a.text(w,q[2]+3,f'widest at z = {g(q[2])}',fontsize=5,color=RD,ha='center')
f.bg.text(286,60,'Black: hull · Blue: canopy · Green: upper engines\nPurple: fin · Red: lower engines',fontsize=7); pdf.savefig(f); plt.close(f)
# 4 ---- engines
f=sheet('4 Lower engines','المحركات السفلية: الأماكن والميول والمقاسات','Every engine is one Revolve of 360° round its own axis on a tilted Front plane; all five are drawn on their own planes.')
E=[p for p in P if len(p['shapes'])>1]; rows=[]
for i,(p,(n,c)) in enumerate(zip(E,C)):
    s=p['shapes'][0][0]; ax=s[-1]-s[0]; ax/=np.linalg.norm(ax); o=A([-ax[1],ax[0]]); o*=np.sign((s[2]-s[0])@o); q=p['plane'].uv(c*K.FLIP); r=lambda k:(s[k]-q)@o; y=lambda k:(s[k]-q)@ax; a=view(f,(12+80*i,168,1.24),(q[0]-31,q[0]+31),(q[1]-24,q[1]+26),f'{n} engine · page {p["no"]+F0}')
    for (t,co,cc),col in zip(p['shapes'],['k','#1f6f92']+['#00a6c7' if j in(0,3) else '#1f2328' for j in range(6)]):
        for m in(1,-1): z=H.curve(t,co,cc)-q; z=q+np.outer(z@o*m,o)+np.outer(z@ax,ax); a.fill(*z.T,fc=col if col!='k' else '#dfe3e8',ec='k',lw=.5)
    a.plot(*A([q-ax*22,q+ax*22]).T,**cl); a.plot(*q,'+',c=RD,ms=8); a.text(q[0],q[1]+21,'axis · المحور',fontsize=6,color=GY,ha='center')
    for k,nm,off in((7,'R',-17),(4,'R2',-20.5),(2,'r',-24)): dim(a,q-o*r(k)+ax*y(k),q+o*r(k)+ax*y(k),q[1]+off,f'Ø{nm} = {g(2*r(k))}')
    ang=np.degrees(np.arctan2(o[1],o[0])); rows.append([n,p['no']+F0]+[g(v) for v in c]+[g(p['plane'].d),g(p['plane'].tilt),f'{ang:.1f}']+[g(2*r(k)) for k in(7,6,4,2)]+[g(abs(y(k))) for k in(6,4,2,0)]+[p['plane'].base])
f.bg.text(14,150,'Places and sizes · الأماكن والمقاسات',fontsize=8,weight='bold'); table(f,14,147,[17,11,15,15,15,21,17,22,21,21,21,21,20,20,20,20,16],['Engine','Page','Centre x','Centre y','Centre z','Plane distance','Plane tilt °','Slope in plane °','Ø at hull','Ø edge 1','Ø edge 2','Ø mouth','Depth edge 1','Depth edge 2','Depth mouth','Depth floor','Plane'],rows,h=6)
rows=[]
for p,(n,c) in zip(E,C):
    s=p['shapes'][0][0]; ax=s[-1]-s[0]; ax/=np.linalg.norm(ax); o=A([-ax[1],ax[0]]); o*=np.sign((s[2]-s[0])@o); q=p['plane'].uv(c*K.FLIP)
    for j,(t,_,_) in enumerate(p['shapes'][1:]): z=(t-q)@o; w=(t-q)@ax; rows.append([n if j==0 else '',('Floor','Light ring 1','Dark ring 1','Light ring 2','Dark ring 2','Dark ring 3','Dark ring 4')[j],g(2*max(z.min(),0)),g(2*z.max()),g(abs(w).min()),g(abs(w).max()),('Blue glass','Ice glass','Deep glass','Ice glass','Deep glass','Deep glass','Deep glass')[j]])
f.bg.text(14,104,'Light and rings inside the mouth · الإضاءة والحلقات',fontsize=8,weight='bold')
at=[k for k,r in enumerate(rows) if r[0]]+[len(rows)]
for i in range(5): table(f,12+80*i,98,[14,15,9,9,9,9,14],['Engine','Ring','Ø in','Ø out','From','To','Material'],rows[at[i]:at[i+1]],h=5.4,fs=4.4)
(n0,c0),(n1,c1),(n2,c2),(n3,c3),(n4,c4)=C; f.bg.text(14,48,f'Between centres: front to rear {g(c1[0]-c0[0])} along x · rear to tail {g(c2[0]-c1[0])} along x · front pair {g(abs(c0[1]-c3[1]))} apart · rear pair {g(abs(c1[1]-c4[1]))} apart',fontsize=8,color=RD); pdf.savefig(f); plt.close(f)
# 5 ---- openings and values
f=sheet('5 Openings and values','الفتحات وقيم الأوامر','Project: the outline goes straight along its plane\'s normal onto the body. Wall slope: how far the wall leans in, in % of the depth.'); rows=[]; k=0; pg=0; last=[]; REC=K.REC
for i,l in enumerate(REC[:NS]):
    if l.startswith('chip Page ›'): pg+=1
    if l in('chip Make profile',): last.append(max(pg-F0+1,1))
    if l.startswith('made'): last=[]
    if l in('chip Groove','chip Opening'):
        v={x[5:].split('=')[0]:x.split('=')[1] for x in REC[i:i+4] if x.startswith('type')}
        for n in last: p=P[n-1]; w=props(p); lo=H.curve(*p['shapes'][0]).min(0); hi=H.curve(*p['shapes'][0]).max(0); rows.append([n+F0,part(p),REC[i-1].split()[1],l[5:],v.get('Width','–'),v.get('Depth','–'),v.get('Wall slope %','–'),f"{p['plane'].base} {g(p['plane'].d)}"]+[g(x) for x in(*lo,*hi,*w)])
        last=[]
table(f,14,280,[12,42,18,20,18,18,24,24]+[24]*4+[20,20,22,24],['Page','Outline','Body','Tool','Width','Depth','Wall slope %','Plane','across from','up from','across to','up to','Length','Height','Area mm²','Perimeter'],rows,h=6.4)
y=280-6.4*(len(rows)+2)-8; f.bg.text(14,y,'Lofts, cuts and other tools · باقي الأوامر',fontsize=8,weight='bold'); q=[p['no']+F0 for p in P]; pr=lambda s:[p['no']+F0 for p in P if p['en'].startswith(s)]; R=lambda s:f'{pr(s)[0]}–{pr(s)[-1]}'
rows=[['Hull','Loft','Smooth, Round ends',R('Hull profile')],['Canopy','Loft','Smooth',R('Canopy')],['Upper engine','Loft','Smooth',R('Upper engine')],['Intake duct (cutter)','Loft','Straight, 7 sections',R('Intake duct')],['Duct lining','Loft','Straight, 6 sections',R('Duct lining')],['Engine, lining, hull','Subtract','the duct','–'],['Engine, hull','Subtract','the lining','–'],['Fin','Loft','Straight',R('Fin')],['Lower engines','Revolve','360° round the axis',f'{E[0]["no"]+F0}–{E[-1]["no"]+F0}'],['All near-side parts','Mirror','across the centre plane y = 0','–'],['Surface lines','Surface lines',f'{len(ink["n"])} lines, thickness {ink["w"].min():.2f} to {ink["w"].max():.2f}',f'{TOTAL-len(SK)+1}–{TOTAL}'],['Field lines','Field line',f'{len(LN)} lines, thickness and threads in the steps','–']]
table(f,14,y-3,[36,40,90,26],['Part','Tool','Values','Pages'],rows,h=5.8)
f.bg.text(220,y,'Materials · الخامات',fontsize=8,weight='bold'); table(f,220,y-3,[60,50,40],['Parts','Material','Colour'],[['Hull, canopy, upper engines, fin','Chrome (white)','#e8ebef'],['Lower engines','Engine white','#eef0f3'],['Engine floor','Blue glass','#1f6f92'],['Light rings','Ice glass','#5f9fb6'],['Field lines','Glow','#35e6ff'],['Dark rings of the engines','Deep glass','#1b5468'],['Surface lines','Matte black','#1f2328'],['Duct lining, panes','Brushed steel','#c9ced4']],h=5.8)
pdf.savefig(f); plt.close(f)
# 6 ---- steps
f=sheet('6 Build steps','خطوات البناء بنفس أرقام الفيديو','The number is the one in the video\'s caption.'); n=len(SAY); c=int(np.ceil(n/3))
for i,(no,ar,en) in enumerate(SAY):
    x=13+133*(i//c); y=281-(245/c)*(i%c); f.bg.text(x,y,no.split('/')[0],fontsize=6.4,weight='bold',color=BL,va='center'); f.bg.text(x+7,y,en,fontsize=5.4,va='center'); f.bg.text(x+130,y,ar[:46],fontsize=5.4,va='center',ha='right',color='#333333') if len(en)<44 else None
pdf.savefig(f); plt.close(f); assert NP[0]==F0,NP
# ---- a page a profile, 1:1
for p in P:
    W,Hh=p['size']; cu,cv=p['centre']; NP[0]+=1; f=plt.figure(figsize=(W/25.4,Hh/25.4)); a=f.add_axes([0,0,1,1]); a.axis('off'); a.set_xlim(cu-W/2,cu+W/2); a.set_ylim(cv-Hh/2,cv+Hh/2); L,Bt,Rt,Tp=cu-W/2,cv-Hh/2,cu+W/2,cv+Hh/2
    a.add_patch(plt.Rectangle((L+2,Bt+2),W-4,Hh-4,fill=False,lw=.6)); S=[H.curve(*s) for s in p['shapes']]; q=np.concatenate(S); lo,hi=q.min(0),q.max(0); e=max(hi-lo); lw=float(np.clip(e/90,.25,.7)); pl=p['plane']
    if L<0<Rt: a.plot([0,0],[Bt+13,Tp-12],**{**cl,'lw':.25})
    if Bt+13<0<Tp-12: a.plot([L+3,Rt-3],[0,0],**{**cl,'lw':.25})
    for s,k in zip(S,p['shapes']):
        a.plot(*np.r_[s,s[:1]].T,c='#101418',lw=lw)
        if len(S)==1 or s is S[0]:
            for i,(u,v) in enumerate(k[0]): a.plot(u,v,'s' if i in k[1] else 'o',c=RD,ms=float(np.clip(e/14,.9,2.6)),mew=0)
    x,y=hi[0]+9,lo[1]-7; dim(a,(lo[0],lo[1]),(hi[0],lo[1]),y,fs=5.2); dim(a,(hi[0],lo[1]),(hi[0],hi[1]),x,v=True,fs=5.2)
    if L<0<Rt and abs(lo[0]+hi[0])>1: dim(a,(0,hi[1]),(lo[0] if lo[0]>0 else hi[0],hi[1]),hi[1]+6,fs=5.2,c=BL)
    if Bt+13<0<Tp-12 and lo[1]<-.2<.2<hi[1]: dim(a,(lo[0],0),(lo[0],hi[1]),lo[0]-7,v=True,fs=5.2,c=BL); dim(a,(lo[0],lo[1]),(lo[0],0),lo[0]-7,v=True,fs=5.2,c=BL)
    a.text(L+4,Tp-6.2,p['en'],fontsize=6.4,weight='bold'); a.text(Rt-4,Tp-10.6,p['ar'].split(' على ')[0],fontsize=6.4,ha='right')
    t=f"Plane {pl.base} · distance {g(pl.d)}"+(f" · tilt {g(pl.tilt)}°" if pl.tilt else '')+(f" · turn {g(pl.turn)}°" if pl.turn else ''); a.text(L+4,Bt+8.6,t,fontsize=6.2,weight='bold',color=BL); a.text(L+4,Bt+4.2,f"Paper centre {cu+0:g}, {cv+0:g} · from ({g(lo[0])}, {g(lo[1])}) to ({g(hi[0])}, {g(hi[1])}) · 1:1",fontsize=4.8); a.text(Rt-4,Bt+4.2,f'Page {NP[0]}',fontsize=6.4,ha='right',weight='bold')
    pdf.savefig(f); plt.close(f)
# ---- every point
for D in DATA:
    f=sheet(f'Points of pages {D[0]["no"]+F0}–{D[-1]["no"]+F0}','إحداثيات كل النقط','across, up: on the sketch plane, from the plane\'s own origin, as typed or tapped. ■ corner (tapped twice).')
    for i,p in enumerate(D):
        x,y=12+134*(i%3),283-128*(i//3); s=p['shapes'][0]; c=H.curve(*s); lo,hi=c.min(0),c.max(0); k=min(60/max(np.ptp(c[:,0]),1),80/max(np.ptp(c[:,1]),1)); f.bg.text(x,y,f'Page {p["no"]+F0} · {part(p)}',fontsize=7.5,weight='bold'); w=(hi-lo)*k; a=f.add_axes([(x+4+(60-w[0])/2)/420,(y-14-w[1])/297,w[0]/420,w[1]/297]); a.axis('off'); a.set_xlim(lo[0],hi[0]); a.set_ylim(lo[1],hi[1])
        for t in p['shapes']: z=H.curve(*t); a.plot(*np.r_[z,z[:1]].T,c='k',lw=.6,clip_on=False)
        m=c.mean(0)
        for j,q in enumerate(s[0]): a.plot(*q,'s' if j in s[1] else 'o',c=RD,ms=2.2,clip_on=False); o=(q-m)/max(np.linalg.norm(q-m),1e-6)*3.4/k; a.text(*(q+o),j+1,fontsize=4.8,ha='center',va='center',color=BL)
        rows=[[('■ ' if j in s[1] else '')+str(j+1),g(q[0]),g(q[1])] for j,q in enumerate(s[0])]; f.bg.text(x,y-5,f"{p['plane'].base} {g(p['plane'].d)}"+(f" · {g(p['plane'].tilt)}° / {g(p['plane'].turn)}°" if p['plane'].tilt or p['plane'].turn else ''),fontsize=6.2,color=BL); table(f,x+72,y+3,[13,21,21],['Point','across','up'],rows,h=5.2,fs=5.8)
        f.bg.text(x,y-112,'width %s · height %s · area %s · round %s'%tuple(g(v) for v in props(p)),fontsize=6)
    pdf.savefig(f); plt.close(f)
# ---- surface lines
off=np.r_[0,np.cumsum(ink['n'])]; XY=[ink['X'][off[i]:off[i+1]] for i in range(len(ink['n']))]; import cast
for S_ in SK:
    f=sheet(f'Surface lines {S_[0]+1}–{S_[-1]+1}','خطوط السطح: بداية ونهاية وطول وسُمك','Start and end: on the model. The lines are drawn with Surface lines, then Mirror to the far side.'); rows=[]
    for i in S_:
        W=M.surf(XY[i]); W=W[~np.isnan(W[:,0])] if len(W) else W; rows.append([i+1]+([g(v) for v in (*W[0],*W[-1])]+[g(np.linalg.norm(np.diff(W,axis=0),axis=1).sum())] if len(W)>1 else ['–']*7)+[f"{ink['w'][i]:.2f}"])
    rows=[r for r in rows if r[1]!='–']
    for c in range(min(3,-(-len(rows)//46))): table(f,12+133*c,284,[10,16,14,14,16,14,14,14,14],['Line','x start','y','z','x end','y','z','Length','Thick'],rows[c*46:c*46+46] if c<2 else rows[92:],h=5.3,fs=5.)
    pdf.savefig(f); plt.close(f)
# ---- detail sheets
import os; VW='/tmp/w/b/v_%s.png'
f=sheet('Finished model','المجسم النهائي من 6 جهات','Rendered from the same model the steps build.')
for i,(n,t) in enumerate((('near','Near side, from the front'),('rear','Near side, from behind'),('under','From below'),('side','Side'),('top','Top'),('front','Front'))):
    a=f.add_axes([(12+132*(i%3))/420,(158-126*(i//3))/297,130/420,118/297]); a.axis('off')
    if os.path.exists(VW%n): a.imshow(plt.imread(VW%n)); a.set_title(t,fontsize=8,weight='bold',pad=3)
pdf.savefig(f); plt.close(f)
def stations(m,xs):
    R=[]
    for x in xs:
        S=cut(m,0,x)
        if not len(S): continue
        q=S.reshape(-1,3); j=q[:,1].argmax(); y,z=S[:,:,1],S[:,:,2]; o=np.sign((y[:,0]-y.mean())*(z[:,1]-z[:,0])-(z[:,0]-z.mean())*(y[:,1]-y[:,0])); ar=abs(((y[:,0]-y.mean())*(z[:,1]-z.mean())-(y[:,1]-y.mean())*(z[:,0]-z.mean()))*o).sum()/2
        R.append((x,np.ptp(q[:,1]),np.ptp(q[:,2]),q[:,2].max(),q[:,2].min(),q[j,2],ar))
    return R
def stationsheet(en,ar,m,xs,title,xl,yl,k,top):
    f=sheet(en,ar,'Measured on the finished body. Use it to check a loft: cut the body at x and compare.'); R=stations(m,xs); a=view(f,(22,top,k),xl,yl,title); 
    for c in outline(m,0,2): a.plot(*c.T,c='k',lw=.9)
    for x,w,h,hi,lo,zw,_ in R: a.plot([x,x],[lo,hi],c=BL,lw=.3); a.text(x,yl[1]-3,g(x)[:-2] if x==int(x) else g(x),fontsize=4.6,ha='center',color=BL)
    a.plot([r[0] for r in R],[r[5] for r in R],c=RD,lw=.6,ls='--'); f.bg.text(265,top+20,'Red dashes: height of the widest line\nBlue: the stations of the table',fontsize=7)
    n=int(np.ceil(len(R)/2)); H_=['x','Width','Height','Top z','Bottom z','Widest at z','Area mm²']
    for c in(0,1): table(f,14+198*c,top-6,[22,26,26,26,26,30,32],H_,[[g(v) for v in r] for r in R[c*n:c*n+n]],h=min(6.6,(top-40)/(n+1)))
    pdf.savefig(f); plt.close(f)
stationsheet('Hull stations','مقاسات البدن كل 10 مم','hull',[1,3,5]+list(range(10,300,10))+[295,299],'Hull, side view',(-6,310),(-36,56),.72,205)
stationsheet('Canopy stations','مقاسات الكابينة كل 8 مم','canopy',list(range(40,232,8))+[230],'Canopy, side view',(30,240),(10,72),1.05,205)
# the upper engine and the hollow of its intake
f=sheet('Upper engine and intake','المحرك العلوي وتجويف المدخل','The hollow: loft the duct through its 7 sections, subtract it from the engine, the lining and the hull, then subtract the lining from both.')
n=T['nacelle'].reshape(-1,3); lo,hi=n.min(0),n.max(0); near='nacelle' if n[:,1].mean()>0 else 'nacelle2'; n=T[near].reshape(-1,3); lo,hi=n.min(0),n.max(0)
a=view(f,(20,176,1.35),(lo[0]-16,hi[0]+14),(lo[2]-10,hi[2]+12),'Side view · المسقط الجانبي'); [a.plot(*c.T,c='k',lw=.9) for c in outline(near,0,2)]
dim(a,(lo[0],hi[2]),(hi[0],hi[2]),hi[2]+7); dim(a,(lo[0],lo[2]),(lo[0],hi[2]),lo[0]-8,v=True)
a=view(f,(20,42,1.35),(lo[0]-16,hi[0]+14),(lo[1]-14,hi[1]+10),'Top view · المسقط الأفقي'); [a.plot(*c.T,c='k',lw=.9) for c in outline(near,0,1)]
dim(a,(lo[0],lo[1]),(lo[0],hi[1]),lo[0]-8,v=True); dim(a,(lo[0],lo[1]),(hi[0],lo[1]),lo[1]-8)
ys=np.linspace(lo[1]+.22*(hi[1]-lo[1]),lo[1]+.8*(hi[1]-lo[1]),4)
for i,y in enumerate(ys):
    a=view(f,(168+122*(i%2),196-72*(i//2),.98),(lo[0]-6,hi[0]+6),(-8,hi[2]+8),f'Section y = {y:.1f}'); 
    for k in('hull',near): segs(a,cut(k,1,y),0,2,c='k' if k=='hull' else '#00796b',lw=.8)
Q=[p for p in P if p['no']+F0 in range(37+F0,57+F0)]; table(f,168,116,[13,42,17,15,15,20,20,24],['Page','Profile','Distance','Tilt °','Turn °','Width','Height','Area mm²'],[[p['no']+F0,part(p)[:24],g(p['plane'].d),g(p['plane'].tilt),g(p['plane'].turn)]+[g(v) for v in props(p)[:3]] for p in Q],h=4.0,fs=4.8)
f.bg.text(345,104,'Hull: black\nUpper engine: green\nWhite between them:\nthe hollow',fontsize=7); pdf.savefig(f); plt.close(f)
# where every opening sits
f=sheet('Openings map','خريطة أماكن الفتحات','Distances from the nose (x) and from z = 0 or the centre plane (y) to the middle of every outline.')
for box,base,yl,ax,t in(((24,176,1.),'Front',(-36,72),2,'Seen from the side: drawn on Front planes'),((24,46,.98),'Top',(-104,6),1,'Seen from above: drawn on Top planes')):
    a=view(f,box,(-10,312),yl,t); a.plot([-8,310],[0,0],**cl); [a.plot(*(c*([1,1])).T,c='k',lw=.7) for k in SOLID if not(k[-1] in 'm2') and k[:3]!='pod' for c in outline(k,0,ax)]
    for p in P:
        if p['plane'].base!=base or not 22<=p['no']<=36: continue
        q=H.curve(*p['shapes'][0]); m=(q.min(0)+q.max(0))/2; a.plot(*np.r_[q,q[:1]].T,c=BL,lw=.8); a.plot(*m,'+',c=RD,ms=5); a.annotate(f"{p['no']+F0}: {g(m[0])}, {g(m[1])}",m,xytext=(6,7+5*(p['no']%2)),textcoords='offset points',fontsize=5,color=RD)
rows=[[p['no']+F0,part(p)]+[g(v) for v in (lambda q:[*(q.min(0)+q.max(0))/2,q.min(0)[0],q.max(0)[0]])(H.curve(*p['shapes'][0]))]+[g(v) for v in props(p)[:2]] for p in P if 22<=p['no']<=36]
table(f,343,280,[8,24,9,9,9,9],['Page','Outline','Mid','Up','From','To'],[r[:6] for r in rows],h=6.4,fs=4.6); pdf.savefig(f); plt.close(f)
pdf.close(); print(NP[0],TOTAL,'pages',OUT); assert NP[0]==TOTAL

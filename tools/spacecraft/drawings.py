"""Dimensioned drawings (A3, mm) of the hovering spacecraft, from the model measured on the picture. python3 drawings.py OUTDIR"""
import sys,os
import matplotlib; matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.backends.backend_pdf import PdfPages
import cv2
from scene import *
from fit_pods import pod
import fit_nac
OUT=sys.argv[1] if len(sys.argv)>1 else '/tmp/w/drw'; os.makedirs(OUT,exist_ok=True)
nv=np.load('nac.npy'); ar=lambda t:t  # matplotlib 3.11 shapes Arabic itself
plt.rcParams.update({'font.family':'DejaVu Sans','font.size':7,'svg.fonttype':'none'})
BL='#0a4fa3'; RD='#b3261e'; GY='#777777'
pdf=PdfPages(f'{OUT}/spacecraft-drawings.pdf'); PN=[0]
def sheet(title,ti_ar,note=''):
    f=plt.figure(figsize=(16.54,11.69)); PN[0]+=1
    a=f.add_axes([0,0,1,1]); a.axis('off'); a.set_xlim(0,420); a.set_ylim(0,297)
    a.add_patch(plt.Rectangle((8,8),404,281,fill=False,lw=1.2)); a.add_patch(plt.Rectangle((262,8),150,20,fill=False,lw=.8))
    a.text(265,21,title,fontsize=11,weight='bold'); a.text(409,20.5,ar(ti_ar),fontsize=12,ha='right',weight='bold')
    a.text(265,14.5,'SolidSketch · hovering spacecraft · all sizes in mm · x from the nose, y from the centre plane, z up',fontsize=6)
    a.text(265,10.5,f'Sheet {PN[0]} / 7 · A3 · length set to 300 mm',fontsize=6); a.text(12,11,note,fontsize=6.5,color=GY,va='bottom'); f.bg=a; return f
def view(f,box,xl,yl,title):
    """axes in sheet mm, true scale: box = left, bottom, scale"""
    l,b,k=box; w,h=(xl[1]-xl[0])*k,(yl[1]-yl[0])*k; a=f.add_axes([l/420,b/297,w/420,h/297]); a.set_xlim(*xl); a.set_ylim(*yl); a.axis('off')
    a.k=k; a.text((xl[0]+xl[1])/2,yl[1],title+f'   (scale {k:g}:1)',ha='center',va='bottom',weight='bold',fontsize=8); return a
def dim(a,p,q,off,txt=None,v=False,c=RD,fs=6.5):
    """dimension between p and q: horizontal at height off, or (v) upright at x off"""
    p,q=np.asarray(p,float),np.asarray(q,float)
    if v: P,Q=[off,p[1]],[off,q[1]]; val=abs(p[1]-q[1])
    else: P,Q=[p[0],off],[q[0],off]; val=abs(p[0]-q[0])
    for s_,e in((p,P),(q,Q)): a.plot([s_[0],e[0]],[s_[1],e[1]],c=c,lw=.35)
    a.annotate('',xy=P,xytext=Q,arrowprops=dict(arrowstyle='<|-|>',lw=.5,color=c,mutation_scale=6,shrinkA=0,shrinkB=0))
    t=txt or f'{val:.1f}'; m=[(P[0]+Q[0])/2,(P[1]+Q[1])/2]
    a.text(m[0],m[1],t,color=c,fontsize=fs,ha='center',va='center',rotation=90 if v else 0,bbox=dict(fc='white',ec='none',pad=.6))
X=np.r_[0,np.linspace(.002,.998,140),1]; T=np.linspace(0,2*np.pi,181); H=s.hull(X,T); U=np.linspace(0,1,81); C=s.canopy(U,np.linspace(0,np.pi,41))
top,bot=H[...,2].max(1),H[...,2].min(1); wid=H[...,1].max(1); xs=X*L; crest=C[...,2].max(1); cx=C[:,0,0]; cw=C[...,1].max(1)
N=fit_nac.nac(nv); FT={k:surf(v,k.startswith('win')) for k,v in FE.items()}; FT={k:v[~np.isnan(v[:,0])] for k,v in FT.items()}
FI=plane(FIN,[0,1,0],0); near=[(pods[0],0),(pods[1],0)]; far=[(pods[0],1),(pods[1],1)]; tail=[(pods[2],0)]
OPEN={'slotL'}
def edges(a,i,j,pod_l=(),feat=True,mir=False,skip=()):
    for v,m in pod_l:
        P,Q=pod(v,m)
        for q in(P,Q): a.plot(q[:,i],q[:,j],c='k',lw=.8)
        from scipy.spatial import ConvexHull
        z=np.r_[P,Q][:,[i,j]]; h=z[ConvexHull(z).vertices]; a.plot(*np.r_[h,h[:1]].T,c='k',lw=.8)
    if feat:
        for k,q in FT.items():
            if k in skip: continue
            for sg in ((1,-1) if mir else (1,)):
                r=q*[1,sg,1]; r=r if k in OPEN or k.startswith('seam') else np.r_[r,r[:1]]
                a.plot(r[:,i],r[:,j],c=BL,lw=.6)
cl=dict(c=GY,lw=.4,ls=(0,(12,3,2,3)))
# ---------------------------------------------------------------- 1 general arrangement
f=sheet('1 General arrangement','المسقط العام','Blue: windows, intake, slots, panel seams. The far side mirrors the near side (y → −y): the picture shows one side only.')
a=view(f,(18,184,.6),(-15,330),(-60,100),'Side view (near side)')
a.plot(xs,top,'k',lw=1.1); a.plot(xs,bot,'k',lw=1.1); a.plot(cx,crest,'k',lw=1.1); a.plot(C[:,0,0],C[:,0,2],'k',lw=.7); a.plot(H[:,0,0],H[:,0,2],c=GY,lw=.5)
edges(a,0,2,near+tail); a.plot(*np.r_[FI,FI[:1]][:,[0,2]].T,'k',lw=.8); hN=N[...,2].max(1); a.plot(N[N[...,2].argmax(1)*0+np.arange(len(N)),N[...,2].argmax(1),0],hN,'k',lw=.8); a.plot(N[0,:,0],N[0,:,2],'k',lw=.7)
dim(a,(0,0),(300,H[-1,0,2]),-52,'300'); dim(a,(cx[0],C[0,0,2]),(cx[-1],C[-1,0,2]),92); dim(a,(0,0),(cx[0],C[0,0,2]),92)
zt=crest.max(); zb=min(pods[0,2],pods[1,2])-4; dim(a,(cx[crest.argmax()],zt),(150,zb),318,v=True); dim(a,(0,0),(pods[0,0],-25),-42); dim(a,(pods[0,0],-25),(pods[1,0],-25),-42); dim(a,(pods[1,0],-25),(pods[2,0],-15),-42)
a=view(f,(18,31,.58),(-15,330),(-125,125),'Top view')
for q in(1,-1):
    a.plot(xs,q*wid,'k',lw=1.1); a.plot(cx,q*cw,'k',lw=.9); a.plot(*(N[0]*[1,q,1])[:,:2].T,'k',lw=.7)
    e=N*[1,q,1]; a.plot(e[:,0,0],e[:,0,1],'k',lw=.8); a.plot(e[:,-1,0],e[:,-1,1],'k',lw=.8)
a.plot([-8,308],[0,0],**cl); edges(a,0,1,mir=True,skip=('vent','ventI','oval2')); a.plot(FI[:,0],0*FI[:,0],'k',lw=1.6)
i=wid.argmax(); dim(a,(xs[i],-wid[i]),(xs[i],wid[i]),318,v=True); dim(a,(0,0),(xs[i],-wid[i]),-118); dim(a,(200,nv[0]),(200,-nv[0]),285,f'{2*nv[0]:.1f} nacelles',v=True)
a=view(f,(262,184,.6),(-115,115),(-60,100),'Front view')
for q in(1,-1):
    a.plot(q*H[i,:,1],H[i,:,2],'k',lw=1.1); j=crest.argmax(); a.plot(q*C[j,:,1],C[j,:,2],'k',lw=1.); a.plot(q*N[0,:,1],N[0,:,2],'k',lw=.7)
edges(a,1,2,near+far+tail,feat=False); [a.plot(FT[k][:,1]*q,FT[k][:,2],c=BL,lw=.6) for k in('lensO','lensI','win1','slotN') for q in(1,-1)]
a.plot([0,0],[-50,100],**cl); dim(a,(-wid[i],0),(wid[i],0),-52); dim(a,(-pods[0,1],-25),(pods[0,1],-25),-42,f'{2*pods[0,1]:.1f} front pods'); dim(a,(0,zt),(0,zb),108,v=True)
a=view(f,(262,66,.42),(-10,310),(-115,115),'Bottom view')
for q in(1,-1): a.plot(xs,q*wid,'k',lw=1.)
edges(a,0,1,near+far+tail,mir=True,skip=('win1','win2','slotL','slotN','slotR','slotT','oval','lensO','lensI')); a.plot([-8,308],[0,0],**cl)
f.bg.text(262,48,f'Pods: 5 (2 front, 2 rear, 1 tail)     Panel seams: planes x = 108.4 and x = 165.5\nMax beam {2*wid.max():.1f} at x = {xs[i]:.0f}     Crest z = {zt:.1f} at x = {cx[crest.argmax()]:.0f}',fontsize=8,va='center')
pdf.savefig(f); f.savefig(f'{OUT}/sheet1.png',dpi=110); plt.close(f)
# ---------------------------------------------------------------- 2 hull stations
f=sheet('2 Hull stations','مقاطع البدن','Section: y = w·cos(t)^(2/n), z = zc + h·sin(t)^(2/n), n = n top above the chine, n bottom below it. Loft smooth through the stations in order.')
ST=A([0,3,9,20,36,56,80,108.4,135,165.5,195,222,246,267,283,294,298.5,300]); XS=ST/L
HS=s.hull(np.clip(XS,.0005,.9995),T); w_,ht,hb=[bell(v,np.clip(XS,.0005,.9995)) for v in(s.vw,s.vt,s.vb)]; zc=s.mid(XS); eu,el=ex(s.eu,XS),ex(s.el,XS)
a=view(f,(25,166,1.),(-112,112),(-42,72),'Body plan (sections, nose half left / tail half right)')
for k,h in enumerate(HS):
    hh=h[(h[:,1]<=1e-6)] if ST[k]<=135 else h[(h[:,1]>=-1e-6)]; o=np.argsort(hh[:,2],kind='stable')
    t=np.linspace(-np.pi/2,np.pi/2,90); q=s.hull(np.clip(XS[k:k+1],.0005,.9995),t)[0]; sg=-1 if ST[k]<=135 else 1
    a.plot(sg*q[:,1],q[:,2],c=BL if sg<0 else 'k',lw=.7); m=q[45]
    if w_[k]>8: a.text(sg*m[1],m[2],f'{ST[k]:g}',fontsize=4.5,ha='center',va='center',bbox=dict(fc='white',ec='none',pad=.2))
a.plot([0,0],[-40,66],**cl); a.plot([-110,110],[0,0],**cl)
a=view(f,(270,175,.42),(-10,310),(-60,90),'Station planes'); a.plot(xs,top,'k',lw=.9); a.plot(xs,bot,'k',lw=.9); a.plot(H[:,0,0],H[:,0,2],c=GY,lw=.6)
for x in ST: a.plot([x,x],[-45,60],c=RD,lw=.35); 
for x in ST[3:-4]: a.text(x,62,f'{x:g}',rotation=90,fontsize=5,ha='center',va='bottom',color=RD)
rows=[[f'{x:g}',f'{b:.1f}',f'{2*b:.1f}',f'{z:.1f}',f'{u:.1f}',f'{z+u:.1f}',f'{d:.1f}',f'{z-d:.1f}',f'{e1:.2f}',f'{e2:.2f}'] for x,b,z,u,d,e1,e2 in zip(ST,w_,zc,ht,hb,eu,el)]
def table(f,box,head,rows,fs=7):
    a=f.add_axes([box[0]/420,box[1]/297,box[2]/420,box[3]/297]); a.axis('off'); t=a.table(rows,colLabels=head,loc='center',cellLoc='center',bbox=[0,0,1,1]); t.auto_set_font_size(False); t.set_fontsize(fs)
    for (r,c),k in t.get_celld().items(): k.set_linewidth(.4); k.set_facecolor('#e8eef7' if r==0 else 'white')
table(f,(20,34,370,122),['station x','half width w','full width','chine zc','height up h','top z','height down','bottom z','n top','n bottom'],rows)
pdf.savefig(f); f.savefig(f'{OUT}/sheet2.png',dpi=110); plt.close(f)
# ---------------------------------------------------------------- 3 canopy and surface details
f=sheet('3 Canopy, windows, intake, slots','الكابينة والتفاصيل','Outlines are cut into the surface with their side-view shape (x, z). Groove 0.6 wide, 0.4 deep. Intake 5 deep, vent 4 deep.')
a=view(f,(25,166,1.),(20,250),(-30,80),'Side view: details'); a.plot(xs,top,'k',lw=.8); a.plot(cx,crest,'k',lw=1.); a.plot(C[:,0,0],C[:,0,2],'k',lw=.7); a.plot(H[:,0,0],H[:,0,2],c=GY,lw=.4)
edges(a,0,2); 
def bx(k,o,v,c=RD):
    q=FT[k]; return q[:,0].min(),q[:,0].max(),q[:,2].min(),q[:,2].max()
for k,yy in(('win1',74),('win2',74),('lensO',-14),('vent',-22)): x0,x1,z0,z1=bx(k,0,0); dim(a,(x0,z0 if yy<0 else z1),(x1,z0 if yy<0 else z1),yy)
for k,xx in(('win1',36),('lensO',28),('vent',172)): x0,x1,z0,z1=bx(k,0,0); m=x0 if k!='vent' else x1; dim(a,(m,z0),(m,z1),xx,v=True)
CU_=A([0,.03,.08,.15,.25,.35,.45,.55,.65,.75,.85,.93,.98,1.]); Cs=s.canopy(CU_,np.linspace(0,np.pi,61))
rows=[[f'{q[0,0]:.1f}',f'{q[0,1]:.1f}',f'{q[0,2]:.1f}',f'{q[30,2]:.1f}'] for q in Cs]
table(f,(285,120,118,150),['x','half width','base z','crest z'],rows); f.bg.text(344,274,f'Canopy stations (section exponent {s.ce:.2f})',ha='center',weight='bold',fontsize=8)
nm=dict(win1='Front window',win2='Rear window',lensO='Intake rim',lensI='Intake hole',vent='Vent frame',ventI='Vent opening',slotN='Nose slot',slotL='Long groove',oval='Oval port',slotR='Slot 1',slotT='Slot 2',oval2='Belly oval')
rows=[[nm[k],'x']+[f'{v:.1f}' for v in FT[k][:,0]]+['']*(15-len(FT[k])) for k in nm for _ in(0,)]; R=[]
for k in nm:
    for n,j in(('x',0),('y',1),('z',2)): R.append([nm[k] if j==0 else '',n]+[f'{v:.1f}' for v in FT[k][:,j]]+['']*(15-len(FT[k])))
table(f,(20,32,262,126),['outline','']+[str(i+1) for i in range(15)],R,5.2)
pdf.savefig(f); f.savefig(f'{OUT}/sheet3.png',dpi=110); plt.close(f)
# ---------------------------------------------------------------- 4 pods, nacelles, fin
f=sheet('4 Thruster pods, nacelles, fin','المحركات والزعنفة','Pod axis: n = (tan ax, tan ay, −1). Collar: cone from Rt at the hull to Rb at the glowing face, height h; 8 rings on the face.')
rows=[]
for n_,v in(('Front pod (near)',pods[0]),('Front pod (far)',pods[0]*[1,-1,1,1,-1,1,1,1]),('Rear pod (near)',pods[1]),('Rear pod (far)',pods[1]*[1,-1,1,1,-1,1,1,1]),('Tail pod',pods[2])):
    rows.append([n_]+[f'{q:.1f}' for q in v[:3]]+[f'{np.degrees(v[3]):.1f}°',f'{np.degrees(v[4]):.1f}°']+[f'{q:.1f}' for q in v[5:]])
table(f,(20,232,250,45),['pod','x','y','z','ax','ay','Rt','Rb','h'],rows)
v=pods[0]; a=view(f,(22,150,2.4),(-32,32),(-14,16),'Pod section (front)'); Rt,Rb,h=v[5:]; 
a.plot([-Rt,Rt,Rb,-Rb,-Rt],[0,0,-h,-h,0],'k',lw=1.2); a.plot([0,0],[-9,9],**cl); dim(a,(-Rt,0),(Rt,0),8,f'Ø {2*Rt:.1f}'); dim(a,(-Rb,-h),(Rb,-h),-11,f'Ø {2*Rb:.1f}'); dim(a,(Rt,0),(Rb,-h),29,v=True)
RI=[1,.86,.80,.62,.56,.42,.36,.2]
a=view(f,(190,133,2.),(-22,22),(-22,22),'Glowing face (rings)'); t=np.linspace(0,2*np.pi,99)
for q in RI: a.plot(q*Rb*np.cos(t),q*Rb*np.sin(t),c='#0a9ac0',lw=1.)
f.bg.text(190,127,'ring radii / Rb: '+', '.join(f'{q:g}' for q in RI),fontsize=7)
a=view(f,(24,32,1.35),(150,258),(5,86),'Nacelle (engine blister) and fin, side'); a.plot(xs,top,c=GY,lw=.6); a.plot(cx,crest,c=GY,lw=.6)
k=N[...,2].argmax(1); r_=np.arange(len(N)); a.plot(N[r_,k,0],N[r_,k,2],'k',lw=1.); a.plot(N[0,:,0],N[0,:,2],'k',lw=1.); a.plot(N[:,0,0],N[:,0,2],'k',lw=.7); a.plot(*np.r_[FI,FI[:1]][:,[0,2]].T,'k',lw=1.)
dim(a,(N[0,:,0].min(),17),(N[-1,0,0],17),9); dim(a,FI[0,[0,2]],FI[3,[0,2]],80); dim(a,FI[1,[0,2]],FI[2,[0,2]],74)
a=view(f,(215,32,1.45),(150,258),(35,85),'Nacelle, top (y up)'); a.plot(N[:,0,0],N[:,0,1],'k'); a.plot(N[:,-1,0],N[:,-1,1],'k'); a.plot(N[0,:,0],N[0,:,1],'k'); j=(N[:,0,1]-N[:,-1,1]).argmax(); dim(a,(N[j,0,0],N[j,0,1]),(N[j,-1,0],N[j,-1,1]),253,v=True)
Ut=A([0,.1,.25,.4,.55,.7,.85,.95,1.]); Nt=fit_nac.nac(nv,Ut,np.linspace(0,np.pi,25))
table(f,(290,150,112,95),['x at crest','centre y','half width','base z','crest z'],[[f'{q[12,0]:.1f}',f'{(q[0,1]+q[-1,1])/2:.1f}',f'{(q[0,1]-q[-1,1])/2:.1f}',f'{q[0,2]:.1f}',f'{q[12,2]:.1f}'] for q in Nt]); f.bg.text(346,249,'Nacelle stations (near side)',ha='center',weight='bold',fontsize=8)
f.bg.text(290,138,'Fin on the centre plane, 3 thick, run down into the canopy.\nVisible corners (x, z): '+', '.join(f'({q[0]:.1f}, {q[2]:.1f})' for q in FI[:3])+',\n'+', '.join(f'({q[0]:.1f}, {q[2]:.1f})' for q in FI[3:]),fontsize=7,va='top')
pdf.savefig(f); f.savefig(f'{OUT}/sheet4.png',dpi=110); plt.close(f)
# ---------------------------------------------------------------- 5 field lines and floor grid
f=sheet('5 Field lines and floor grid','خطوط المجال وشبكة الأرضية','Each line lies in the upright plane through its pod that faces the camera (one picture gives no depth). s = along the picture, right of the ship middle.')
LN=lines3(); mid=A([150,0,0.]); a=view(f,(14,152,.43),(-260,280),(-300,-5),'Field lines, seen from the camera side')
col={'m':'#0077b6','t':'#22a6c9','l':'#6a4fb3'}
for n_,(pd,k,P,Q) in enumerate(LN):
    q=np.c_[(P-mid)@r0,P[:,2]]; a.plot(*q.T,c=col[k],lw=1.3 if k=='m' else .7); m=q[26 if k!='l' else 20]; a.text(*m,str(n_+1),fontsize=5,ha='center',va='center',bbox=dict(fc='white',ec='none',pad=.1))
    if len(Q): a.plot((Q-mid)@r0,Q[:,2],'v',c='k',ms=2.5)
dim(a,(-200,-24),(-200,-133),-235,'109 pod → grid',v=True)
G=grid(); a=view(f,(20,34,.33),(-20,300),(-160,150),'Floor grid, z = −133 (16 × 16 cells)')
for i_,P in enumerate(G): a.plot(P[:,0],P[:,1],c='k',lw=1.3 if i_%17==8 else .4)
a.plot(xs,wid,c=GY,lw=.6,ls='--'); a.plot(xs,-wid,c=GY,lw=.6,ls='--')
f.bg.text(135,95,'Grid corners (x, y):\n'+'\n'.join(f'({q[0]:.1f}, {q[1]:.1f})' for q in(G[0][0],G[0][1],G[16][1],G[16][0]))+'\nmean side 236, cell ≈ 14.7\nDashed: hull outline above it',fontsize=7,va='top')
R=[]
for n_,(pd,k,P,Q) in enumerate(LN):
    q=np.c_[(P-mid)@r0,P[:,2]]; R.append([str(n_+1),{'ff':'front far','fn':'front near','rf':'rear far','rn':'rear near'}[pd],{'m':'main','t':'thin','l':'loop'}[k]]+[f'{q[i_,0]:.0f}, {q[i_,1]:.0f}' for i_ in(0,8,16,24,32,39)])
table(f,(252,34,152,240),['no.','pod','kind','s, z  start','2','3','4','5','end'],R,5)
pdf.savefig(f); f.savefig(f'{OUT}/sheet5.png',dpi=110); plt.close(f)
# ---------------------------------------------------------------- 6 terrain and base
f=sheet('6 Terrain and base','الأرض والمباني',f'Plan axes: u right, v away from the camera (camera at u = v = 0). Plain z = {GZ:g}; patch 1000 × 590. Depth is chosen, the picture gives only the outline.')
a=view(f,(20,110,.235),(-520,520),(580,1210),'Terrain plan: ridge lines (height above the plain)'); a.add_patch(plt.Rectangle((-HALF,DNEAR),2*HALF,DFAR-DNEAR,fill=False,lw=1.))
for i_,(Q,w) in enumerate(ridges3()):
    q=uv(Q); a.plot(*q.T,c='#8a5a00',lw=1.); a.text(*q[len(q)//2],str(i_+1),fontsize=6,weight='bold')
    for j in range(0,len(q),2): a.text(q[j,0],q[j,1]+4,f'{Q[j,2]-GZ:.0f}',fontsize=4,color=RD,ha='center')
sz=[]
for n_,k,p_,w,l,h in BASE:
    u,vv=at(p_); cs,sn=np.cos(BANG),np.sin(BANG)
    if k in('box','vault'): a.add_patch(plt.Polygon(A([(-1,-1),(1,-1),(1,1),(-1,1)],float)/2*[mm(vv,w),mm(vv,l)]@A([[cs,sn],[-sn,cs]])+[u,vv],fill=False,lw=.5))
    else: a.add_patch(plt.Circle((u,vv),mm(vv,w),fill=False,lw=.4))
    sz.append([n_,k,f'{u:.1f}',f'{vv:.1f}',f'{mm(vv,w)*(1 if k in("box","vault") else 2):.1f}',f'{mm(vv,l):.1f}' if l else '',f'{mm(vv,h):.1f}'])
dim(a,(-HALF,DNEAR),(HALF,DNEAR),585,'1000')
table(f,(275,40,130,232),['part','shape','u','v','Ø or width','length','height'],sz,6); f.bg.text(340,276,'Base on the plain',ha='center',weight='bold',fontsize=8)
rows=[]
for i_,(Q,w) in enumerate(ridges3()):
    q=uv(Q); rows.append([str(i_+1),f'{w}']+[f'{x:.0f}, {y:.0f}, {z-GZ:.0f}' for (x,y),z in zip(q,Q[:,2])]+['']*(8-len(q)))
table(f,(14,32,250,70),['ridge','slope']+[f'u, v, height  {i_+1}' for i_ in range(8)],rows,4.8)
pdf.savefig(f); f.savefig(f'{OUT}/sheet6.png',dpi=110); plt.close(f)
# ---------------------------------------------------------------- 7 check on the picture
f=sheet('7 Check on the picture','المطابقة مع الصورة','The drawing projected back through the measured camera onto the picture.')
K=4; im=cv2.imread('/tmp/w/ref.jpg'); im=cv2.resize(im,None,fx=K,fy=K,interpolation=cv2.INTER_CUBIC)
def pl(P,c,cl_=False,t=2): cv2.polylines(im,[np.round(cam(P)*K).astype(np.int32)],cl_,c,t,cv2.LINE_AA)
from scipy.spatial import ConvexHull
q=cam(H.reshape(-1,3)); cv2.polylines(im,[np.int32(q[ConvexHull(q).vertices]*K)],True,(0,0,255),2,cv2.LINE_AA)
q=cam(C.reshape(-1,3)); pl(C[:,0],(0,120,255))
for k,v in FT.items(): pl(v,(255,80,0),not(k in OPEN or k.startswith('seam')))
for v,m in near+far+tail:
    P,Q=pod(v,m); pl(Q,(0,200,0)); m or pl(P,(0,200,0))
pl(N[0],(200,0,200)); pl(FI,(200,0,200),True)
b=im.copy(); a=f.add_axes([12/420,120/297,396/420,165/297]); a.imshow(b[365*K:590*K,75*K:695*K,::-1]); a.axis('off')
for pd,k,P,Q in LN: pl(P,(0,0,255) if k=='m' else (0,160,255),t=1)
for P in G: pl(P,(0,170,0),t=1)
for Q,w in ridges3(): pl(Q,(0,0,255),t=2)
a=f.add_axes([12/420,32/297,130/420,84/297]); a.imshow(im[555*K:1075*K,32*K:716*K,::-1]); a.axis('off')
rows=[['Hull top line','0.45','1.30'],['Tail top line','0.85','1.48'],['Hull bottom line','0.37','0.78'],['Chine line','0.35','0.82'],['Panel seams','0.52','1.44'],['Canopy base','0.57','1.17'],['Pods (all rims)','0.24 – 1.98','3.05'],['Nacelle','0.5 – 0.8','1.42'],['Floor grid','–','3.4']]
table(f,(160,34,95,80),['compared line','rms, pixels','largest, pixels'],rows,6.5)
f.bg.text(262,112,'Picture: 864 × 1152 pixels, 1 pixel ≈ 0.4 mm on the ship.\n\nRead from the picture: every outline that faces the camera.\nAssumed: the far side mirrors the near side; the bottom between\nthe pods is smooth; the depth of field lines, terrain and base.',fontsize=8,va='top')
pdf.savefig(f); f.savefig(f'{OUT}/sheet7.png',dpi=110); plt.close(f); pdf.close(); print('ok')
# ---------------------------------------------------------------- DXF of the same curves, 3D, one layer per part
import ezdxf
d=ezdxf.new('R2010'); d.units=4; ms=d.modelspace()
def dx(P,layer,close=False): ms.add_polyline3d([tuple(map(float,q)) for q in P],close=close,dxfattribs={'layer':layer})
for h in HS[1:-1]: dx(h[:-1],'HULL_STATIONS',True)
for q in Cs[1:-1]: dx(q,'CANOPY_STATIONS')
for k,v in FT.items():
    for sg in(1,-1): dx(v*[1,sg,1],'DETAILS',not(k in OPEN or k.startswith('seam')))
for v,m in near+far+tail:
    for q in pod(v,m): dx(q[:-1],'PODS',True)
for q in Nt:
    for sg in(1,-1): dx(q*[1,sg,1],'NACELLES')
dx(FI,'FIN',True)
for _,k,P,_q in LN: dx(P,'FIELD_LINES')
for P in G: dx(P,'GRID')
for Q,w in ridges3(): dx(Q,'RIDGES')
d.saveas(f'{OUT}/spacecraft-curves.dxf')

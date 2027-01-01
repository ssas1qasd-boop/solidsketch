"""Step 5. Charts and explanatory drawings (matplotlib). Needs output/results.json from calc.py."""
import json
from pathlib import Path
import numpy as np, matplotlib; matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib import font_manager as fm
from matplotlib.patches import FancyBboxPatch,Circle,FancyArrowPatch,Rectangle,Polygon
ROOT=Path(__file__).resolve().parent.parent; OUT=ROOT/'output'/'images'; OUT.mkdir(parents=True,exist_ok=True)
for f in (ROOT/'input'/'fonts').glob('*.ttf'): fm.fontManager.addfont(str(f))
plt.rcParams.update({'font.family':['Noto Naskh Arabic','DejaVu Sans'],'axes.unicode_minus':False,'mathtext.fontset':'dejavusans','font.size':13,'axes.spines.top':False,'axes.spines.right':False,'axes.edgecolor':'#667','axes.grid':True,'grid.color':'#e4e7ec','axes.axisbelow':True,'axes.labelcolor':'#223','xtick.color':'#445','ytick.color':'#445','svg.fonttype':'path','axes.titleweight':'bold'})
B,O,G,R_,K,S='#1f5fa8','#e0812f','#2c8f6f','#b8232f','#39424e','#8fa3b8'
R=json.load(open(ROOT/'output'/'results.json'))
from matplotlib.ticker import FuncFormatter
PL=FuncFormatter(lambda v,_:f'{v:,.0f}' if v>=1 else f'{v:g}')
def save(f,n): f.savefig(OUT/f'{n}.png',dpi=200,bbox_inches='tight',facecolor='white'); plt.close(f); print(n)
# 1 Isp against temperature
f,a=plt.subplots(figsize=(8.6,4.6)); q=R['isp_T']; a.fill_between(q['T'],q['fr'],q['eq'],color=B,alpha=.15); a.plot(q['T'],q['eq'],color=B,lw=2.6); a.plot(q['T'],q['fr'],color=B,lw=1.6,ls='--')
a.text(2990,1012,'الحد المثالي المحسوب',color=B,ha='right',fontsize=13)
for T,i,n,dx,dy in ((2739,894,'المحرك المختار',45,-52),(2695,875,'محرك روفر الصغير',-40,-62),(2790,909,'فئة 111 كيلونيوتن',30,-26),(2940,945,'وقود محسَّن (متوقع)',22,-14),(2550,875,'بيوي 1968',-95,-40)):
    a.plot(T,i,'o',ms=9,color=R_ if n=='المحرك المختار' else O); a.annotate(n,(T,i),(T+dx,i+dy),fontsize=12.5,color=K,arrowprops=dict(arrowstyle='-',color='#9aa6b5',lw=1))
a.axhline(450,color=S,lw=1.4); a.text(1815,462,'أفضل محرك كيميائي، نحو 450 ثانية',fontsize=12,color='#5a6b7d')
a.set(xlim=(1800,3200),ylim=(420,1060),xlabel='حرارة الهيدروجين قبل الفوهة (كلفن)',ylabel='الدفع النوعي (ثانية)'); save(f,'fig-isp')
# 2 decay heat
t=np.geomspace(1,2.6e6,400); tb=R['stage']['burn_min']*60; W=.0622*(t**-.2-(t+tb)**-.2)*157e3
f,a=plt.subplots(figsize=(8.6,4.3)); a.loglog(t,W,color=R_,lw=2.6)
for x,n in ((1,'ثانية'),(60,'دقيقة'),(3600,'ساعة'),(86400,'يوم'),(604800,'أسبوع')):
    y=.0622*(x**-.2-(x+tb)**-.2)*157e3; a.plot(x,y,'o',color=R_,ms=8); a.annotate(n+f'\n{y:,.0f} كيلوواط' if y>=1 else n+f'\n{y:.1f} كيلوواط',(x,y),(x*1.35,y*1.25),fontsize=12)
a.set(xlabel='الزمن بعد الإيقاف (ثانية)',ylabel='الحرارة المتبقية (كيلوواط)',xlim=(.8,4e6),ylim=(.1,3e4)); a.xaxis.set_major_formatter(PL); a.yaxis.set_major_formatter(PL); save(f,'fig-decay')
# 3 delta v
f,a=plt.subplots(figsize=(8.6,3.9)); L=['المحرك الثالث وحده\n(ميثان وأكسجين)','المرحلة بوقود\nميثان وأكسجين، نفس الكتلة','المرحلة بوقود\nهيدروجين وأكسجين، نفس الكتلة','المرحلة النووية']; v=[643,2473,3308,4547]
b=a.barh(L,v,color=[S,S,S,R_],height=.62); [a.text(x+50,i,f'{x:,}',va='center',fontsize=13,color=K) for i,x in enumerate(v)]
a.axvline(R['orbit']['escape_dv'],color=K,lw=1.4,ls='--'); a.text(R['orbit']['escape_dv']+30,3.48,'الإفلات من مدار 400 كم',fontsize=11.5,color=K); a.grid(axis='y',visible=False)
a.set(xlabel='التغير في السرعة (متر في الثانية)',xlim=(0,5200),ylim=(-.5,3.8)); save(f,'fig-dv')
# 4 tests
f,a=plt.subplots(figsize=(8.6,4.6)); D=[('كيوي أ 1959',70,5),('فيبوس 1أ',1100,10.5),('فيبوس 1ب',1100*1.27,30),('فيبوس 2أ',4100,12),('بيوي',500,40),('إن آر إكس أ5',1000,30.75),('إن آر إكس أ6',1100,62)]
OFF={'كيوي أ 1959':(1.5,0),'فيبوس 1أ':(1.5,120),'فيبوس 1ب':(1.5,120),'فيبوس 2أ':(1.5,0),'بيوي':(-1.5,-330),'إن آر إكس أ5':(1.5,-240),'إن آر إكس أ6':(-9,160)}
D=[d for d in D if d[0]!='فيبوس 1ب']
for n,p,m in D: a.plot(m,p,'o',ms=10,color=B); a.annotate(n,(m,p),(m+OFF[n][0],p+OFF[n][1]),fontsize=12.5,color=K)
a.plot(49.2,157,'*',ms=20,color=R_); a.annotate('محرك المركبة، المطلوب',(49.2,157),(51,120),fontsize=12.5,color=R_)
a.set(xlabel='زمن التشغيل عند القدرة العالية (دقيقة)',ylabel='القدرة الحرارية (ميغاواط)',xlim=(0,72),ylim=(-100,4600)); save(f,'fig-tests')
# 5 along the nozzle
q=R['axis']; x=np.array(q['x']); f,ax=plt.subplots(3,1,figsize=(8.6,6.6),sharex=True,gridspec_kw=dict(height_ratios=[1.15,1,1],hspace=.16))
r=np.array(q['r_mm']); ax[0].fill_between(x,-r,r,color='#f3d9bf'); ax[0].plot(x,r,color=K); ax[0].plot(x,-r,color=K); ax[0].set_ylabel('نصف القطر (مم)'); ax[0].axvline(0,color=R_,lw=1,ls=':'); ax[0].text(.03,480,'العنق',color=R_)
ax[1].plot(x,q['T'],color=R_,lw=2.4); ax[1].set_ylabel('الحرارة (كلفن)',color=R_); z=ax[1].twinx(); z.plot(x,np.array(q['v'])/1e3,color=B,lw=2.4); z.set_ylabel('السرعة (كم/ث)',color=B); z.grid(False); z.spines['right'].set_visible(True)
ax[2].semilogy(x,np.array(q['q'])/1e6,color=O,lw=2.4); ax[2].set_ylabel('تدفق الحرارة إلى الجدار\n(ميغاواط لكل متر مربع)'); ax[2].set_xlabel('المسافة من العنق على امتداد المحور (متر، بالحجم الحقيقي)'); ax[2].axvspan(x[0],1.22,color=B,alpha=.08); ax[2].text(.62,25,'الجزء المبرَّد بالقنوات',color=B)
ax[2].yaxis.set_major_formatter(PL); save(f,'fig-nozzle')
# 6 duty cycle (drawn, not computed)
f,a=plt.subplots(figsize=(8.6,3.7)); T=[0,.6,1.1,6,6.25,6.6,7.4,8.2,9.2,10]; Pn=[0,.12,1,1,.14,.07,.045,.03,.02,.016]; Hn=[.05,.25,1,1,.3,.16]
a.plot(T,Pn,color=R_,lw=2.6); a.fill_between(T,Pn,color=R_,alpha=.1); a.plot([0,.6,1.1,6,6.25,6.6,7.2],[.06,.22,1.05,1.05,.32,.17,.1],color=B,lw=2.2)
for c in (7.6,8.3,9.1): a.plot([c,c,c+.12,c+.12],[0,.1,.1,0],color=B,lw=2.2)
for xx,n in ((.5,'بدء'),(3.5,'تشغيل مستقر'),(6.35,'إيقاف'),(8.6,'تبريد بنبضات هيدروجين')): a.text(xx,1.15,n,ha='center',fontsize=13,color=K)
for xx in (1.1,6,7.3): a.axvline(xx,color='#c5ccd6',lw=1)
a.text(3.5,.84,'قدرة المفاعل',color=R_,ha='center'); a.text(3.5,1.045,'',color=B); a.text(7.9,.33,'تدفق الهيدروجين',color=B,ha='center'); a.annotate('',(7.66,.11),(7.9,.31),arrowprops=dict(arrowstyle='->',color=B))
a.set(xticks=[],yticks=[],xlim=(0,10),ylim=(0,1.28),xlabel='الزمن (الرسم توضيحي وليس بمقياس)'); a.grid(False); save(f,'fig-cycle')
# 7 fission drawing
f,a=plt.subplots(figsize=(9,3.9)); a.set(xlim=(0,18),ylim=(0,7.6)); a.axis('off')
def ball(x,y,r,c,n=18,seed=1):
    rg=np.random.default_rng(seed); a.add_patch(Circle((x,y),r,color=c,alpha=.25))
    for k in range(n): rr=r*.8*rg.random()**.5; th=rg.random()*6.28; a.add_patch(Circle((x+rr*np.cos(th),y+rr*np.sin(th)),.2,color=[c,K][k%2],ec='white',lw=.5))
ar=lambda p,q,c,l=2: a.add_patch(FancyArrowPatch(p,q,arrowstyle='-|>',mutation_scale=18,color=c,lw=l))
a.add_patch(Circle((1,3.9),.2,color=B)); ar((1.35,3.9),(3.1,3.9),B); a.text(1.9,4.35,'نيوترون بطيء',ha='center',color=B,fontsize=12.5)
ball(4.6,3.9,1.25,O,34); a.text(4.6,2.05,'نواة يورانيوم 235',ha='center',fontsize=13); ar((6.1,3.9),(7.3,3.9),K)
ball(8.9,5.3,.85,R_,18,2); ball(8.9,2.5,.95,R_,20,3); ar((9.8,5.6),(11.6,6.2),R_,3); ar((9.9,2.2),(11.6,1.6),R_,3); a.text(11.9,6.15,'شظيتان سريعتان، نحو 200 ميغا إلكترون فولت للانشطار',fontsize=12,color=R_,va='center',ha='left') if 0 else a.text(12.0,6.3,'شظيتا انشطار:\nمعظم الطاقة حركة، فحرارة',fontsize=12.5,color=R_,va='center',ha='left')
for y,c in ((4.6,0),(3.9,1),(3.2,0)): ar((9.9,3.9+(y-3.9)*.3),(12,y),B); a.add_patch(Circle((12.25,y),.17,color=B))
a.text(12.7,3.9,'2 إلى 3 نيوترونات جديدة:\nواحد يكفي لاستمرار التفاعل',fontsize=12.5,color=B,va='center',ha='left'); a.text(12.0,1.5,'حرارة في جدار القناة\nتنتقل إلى الهيدروجين',fontsize=12.5,color=R_,va='center',ha='left')
save(f,'fig-fission')
# 8 flow path
f,a=plt.subplots(figsize=(10.4,5.6)); a.set(xlim=(0,20.5),ylim=(0,11)); a.axis('off')
def box(x,y,w,h,n,c,fc='white',fs=12.5): a.add_patch(FancyBboxPatch((x,y),w,h,boxstyle='round,pad=.05,rounding_size=.2',fc=fc,ec=c,lw=2)); a.text(x+w/2,y+h/2,n,ha='center',va='center',fontsize=fs,color=K)
box(.3,4.3,2.9,2.4,'خزان هيدروجين\nسائل\n20 كلفن',B,'#e6effa'); box(4.2,4.6,2.0,1.8,'المضخة',B,'#e6effa'); box(7.2,4.6,2.0,1.8,'التوربين',O,'#fbeadb')
a.plot([6.25,7.15],[5.5,5.5],color=K,lw=5); a.text(6.7,5.0,'عمود',ha='center',fontsize=10.5)
a.add_patch(Rectangle((11,3.6),5.2,3.8,fc='#f6f1ea',ec=K,lw=2)); a.add_patch(Rectangle((12.4,4.5),3.6,2.0,fc='#f0a264',ec=K)); a.text(14.2,5.5,'قلب المفاعل\n(كتلة مصمتة في النموذج)',ha='center',va='center',fontsize=11.5)
for y in (6.62,3.72): a.add_patch(Rectangle((12.4,y),3.6,.66,fc='#a8d3c2',ec=K)); a.text(14.2,y+.33,'عاكس وأسطوانات تحكم',ha='center',va='center',fontsize=10.5)
a.add_patch(Rectangle((11.75,3.72),.45,3.56,fc='#9fb2cc',ec=K)); a.plot([11.5,11.5],[3.8,7.2],color=K,lw=1.6)
a.add_patch(Polygon([(16.2,7.0),(17.3,5.75),(20.2,7.2),(20.2,3.8),(17.3,5.25),(16.2,4.0)],fc='#f3d9bf',ec=K,lw=2))
def path(P,c,l=4):
    P=np.array(P); a.plot(P[:-1,0],P[:-1,1],color=c,lw=l,solid_joinstyle='round'); a.add_patch(FancyArrowPatch(P[-2],P[-1],arrowstyle='-|>',mutation_scale=22,color=c,lw=l,shrinkA=0,shrinkB=0))
path([(3.25,5.5),(4.15,5.5)],B); path([(5.2,6.5),(5.2,9.9),(19.3,9.9),(19.3,6.85)],B); path([(19.1,6.55),(17.3,5.95),(16.3,7.1)],'#4d8fd0'); path([(16.0,7.55),(11.3,7.55),(11.25,7.0)],'#7a9fc4',3)
path([(11.25,6.9),(11.25,8.5),(8.6,8.5),(8.6,6.5)],O); path([(8.2,4.5),(8.2,2.3),(11.65,2.3),(11.65,3.6)],O); path([(12.3,5.5),(12.95,5.5)],R_,3); path([(15.4,5.5),(18.6,5.5)],R_,6)
for i,(x,y) in enumerate([(3.7,6.1),(5.2,8.6),(18.0,7.05),(13.7,8.0),(9.9,8.5),(9.9,2.3),(12.3,3.2),(18.9,5.5)],1): a.add_patch(Circle((x,y),.36,color=R_,zorder=5)); a.text(x,y-.02,str(i),color='white',ha='center',va='center',zorder=6,fontsize=13,fontweight='bold')
save(f,'fig-flow')
# 9 propellant volumes
f,a=plt.subplots(figsize=(8.6,3.4)); n=['الميثان والأكسجين','الهيدروجين والأكسجين','الهيدروجين وحده (النووي)']; v=[37.774/.83,19.087/.36,R['stage']['lh2_m3']]; m=[37.8,19.1,11.5]
a.barh(n,v,color=[S,S,R_],height=.58); [a.text(x+3,i,f'{x:.0f} م³، {mm} طن',va='center',fontsize=13) for i,(x,mm) in enumerate(zip(v,m))]; a.set(xlim=(0,215),xlabel='حجم الوقود اللازم لنفس التغير في السرعة (متر مكعب)'); a.grid(axis='y',visible=False); save(f,'fig-volume')
# 10 shield geometry (to scale along the axis, real metres)
f,a=plt.subplots(figsize=(10,3.3)); X=lambda x:x*.04; xs=np.linspace(0,760,50); z=R['shield']
d=np.load(ROOT/'input'/'craft-v1-mesh.npz')['v']; a.fill([0,12,12,0],[0,0,0,0]); 
a.add_patch(Polygon([(0,.05),(3,1.2),(7,2.0),(12,1.0),(12,-.6),(4,-1.4)],fc='#d5dbe3',ec=K)); a.text(6,.1,'المركبة\n4 أفراد',ha='center',va='center',fontsize=11.5)
a.add_patch(FancyBboxPatch((14.2,-2.3),9.3,4.6,boxstyle='round,pad=0,rounding_size=1.4',fc='#f6ecc7',ec=K)); a.text(18.8,0,'خزان الهيدروجين',ha='center',va='center'); a.add_patch(Rectangle((X(762),-.64),X(14.5),1.28,fc='#9fcbd8',ec=K)); a.add_patch(Rectangle((X(792.75),-.3),.89,.6,fc='#f0a264',ec=K))
u=lambda x,s: s*min(7.4+8.55*((730+xe)-x)/(xe-32.45) for xe in (62.75,85.0))*.04
for s in (1,-1): a.plot([X(762.5),0],[s*.638,u(0,s)],color=R_,lw=1.8,ls='--')
a.text(6.5,5.3,'حدود الظل الكامل للدرع',color=R_,fontsize=12); a.annotate('',(X(803),-5.2),(4,-5.2),arrowprops=dict(arrowstyle='<->',color=K)); a.text(18,-5.05,'نحو 28 متراً من الطاقم إلى القلب',ha='center',va='bottom'); a.text(31,1.0,'الدرع',ha='center',fontsize=12); a.text(32.3,-1.1,'القلب',ha='center',fontsize=12)
a.set(xlim=(-1,37),ylim=(-5.8,6.3)); a.set_aspect('equal'); a.axis('off'); a.add_patch(Polygon([(33.0,.1),(36,.65),(36,-.65),(33.0,-.1)],fc='#555',ec=K)); save(f,'fig-shadow')

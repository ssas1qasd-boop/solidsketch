"""Step 0. All numbers of the report. Writes output/results.json. Sources of the inputs are listed in the report.
Scope: thermodynamics, flow, trajectory and public radiation data only. Nothing about fuel quantity, core loading or criticality."""
import json,math,warnings
from pathlib import Path
import numpy as np, cantera as ct
from scipy.integrate import solve_ivp
from CoolProp.CoolProp import PropsSI as P
warnings.filterwarnings('ignore'); ct.suppress_thermo_warnings()
ROOT=Path(__file__).resolve().parent.parent; g=9.80665; LBF=4.4482216; R={}
SP=[s for s in ct.Species.list_from_file('nasa_gas.yaml') if s.name in('H2','H')]
def expand(T0,p0,mode='eq',n=900):
    """isentropic expansion of hydrogen; returns rows p,T,rho*v,v and chamber data. Below 200 K the property fit is extrapolated (small effect on the result)."""
    gas=ct.Solution(thermo='ideal-gas',species=SP); gas.TPX=T0,p0,'H2:1'; gas.equilibrate('TP'); h0,s0,x0=gas.h,gas.s,gas.X.copy(); a=[]
    for r in np.geomspace(.9995,1e-5,n):
        p=p0*r
        if mode=='eq': gas.SP=s0,p; gas.equilibrate('SP',rtol=1e-8)
        else: gas.SPX=s0,p,x0
        v=(2*max(h0-gas.h,0))**.5; a.append((p,gas.T,gas.density*v,v,v/gas.sound_speed))
        if gas.T<100: break
    return np.array(a),h0,x0[gas.species_index('H')]
def nozzle(T0,p0,eps,mode='eq'):
    a,h0,xH=expand(T0,p0,mode); i=a[:,2].argmax(); G=a[i,2]; e=G/a[:,2]; k=np.where((e>=eps)&(np.arange(len(a))>i))[0][0]
    p,T,_,v,M=a[k]; isp=(v+p*eps/G)/g
    return dict(isp=isp,cstar=p0/G,Cf=isp*g*G/p0,Te=T,pe=p,Me=M,xH=xH,h0=h0),a,e,i
# published engines: thrust N, Isp s, T K, p Pa, area ratio, power W (Borowski 2015)
ENG={'small':(7520*LBF,894,2739,565*6894.757,300,157e6),'SNRE':(16400*LBF,875,2695,450*6894.757,100,367e6),'25klbf':(25000*LBF,909,2790,1000*6894.757,300,563e6)}
hl=P('H','T',20.3,'Q',0,'ParaHydrogen'); h298=P('H','T',298.15,'P',101325,'ParaHydrogen')
F,ISP,T0,p0,eps,Pw=ENG['small']; md=F/ISP/g
n,a,e,i=nozzle(T0,p0,eps); nf=nozzle(T0,p0,eps,'fr')[0]; At=F/n['Cf']/p0
R['nozzle']=dict(eq=n,frozen=nf,throat_mm=2e3*(At/math.pi)**.5,exit_mm=2e3*(eps*At/math.pi)**.5,ratio_real_ideal=ISP/n['isp'])
R['power']={}
for k,(f,s,T,p,ep,pw) in ENG.items():
    h=expand(T,p,n=30)[1]+h298-hl; m=f/s/g; R['power'][k]=dict(mdot=m,MJ_kg=h/1e6,MW=m*h/1e6,published_MW=pw/1e6,jet_MW=.5*f*s*g/1e6)
R['lh2']=dict(rho=P('D','T',20.3,'Q',0,'ParaHydrogen'),latent=(P('H','T',20.3,'Q',1,'ParaHydrogen')-hl)/1e3)
TT=np.arange(1800,3301,100.); R['isp_T']=dict(T=list(TT),eq=[nozzle(t,p0,eps)[0]['isp'] for t in TT],fr=[nozzle(t,p0,eps,'fr')[0]['isp'] for t in TT])
# axial distribution in the real contour of the model (1:40)
import importlib.util
def contour():
    from parts import rad,XT,XE; return rad,XT,XE
rad,XT,XE=contour(); xs=np.concatenate([np.linspace(91,XT,40),np.linspace(XT,XE,120)[1:]]); rt=rad(XT); row=[]
ph=ct.Solution('gri30.yaml'); D=2*rt*.04
for x in xs:
    er=(rad(x)/rt)**2; j=np.arange(len(a)); br=(j<=i) if x<=XT else (j>=i); le,o=np.log(e[br]),None; o=np.argsort(le); I_=lambda c:float(np.interp(math.log(max(er,1)),le[o],a[br][o,c])); p_,T_,v_,M_=I_(0),I_(1),I_(3),I_(4); row.append((float((x-XT)*.04),float(rad(x)*40),float(T_),float(p_),float(M_),float(v_)))
# Bartz estimate of wall heat flux, wall 800 K
ph.TPX=T0,p0,'H2:1'; mu,cp,lam=ph.viscosity,ph.cp_mass,ph.thermal_conductivity; Pr=mu*cp/lam; gam=ph.cp/ph.cv; cs=n['cstar']; Tw=800.; Rc=1.0*rt*.04; q=[]
for X,rr,T_,p_,M,v_ in row:
    sg=1/((.5*Tw/T0*(1+(gam-1)/2*M*M)+.5)**.68*(1+(gam-1)/2*M*M)**.12); hg=.026/D**.2*(mu**.2*cp/Pr**.6)*(p0/cs)**.8*(D/Rc)**.1*((rt*40/rr)**2)**.9*sg
    Taw=T0*(1+Pr**(1/3)*(gam-1)/2*M*M)/(1+(gam-1)/2*M*M); q.append(hg*(Taw-Tw))
row=np.array(row); q=np.array(q); s=np.hypot(np.gradient(row[:,0]),np.gradient(row[:,1]/1e3)); cool=row[:,0]<=(128-XT)*.04
R['axis']=dict(x=list(row[:,0]),r_mm=list(row[:,1]),T=list(row[:,2]),p=list(row[:,3]),M=list(row[:,4]),v=list(row[:,5]),q=list(q))
Qn=float((q*2*np.pi*row[:,1]/1e3*s)[cool].sum()); Ach=60*(2*math.pi*(rt+.105)/60-.035)*.15*1.6e-3
R['cooling']=dict(q_throat_MW_m2=float(q.max()/1e6),Q_cooled_MW=Qn/1e6,dT_all_flow=Qn/md/15e3,wall_drop_K=float(q.max()*.0012/300),wall_drop_old_K=float(q.max()*.0032/300),channel_area_mm2=Ach*1e6,Pr=Pr)
# pumps (estimate)
p1,p2=.3e6,9e6; T1=21.; h1=P('H','T',T1,'P',p1,'ParaHydrogen'); dhs=P('H','S',P('S','T',T1,'P',p1,'ParaHydrogen'),'P',p2,'ParaHydrogen')-h1; eta=.68; Pp=md*dhs/eta; psi=.5; r2=1.45*.04; u=(dhs/2/psi)**.5
cpT=15e3; pi_=1.35; etat=.65; Tt=Pp/(md*.9*etat*cpT*(1-pi_**-.286))
R['pump']=dict(p_out_MPa=p2/1e6,dh_kJ=dhs/1e3,power_kW_total=Pp/1e3,tip_speed=u,rpm=u/r2*60/2/math.pi,turbine_T_needed=Tt,inlet_speed=md/2/P('D','T',T1,'P',p1,'ParaHydrogen')/(math.pi*.036**2))
# stage: masses from the old trade file, recomputed
m0,use,load,ship=27190.,11261.,11491.,8091.; dv=lambda s,mi,mf:s*g*math.log(mi/mf)
mch=lambda s,D_,m: None
dry=7608.; thirdF=dv(320,8091,6591)
def other(s,prop): return dv(s,ship+dry+load-use+prop,ship+dry+load-use)
def need(s,DV): mf=m0-use; return mf*(math.exp(DV/s/g)-1)
DVn=dv(894*.97,m0,m0-use); R['stage']=dict(dv_nominal=dv(894,m0,m0-use),dv_eff=DVn,third=thirdF,need450=need(450,DVn),need320=need(320,DVn),need450_same_stage_note='same dry mass, comparison of propellant only',burn_min=use/md/60,a0=F/m0/g,a1=F/(m0-use)/g,TW_engine=F/1786/g,TW_with_shield=F/(1786+1775)/g,tank_m3=167.3,lh2_m3=load/R['lh2']['rho'],rpm=0)
mu_,Re=3.986004e14,6.371e6; r0=Re+4e5; vc=(mu_/r0)**.5
def burn(m,mp,s):
    k=F/s/g; tb=mp/k
    f=lambda t,y:[y[2],y[3],*(-mu_*np.array(y[:2])/np.hypot(*y[:2])**3+F/(m-k*t)*np.array(y[2:])/np.hypot(*y[2:]))]
    y=solve_ivp(f,(0,tb),[r0,0,0,vc],rtol=1e-9,atol=1e-3).y[:,-1]; r=np.hypot(*y[:2]); v=np.hypot(*y[2:]); E=v*v/2-mu_/r
    return dict(minutes=tb/60,alt_km=(r-Re)/1e3,energy=E,impulsive_dv=(2*(E+mu_/r0))**.5-vc,ideal_dv=dv(s,m,m-mp),vinf=(max(2*E,0))**.5)
R['orbit']=dict(vc=vc,escape_dv=vc*(2**.5-1),one_burn=burn(m0,use,894*.97),ideal_vinf=max(0,(vc+DVn)**2-2*vc**2)**.5)
def split(N):      # N perigee burns: each burn restarts at perigee with the energy reached so far (apogee coast assumed lossless)
    m=m0;s=894*.97;v=vc;k=F/s/g; per=use/N; tot=0
    for _ in range(N):
        f=lambda t,y:[y[2],y[3],*(-mu_*np.array(y[:2])/np.hypot(*y[:2])**3+F/(m-k*t)*np.array(y[2:])/np.hypot(*y[2:]))]
        tb=per/k; c0=[r0,0,0,v]; h=solve_ivp(lambda t,y:[-y[2],-y[3],*(mu_*np.array(y[:2])/np.hypot(*y[:2])**3)],(0,tb/2 if _ else 0.001),c0,rtol=1e-9).y[:,-1]
        y=solve_ivp(f,(0,tb),h,rtol=1e-9,atol=1e-3).y[:,-1]; r=np.hypot(*y[:2]); w=np.hypot(*y[2:]); E=w*w/2-mu_/r; v=(2*(E+mu_/r0))**.5; m-=per
        if E>0 and _<N-1: return None
    return v-vc
R['orbit']['split']={str(k):split(k) for k in (1,2,3)}
# decay heat, Way-Wigner
tb=use/md; W=lambda t:.0622*(t**-.2-(t+tb)**-.2); t=np.geomspace(1,2.6e6,20000)
R['decay']=dict(t=[1,60,600,3600,86400,604800,2592000],frac=[W(x) for x in (1,60,600,3600,86400,604800,2592000)],kW=[W(x)*Pw/1e3 for x in (1,60,600,3600,86400,604800,2592000)])
Q=lambda b:float(np.trapezoid(W(t[t<=b])*Pw,t[t<=b])); R['decay'].update(GJ_1h=Q(3600)/1e9,GJ_1d=Q(86400)/1e9,kg_1h=Q(3600)/30e6,kg_1d=Q(86400)/30e6,cool_pct_published=3.0,cool_kg_at_3pct=.03*use)
R['fission']=dict(per_s=Pw/(200e6*1.602176634e-19),energy_GJ=Pw*tb/1e9)
# radiation geometry, public data only
mW=.04075*19.3; d=28.; fac=(100/d)**2; ex=math.log(fac)/mW
m=np.load(ROOT/'input'/'craft-v1-mesh.npz')['v']; rr=np.hypot(m[:,1],m[:,2]-5); um=lambda X,pl=32.45:min(7.4+(15.95-7.4)*((730+xe)-X)/(xe-pl) for xe in (62.75,85.0))   # every line from every point of the core edge must cross the tungsten plate
ap=lambda X:15.95*((730+73.9)-X)/(73.9-32.45)   # shadow of a point source at the core centre
R['shield']=dict(mu_W=mW,distance_factor=fac,extra_W_cm=ex,extra_W_kg=math.pi*.638**2*ex/100*19300,existing_W_cm=3.2,dv_with_extra=dv(894*.97,m0+800,m0-use+800),atten_existing=math.exp(-mW*3.2),craft_max_radius_m=float(rr.max()*.04),umbra_nose_m=um(0)*.04,umbra_tail_m=um(300)*.04,point_nose_m=ap(0)*.04,point_tail_m=ap(300)*.04,widest_x_m=float(m[rr.argmax(),0]*.04),umbra_at_widest_m=um(float(m[rr.argmax(),0]))*.04,outside=float((rr>np.array([um(x) for x in m[:,0]])).mean()),outside_point=float((rr>np.array([ap(x) for x in m[:,0]])).mean()))
# tank heat and cryocooler
A=2*math.pi*2.3*(198.2*.04)+4*math.pi*2.3**2*.79; lift=24.4; Wc=lift*(293-21)/21/.1768
R['tank']=dict(area=A,heat_lo=.2*A,heat_hi=.5*A,cooler_lift_each=lift,cooler_input_each=Wc,boiloff_kg_day_per_50W=50*86400/(R['lh2']['latent']*1e3))
json.dump(R,open(ROOT/'output'/'results.json','w'),indent=1,default=float)
for k,v in R.items():
    if k not in('axis','isp_T'): print(k,{a:(round(b,4) if isinstance(b,float) else b) for a,b in v.items()} if isinstance(v,dict) else v)
print('axis throat T',R['axis']['T'][39],'exit',R['axis']['T'][-1],R['axis']['M'][-1],R['axis']['v'][-1])

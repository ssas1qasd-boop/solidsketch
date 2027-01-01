"""Names, materials and positions of every part in model v2 (1:40, mm). Used by assemble, check and render."""
import csv,json
from parts import *
XE0,ZE0=730.0,5.0     # engine frame inside the stage frame
MAT={ # density kg/m3, colour
'steel':('Steel 17-4PH / 316L',7850,(.62,.66,.72)),'ti':('Titanium Ti-6Al-4V',4430,(.80,.82,.85)),'ni':('Nickel superalloy',8200,(.86,.76,.62)),'al':('Aluminium-lithium 2195',2700,(.83,.86,.90)),
'cu':('Copper alloy GRCop-42',8790,(.82,.50,.32)),'cc':('Carbon-carbon composite',1700,(.24,.25,.28)),'w':('Tungsten',19300,(.45,.47,.50)),'lih':('Lithium hydride in can',780,(.60,.78,.84)),
'be':('Beryllium reflector',1850,(.62,.80,.74)),'core':('Reactor core envelope (concept)',0,(.90,.55,.28)),'abs':('Neutron absorber',0,(.35,.33,.45)),'ish':('Internal shield material',0,(.55,.62,.72)),
'cfrp':('Carbon-fibre composite',1600,(.30,.32,.36)),'mli':('Multi-layer insulation and foam',50,(.93,.86,.60)),'sol':('Solar cells on composite panel',57,(.16,.25,.50)),'hc':('Titanium honeycomb panel',490,(.72,.74,.78)),'tube':('Carbon-fibre tubes, hollow, drawn solid',550,(.34,.36,.40))}
OLDMAT={'Titanium Ti-6Al-4V':'ti','Steel':'steel','Aluminium-lithium 2195':'al','Tungsten':'w','Lithium hydride in can':'lih','Nickel superalloy':'ni','Internal shield material':'ish','Reactor core envelope (concept)':'core','Beryllium reflector':'be','Neutron absorber':'abs','Carbon-fibre composite':'cfrp','Multi-layer insulation and foam':'mli','Solar cells on composite panel':'sol','Titanium honeycomb panel':'hc','Carbon-fibre tubes, hollow, drawn solid':'tube','Carbon-carbon composite':'cc'}
NEW={ # number: (name, material, sub-assembly)
'NT-302':('Thrust plate, line holes moved in front of the pumps','ti',300),
'NT-403':('Feed line splitter','al',400),'NT-407':('Pump feed line','al',400),'NT-408':('Flexible bellows at the gimbal plane','steel',400),'NT-409':('Pump inlet pipe','al',400),
'NT-404':('Pump discharge line, hollow','steel',400),'NT-405':('Turbine drive line, hollow','ni',400),'NT-406':('Turbine exhaust line to the core inlet, hollow','ni',400),
'NT-411':('Pump casing with volute','al',410),'NT-412':('Inducer, three blades','ti',410),'NT-413':('Pump impeller, seven blades','ti',410),'NT-414':('Interstage with return vanes','al',410),'NT-415':('Back plate and bearing carrier','steel',410),
'NT-416':('Pump shaft','steel',410),'NT-417':('Bearing outer ring','steel',410),'NT-418':('Bearing inner ring','steel',410),'NT-419':('Bearing ball','steel',410),'NT-420':('Bearing spacer','steel',410),
'NT-421':('Turbine casing with inlet and exhaust rings','ni',410),'NT-422':('Turbine nozzle ring, 23 vanes','ni',410),'NT-423':('Turbine rotor, 31 blades','ni',410),'NT-424':('Shaft nut','steel',410),'NT-425':('Shaft spacer','steel',410),'NT-426':('Casing bolt','steel',410),
'NT-602':('Reactor vessel, upper head, drilled for the gas lines','ni',600),'NT-603':('Reactor vessel, body, drilled for bolts and coolant','ni',600),'NT-611':('Head flow divider','ni',600),'NT-612':('Vessel flange bolt','steel',600),
'NT-701':('Nozzle inner wall with 60 coolant channels','cu',700),'NT-702':('Nozzle coolant inlet manifold, hollow','ni',700),'NT-703':('Nozzle extension with stiffening hoops','cc',700),'NT-704':('Nozzle outer jacket','ni',700),'NT-705':('Nozzle throat-side flange bolt','steel',700),'NT-706':('Extension flange bolt','steel',700)}
GONE={'NT-401','NT-302','NT-403','NT-404','NT-405','NT-406','NT-602','NT-603','NT-701','NT-702','NT-703'}   # old parts that v2 replaces
GROUP={100:'Docking adapter',200:'Hydrogen tank',300:'Rear truss and gimbal',400:'Lines',410:'Turbopump',500:'Radiation shield',600:'Reactor (core is a plain envelope)',700:'Nozzle',800:'Power, cooling and control'}
ENGINE=('NT-303','NT-304','NT-305','NT-306','NT-307','NT-4','NT-5','NT-6','NT-7')
NOT_ENGINE={'NT-402','NT-403','NT-407','NT-408'}                # feed system that belongs to the stage
def L(x=0,y=0,z=0,a=0,axis=(1,0,0)): return cq.Location(V(x,y,z),V(*axis),a)
def new_positions():
    """(part, location in the engine frame) for everything new"""
    R=[]; flip=L(a=180)
    for s in (L(),flip):                                       # two identical pump sides
        for n in ('NT-404','NT-405','NT-406','NT-409E'): R.append((n,s))
        pu=s*L(y=9)
        for n in ('NT-411','NT-412','NT-414','NT-415','NT-416','NT-420','NT-421','NT-425'): R.append((n,pu))
        R+= [('NT-413',pu*L(10.25)),('NT-413',pu*L(12.62)),('NT-422',pu*L(19.62)),('NT-423',pu*L(19.98)),('NT-422',pu*L(20.34)),('NT-423',pu*L(20.70)),('NT-424',pu*L(21.03)),('NT-424',pu*L(8.60))]
        for x in (15.85,17.41):
            R+= [('NT-417',pu*L(x)),('NT-418',pu*L(x))]+[('NT-419',pu*L(x+.17,y,z)) for y,z in polar(9,.55)]
        for x in (15.0,17.7): R+= [('NT-426',pu*L(x,y,z)) for y,z in polar(12,2.58,15)]
    back=L(a=180,axis=(0,1,0))
    for n in ('NT-602','NT-603','NT-611','NT-701','NT-702','NT-703','NT-704'): R.append((n,L()))
    R+= [('NT-612',L(58.2,y,z)*back) for y,z in polar(36,11.60,5)]
    R+= [('NT-705',L(90.8,y,z)*back) for y,z in polar(24,8.55,7.5)]
    R+= [('NT-706',L(127.4,y,z)) for y,z in polar(36,11.75,5)]
    return R
def instances():
    """list of dict(part, loc in the stage frame, group, engine?)"""
    O=[];E=L(XE0,0,ZE0);S=L(0,0,ZE0)
    from OCP.gp import gp_Trsf
    for i in json.load(open(ROOT/'input'/'v1-positions.json')):
        if i['part'] in GONE: continue
        t=gp_Trsf(); t.SetValues(*[v for r in i['m'] for v in r]); O.append(dict(part=i['part'],loc=cq.Location(t),g=int(i['part'][3])*100))
    for n,l in new_positions():
        if n=='NT-409E': O.append(dict(part='NT-409',loc=S*l,g=400)); continue
        O.append(dict(part=n,loc=E*l,g=NEW[n][2]))
    O+= [dict(part='NT-302',loc=S,g=300),dict(part='NT-403',loc=S,g=400)]
    for s in (L(),L(a=180)): O+= [dict(part='NT-407',loc=S*s,g=400),dict(part='NT-408',loc=S*s*L(728.6,9,0),g=400)]
    for o in O: o['engine']=o['part'].startswith(ENGINE) and o['part'] not in NOT_ENGINE
    return O
def table():
    """part -> name, material key"""
    T={r['Part no']:(r['Name'],OLDMAT[r['Material (proposed)']]) for r in csv.DictReader(open(ROOT/'input'/'v1-BOM.csv',encoding='utf-8-sig')) if r['Part no'] not in GONE}
    T.update({k:v[:2] for k,v in NEW.items()}); return T
_c={}
def shape(n):
    if n not in _c: _c[n]=cq.Shape.importBrep(str(ROOT/'output'/'brep'/f'{n}.brep')) if n in NEW else old(n[3:])
    return _c[n]

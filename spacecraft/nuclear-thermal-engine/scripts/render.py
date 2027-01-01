"""Step 4. Pictures of the model (VTK, no window needed). Numbered circles match the lists in the report."""
import warnings; warnings.filterwarnings("ignore")
import sys,math,numpy as np
import multiprocessing; Pool=multiprocessing.get_context('spawn').Pool   # same behaviour on Windows and Linux
from model import *
import vtk
from vtk.util.numpy_support import numpy_to_vtk,numpy_to_vtkIdTypeArray
from PIL import Image,ImageDraw,ImageFont
OUT=ROOT/'output'/'images'; I=instances(); T=table(); W,H=2000,1125; SS=2
_m={}
def mesh(n,tol=None):
    if n in _m: return _m[n]
    s=shape(n); d=s.BoundingBox().DiagonalLength; v,t=s.tessellate(tol or (.003 if n in('NT-701','NT-704') else max(.003,min(.03,d*.0006))),.12 if n in('NT-701','NT-704') else .2)
    P=vtk.vtkPoints(); P.SetData(numpy_to_vtk(np.array([p.toTuple() for p in v],float),deep=1)); t=np.array(t,np.int64); c=np.hstack([np.full((len(t),1),3),t]).ravel()
    C=vtk.vtkCellArray(); C.SetCells(len(t),numpy_to_vtkIdTypeArray(c,deep=1)); pd=vtk.vtkPolyData(); pd.SetPoints(P); pd.SetPolys(C)
    cl=vtk.vtkCleanPolyData(); cl.SetInputData(pd); cl.SetAbsoluteTolerance(1e-6); cl.ToleranceIsAbsoluteOn(); cl.Update(); _m[n]=cl.GetOutput(); return _m[n]
def place(pd,loc,shift=(0,0,0)):
    t=loc.wrapped.Transformation(); M=vtk.vtkMatrix4x4()
    for i in range(3):
        for j in range(4): M.SetElement(i,j,t.Value(i+1,j+1)+(shift[i] if j==3 else 0))
    T_=vtk.vtkTransform(); T_.SetMatrix(M); f=vtk.vtkTransformPolyDataFilter(); f.SetTransform(T_); f.SetInputData(pd); f.Update(); return f.GetOutput()
def scene(items,cam,name,cut=None,nocut=(),marks=None,zoom=1.0,edges=True,parallel=True,alpha={},size=(W,H),colors={},extra=None):
    """items: (part, loc, shift); cut: list of (origin, normal) planes, the side the normal points to is kept"""
    R=vtk.vtkRenderer(); R.SetBackground(1,1,1)
    for n,loc,sh in items:
        pd=place(mesh(n) if isinstance(n,str) else n[1],loc,sh); key=n if isinstance(n,str) else n[0]; col=colors.get(key) or MAT[T[key][1]][2]
        if cut and not key.startswith(tuple(nocut) or ('~',)):
            pc=vtk.vtkPlaneCollection()
            for o,nn in cut: q=vtk.vtkPlane(); q.SetOrigin(o); q.SetNormal(nn); pc.AddItem(q)
            f=vtk.vtkClipClosedSurface(); f.SetClippingPlanes(pc); f.SetInputData(pd); f.SetScalarModeToColors(); f.SetBaseColor(*col); f.SetClipColor(*[min(1,c*1.08+.04) for c in col]); f.Update(); pd=f.GetOutput()
            if pd.GetNumberOfCells()==0: continue
        nf=vtk.vtkPolyDataNormals(); nf.SetInputData(pd); nf.SetFeatureAngle(28); nf.SplittingOn(); nf.ConsistencyOff(); nf.Update()
        m=vtk.vtkPolyDataMapper(); m.SetInputConnection(nf.GetOutputPort()); 
        if not cut: m.ScalarVisibilityOff()
        a=vtk.vtkActor(); a.SetMapper(m); p=a.GetProperty(); p.SetColor(*col); p.SetAmbient(.28); p.SetDiffuse(.75); p.SetSpecular(.22); p.SetSpecularPower(25); p.SetOpacity(alpha.get(key,1)); R.AddActor(a)
        if edges:
            e=vtk.vtkFeatureEdges(); e.SetInputData(pd); e.SetFeatureAngle(32); e.BoundaryEdgesOff(); e.NonManifoldEdgesOff(); e.ManifoldEdgesOff(); e.ColoringOff(); e.Update()
            em=vtk.vtkPolyDataMapper(); em.SetInputConnection(e.GetOutputPort()); em.ScalarVisibilityOff(); ea=vtk.vtkActor(); ea.SetMapper(em); ea.GetProperty().SetColor(.16,.18,.22); ea.GetProperty().SetLineWidth(1.3*SS); ea.GetProperty().SetOpacity(.75*alpha.get(key,1)); ea.GetProperty().LightingOff(); R.AddActor(ea)
    w=vtk.vtkRenderWindow(); w.SetOffScreenRendering(1); w.SetSize(size[0]*SS,size[1]*SS); w.SetMultiSamples(4); w.AddRenderer(R); R.UseDepthPeelingOn() if alpha else None
    if alpha: w.SetAlphaBitPlanes(1); w.SetMultiSamples(0); R.SetMaximumNumberOfPeels(12)
    c=R.GetActiveCamera(); f,d,u=cam; c.SetFocalPoint(f); dd=np.array(d,float); dd/=np.linalg.norm(dd); c.SetPosition(*(np.array(f)+dd*500)); c.SetViewUp(u); c.SetParallelProjection(parallel); R.ResetCamera(); c.SetFocalPoint(*c.GetFocalPoint()); 
    if zoom!=1: c.Zoom(abs(zoom)) 
    if zoom<0: pos=np.array(f); c.SetFocalPoint(f); c.SetPosition(*(pos+dd*500))
    R.ResetCameraClippingRange()
    k=vtk.vtkLightKit(); k.AddLightsToRenderer(R); w.Render()
    g=vtk.vtkWindowToImageFilter(); g.SetInput(w); g.ReadFrontBufferOff(); g.Update(); im=g.GetOutput(); x,y,_=im.GetDimensions()
    from vtk.util.numpy_support import vtk_to_numpy
    A=vtk_to_numpy(im.GetPointData().GetScalars()).reshape(y,x,-1)[::-1,:,:3].copy(); img=Image.fromarray(A).resize(size,Image.LANCZOS)
    if marks:
        px=[]
        for i,(pt,*o) in enumerate(marks):
            R.SetWorldPoint(*pt,1); R.WorldToDisplay(); q=R.GetDisplayPoint(); px.append((i+1,q[0]/SS,size[1]-q[1]/SS,o[0] if o else 't'))
        D=ImageDraw.Draw(img); F=ImageFont.truetype(str(ROOT/'input'/'fonts'/'NotoNaskhArabic-Bold.ttf'),30)
        for side,yy in (('t',42),('b',size[1]-42)):
            L_=sorted([p for p in px if p[3]==side],key=lambda p:p[1]); n=len(L_); xs=[p[1] for p in L_]
            for _ in range(400):                       # push the circles apart
                for j in range(n-1):
                    g_=72-(xs[j+1]-xs[j])
                    if g_>0: xs[j]-=g_/2; xs[j+1]+=g_/2
                xs=[min(max(x_,40),size[0]-40) for x_ in xs]
            for (num,x_,y_,_),cx in zip(L_,xs):
                D.line([(cx,yy),(x_,y_)],fill=(190,30,45),width=3); D.ellipse([x_-6,y_-6,x_+6,y_+6],fill=(190,30,45)); D.ellipse([cx-28,yy-28,cx+28,yy+28],fill=(190,30,45)); D.text((cx,yy),str(num),font=F,fill='white',anchor='mm')
    from PIL import ImageChops
    bb=ImageChops.difference(img,Image.new('RGB',img.size,'white')).getbbox(); img=img.crop((max(bb[0]-25,0),max(bb[1]-25,0),min(bb[2]+25,size[0]),min(bb[3]+25,size[1])))
    OUT.mkdir(parents=True,exist_ok=True); img.save(OUT/(name+'.png'),optimize=True); return name
inv=L(-XE0,0,-ZE0)
ENG=[(i['part'],inv*i['loc'],(0,0,0)) for i in I if i['engine']]
STG=[(i['part'],i['loc'],(0,0,0)) for i in I]
def up1(): 
    u=L(0,-9,0)*inv; return [(i['part'],u*i['loc'],(0,0,0)) for i in I if i['g']==410 and i['loc'].toTuple()[0][1]>0]
def J(k):
    Y=(0,0,1)
    if k=='engine': return scene(ENG,((85,0,0),(-.55,-1,.55),Y),k,zoom=1.7)
    if k=='engine-rear': return scene(ENG,((85,0,0),(1,-.75,.45),Y),k,zoom=1.5)
    if k=='engine-front': return scene(ENG,((85,0,0),(-1,-.35,.35),Y),k,zoom=1.2,size=(1400,1125))
    if k=='engine-side': return scene(ENG,((85,0,0),(0,-1,0),Y),k,zoom=1.95,size=(2000,760))
    if k=='section':
        mk=[((0,0,0),'t'),((20,0,9*0+7.1),'b')]
        m=[((.3,0,0),'t'),((14,9,0),'t'),((32.4,0,8),'t'),((40,0,10),'t'),((53.0,0,0),'b'),((59,0,3.5),'t'),((62,0,0),'b'),((74,0,2),'t'),((74,0,-8.2),'b'),((74,0,10.8),'t'),((97.5,0,0),'t'),((112,0,-7.6),'b'),((125.5,0,11.2),'t'),((150,0,-14.5),'b')]
        return scene(ENG,((85,0,0),(0,-1,0),Y),k,cut=[((0,0,0),(0,1,0))],nocut=('NT-30','NT-41','NT-42','NT-405','NT-406'),marks=m,zoom=1.95,size=(2000,760))
    if k=='section-iso': return scene(ENG,((85,0,0),(-.45,-1,.45),Y),k,cut=[((0,0,0),(0,1,0))],nocut=('NT-30','NT-41','NT-42','NT-405','NT-406'),zoom=1.5)
    if k=='pump-section':
        m=[((9.0,0,-1.1),'b'),((9.5,0,.55),'t'),((10.9,0,1.0),'t'),((12.9,0,-1.6),'b'),((13.3,0,1.0),'t'),((14,0,2.35),'t'),((16.5,0,-1.25),'b'),((16.0,0,.55),'t'),((16.8,0,-.15),'b'),((19.25,0,2.45),'t'),((19.77,0,1.55),'t'),((20.15,0,-1.5),'b'),((21.65,0,-2.45),'b'),((15.0,0,2.58),'t')]
        return scene(up1(),((15.5,0,0),(0,-1,0),Y),k,cut=[((0,0,0),(0,1,0))],nocut=('NT-412','NT-413','NT-416','NT-419','NT-423','NT-424','NT-426'),marks=m,zoom=1.9,size=(2000,1180))
    if k=='pump-cut': return scene(up1(),((15.5,0,0),(-.75,-1,.6),Y),k,cut=[((0,0,0),(0,1,0))],nocut=('NT-412','NT-413','NT-416','NT-419','NT-423','NT-424','NT-426'),zoom=1.35)
    if k=='pump-exploded':
        sh={'NT-424a':-10.5,'NT-411':0,'NT-412':-8.2,'NT-413a':-4.5,'NT-414':0,'NT-413b':0,'NT-415':12,'NT-416':0}
        it=[]
        for n,l,_ in up1():
            x=l.toTuple()[0][0]; r=math.hypot(*l.toTuple()[0][1:])
            d={'NT-411':-13,'NT-424':(-5.0 if x<12 else 27),'NT-412':-4.2,'NT-413':(-3.4 if x<12 else 1.6),'NT-414':-.9,'NT-415':4.5,'NT-417':8,'NT-418':8,'NT-419':8,'NT-420':8,'NT-416':0,'NT-425':12.0,'NT-422':(14.5 if x<20 else 17.5),'NT-423':(16 if x<20 else 19),'NT-421':25,'NT-426':(-15.5 if x<16 else 7.4)}[n]
            if n=='NT-416': it.append((n,l,(3,0,-6))); continue
            if n=='NT-424' and x>12: d=20.5
            it.append((n,l,(d,0,0)))
        return scene(it,((18,0,0),(-.55,-1,.45),Y),k,zoom=1.9,size=(2000,1000))
    if k=='rotors':
        u=L(); it=[('NT-412',L(0,0,0)*L(a=0),(-9.0,-4.6,0)),('NT-413',L(0,0,0),(-.6,-1.6,0)),('NT-422',L(),(0,1.9,0)),('NT-423',L(),(0,5.6,0))]
        return scene(it,((0,0,0),(-1,-.35,.3),Y),k,zoom=1.5,size=(2000,720))
    if k=='head':
        E=[e for e in ENG if e[0] in('NT-602','NT-603','NT-604','NT-605','NT-606','NT-607','NT-608','NT-609','NT-610','NT-611','NT-612','NT-601','NT-405','NT-406')]
        C=L(a=-60)            # turn so that the gas lines (60 deg) lie in the cut plane
        E=[(n,L(a=30)*l,s) for n,l,s in E]
        return scene(E,((58,0,0),(0,-1,0),Y),k,cut=[((0,0,0),(0,1,0)),((69,0,0),(-1,0,0)),((46.5,0,0),(1,0,0))],marks=[((51.0,0,-3.2),'b'),((54.0,0,9.55),'t'),((55,0,0),'t'),((59,0,0),'b'),((62,0,1.0),'t'),((66,0,0),'b'),((66,0,8.0),'t'),((50.5,0,11.2),'t')],zoom=1.25,size=(1700,1300))
    if k=='nozzle':
        E=[e for e in ENG if e[0][:5]=='NT-70']
        return scene(E,((109,0,0),(-.55,-1,.35),Y),k,cut=[((0,0,0),(0,1,0)),((140,0,0),(-1,0,0))],nocut=('NT-705','NT-706'),zoom=1.3)
    if k=='channels':      # slice of the nozzle 60 mm (real) behind the throat
        E=[e for e in ENG if e[0] in('NT-701','NT-704')]
        return scene(E,((99.5,0,0),(1,0,0),Y),k,cut=[((99.0,0,0),(-1,0,0)),((98.2,0,0),(1,0,0))],zoom=1.3,size=(1100,1100))
    if k=='stage': return scene(STG,((520,0,5),(-.5,-1,.5),Y),k,zoom=1.35)
    if k=='stage-section':
        return scene(STG,((520,0,5),(0,-1,0),Y),k,cut=[((0,0,5),(0,1,0))],nocut=('NT-30','NT-4','NT-8','NT-10','NT-102'),zoom=1.9,size=(2000,1000),marks=[((296,0,5),'t'),((366,0,130),'t'),((440,0,5),'t'),((470,0,-52.5),'b'),((660,0,35),'t'),((770,0,12),'t'),((800,0,5),'b'),((870,0,12),'t')])
    if k in('ship','ship-side','ship-front'):
        d=np.load(ROOT/'input'/'craft-v1-mesh.npz'); it=[]
        P=vtk.vtkPoints(); 
        for j,(r,g,b) in enumerate(d['colors']):
            v=d['v'][d['vo'][j]:d['vo'][j+1]]; t=d['t'][d['to'][j]:d['to'][j+1]].astype(np.int64); P=vtk.vtkPoints(); P.SetData(numpy_to_vtk(v.astype(float),deep=1)); C=vtk.vtkCellArray(); C.SetCells(len(t),numpy_to_vtkIdTypeArray(np.hstack([np.full((len(t),1),3),t]).ravel(),deep=1)); pd=vtk.vtkPolyData(); pd.SetPoints(P); pd.SetPolys(C); it.append(((f'c{j}',pd),L(),(0,0,0)))
        cc={f'c{j}':tuple(c) for j,c in enumerate(d['colors'])}
        cam={'ship':((400,0,0),(-.6,-1,.45),Y),'ship-side':((400,0,0),(0,-1,0),Y),'ship-front':((400,0,0),(-1,-.25,.3),Y)}[k]
        return scene(it+STG,cam,k,zoom=1.9 if k!='ship-front' else 1.2,colors=cc,edges=False,size=(2000,1000) if k=='ship' else (2000,1000) if k=='ship-side' else (1400,1100))
ALL=['engine','engine-rear','engine-front','engine-side','section','section-iso','pump-section','pump-cut','pump-exploded','rotors','head','nozzle','channels','stage','stage-section','ship','ship-side','ship-front']
if __name__=='__main__':
    with Pool(4) as p:
        for r in p.imap_unordered(J,sys.argv[1:] or ALL,1): print(r,flush=True)

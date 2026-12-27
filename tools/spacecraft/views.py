"""shaded pictures of the finished model for the reference PDF: python3 views.py, after build.py (reads its scene.json)"""
import json,subprocess,numpy as np
D='/tmp/w/b/'; s=json.load(open(D+'scene.json')); s['bodies']=[b for b in s['bodies'] if '/line' not in b['file']]; t=np.array([150.,0,12.])
for n,d in dict(side=(0,-1,.02),top=(0.001,-.02,1),front=(-1,-.02,.05),near=(-.75,-1,.55),rear=(.9,-1,.45),under=(-.55,-1,-.75)).items():
    d=np.array(d,float); d/=np.linalg.norm(d); s.update(w=1400,h=900,dp=900,eye=list(t+d*900),target=list(t),fov=float(np.degrees(2*np.arctan(118/900)))); json.dump(s,open(D+f'v_{n}.json','w'))
    subprocess.run(['node','view.js',D+f'v_{n}.json',D+f'v_{n}.png'],check=True,capture_output=True)

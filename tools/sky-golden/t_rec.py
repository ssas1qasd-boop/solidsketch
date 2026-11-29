import random, json
from lib import *
random.seed(7)
def noisy(k,sc):
    out=[]
    for st in G[k]:
        pts=[[150+sc*p[0]+random.uniform(-.05,.05)*sc,400+sc*p[1]+random.uniform(-.05,.05)*sc] for p in st]
        out.append(dense(pts,4))
    return out
r=Rec(); bad={}
for k in G:
    n=0
    for _ in range(20):
        got=r.ev(f"__ink.recognise({json.dumps(noisy(k,random.uniform(60,140)))})")
        if got==k:n+=1
        else: bad.setdefault(k,[]).append(got)
    print(k,n,'/20',bad.get(k,'')[:4] if k in bad else '')
r.close()

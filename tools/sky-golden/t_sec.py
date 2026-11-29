from lib import *
from v_box_helpers import lerp
r=Rec(); C='c'; S=r.ev
r.key('b'); r.wait(600); r.ev("__ss.view(0.7,0.4,10)"); r.wait(300)
m=S("__ss.boxScreen()"); print(S(f"__ss.section([[{m[0]-100},{m[1]+40}],[{m[0]+100},{m[1]-40}]])"))
print(S("__ss._secDbg()"))
r.close()

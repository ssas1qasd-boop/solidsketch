from lib import *
import json
r=Rec()
res={k:r.ev(f"__ink.recognise({json.dumps(glyph(k,150,500,80))})") for k in G}
print(res)
print(r.ev("[document.getElementById('c').offsetParent!==null, document.getElementById('rc').offsetParent!==null]"))
r.pg.screenshot(path=os.path.join(WORK,'s0.jpg'),type='jpeg')
r.close()

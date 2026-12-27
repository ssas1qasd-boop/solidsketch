"""The bodies of a file saved by the app, one text file of triangles each, for measure: fromss.py <file.ss> <folder>"""
import base64, gzip, json, os, sys
import numpy as np
raw = open(sys.argv[1], 'rb').read(); os.makedirs(sys.argv[2], exist_ok=True)
d = json.loads(gzip.decompress(raw) if raw[:2] == b'\x1f\x8b' else raw)
def nums(x, t):
    if isinstance(x, str): return np.frombuffer(base64.b64decode(x), t).astype(float)
    return np.array(x, float)
for b in d.get('doc', d)['bodies']:
    s = b['shape']; v = nums(s['vp'], '<f4').reshape(-1, int(s.get('np', 3)))[:, :3]; t = nums(s['tv'], '<u4').astype(int).reshape(-1, 3)
    np.savetxt(f"{sys.argv[2]}/{b['name']}.txt", v[t].reshape(-1, 9), fmt='%.6f'); print(b['name'], len(t))

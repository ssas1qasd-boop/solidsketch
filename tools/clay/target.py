"""The picture's measured points and camera, from the drawing set, as plain numbers for measure.cpp. target.py <drawing set> <out folder>"""
import sys, numpy as np
from up import load
V = sys.argv[1] + '/generator/v2/'; S = load(V + 'ship.pkl'); M = load(V + 'measure.pkl'); c = S['cam']; o = sys.argv[2]
np.savetxt(o + '/cam.num', [[*c['C'], *c['r'], *c['u'], *c['f'], c['F'], c['CX'], c['CY']]], fmt='%.9f')
with open(o + '/picture.num', 'w') as f:
    for q, k, m, e in zip(M['target'], M['own'], M['mm'], M['err']): f.write(f'outline {k} {q[0]:.4f} {q[1]:.4f} {m:.5f} {e:.4f}\n')
    for k, q in M['seams'].items():
        n = {'canopy': 'seam_on_hull', 'canopy__': 'edge_over_fin', 'nacelle': 'intake_top_edge', 'nacelle_': 'seam_on_hull'}[k]
        for p in q: f.write(f'{n} {k.rstrip("_")} {p[0]:.4f} {p[1]:.4f} 0 0\n')

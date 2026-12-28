"""The drawing's own lines as vectors, for the books: python3 sheet_lines.py <drawing set folder> writes set/lines.json {front|plan|side: [[outline?, [[u, v] in mm on the plane, ...]], ...]}.
The same three views of sheet 2 (1 : 2) that prepare.py turns into the pictures of the app, without the texts, dimensions and centre lines."""
import sys, os, re, json, subprocess, tempfile, numpy as np
HERE = os.path.dirname(os.path.abspath(__file__)); VIEWS = {'plan': ((23, 120, 187, 226), (0, 301.4), (-100.6, 100.6)), 'front': ((23, 32, 181.5, 88.5), (0, 301.4), (-33.3, 69.2)), 'side': ((303, 32, 408, 88.5), (-100.6, 100.6), (-33.3, 69.2))}
def poly(d, m):
    out, cur = [], []
    for c, a in re.findall(r'([MLCZHV])([^MLCZHV]*)', d):
        n = [float(x) for x in a.split()]
        if c == 'M': out.append(cur); cur = [n[:2]]
        elif c == 'L': cur.append(n[:2])
        elif c == 'H': cur.append([n[0], cur[-1][1]])
        elif c == 'V': cur.append([cur[-1][0], n[0]])
        elif c == 'C':
            p = [np.array(cur[-1])] + [np.array(n[i:i + 2]) for i in (0, 2, 4)]
            for s in np.linspace(0, 1, 9)[1:]: cur.append(list((1 - s) ** 3 * p[0] + 3 * s * (1 - s) ** 2 * p[1] + 3 * s * s * (1 - s) * p[2] + s ** 3 * p[3]))
        elif c == 'Z': cur.append(cur[0])
    return [(np.array(q) @ m[:, :2].T + m[:, 2]) * 25.4 / 72 for q in out + [cur] if len(q) > 1]
if __name__ == '__main__':
    f = tempfile.mkdtemp() + '/s.svg'; subprocess.run(['pdftocairo', '-svg', '-f', '2', '-l', '2', sys.argv[1] + '/spacecraft-drawings.pdf', f], check=True); t = open(f).read(); R = {n: [] for n in VIEWS}
    for p in re.findall(r'<path ([^>]*?)/>', t[t.rindex('</defs>'):]):
        g = lambda k: (re.search(r'\b' + k + r'="([^"]*)"', p) or [0, ''])[1]; rgb = [float(x) for x in re.findall(r'([\d.]+)%', g('stroke'))]
        if len(rgb) != 3 or max(rgb) > 30 or g('stroke-dasharray') not in ('', 'none'): continue
        m = np.array([float(x) for x in re.findall(r'-?[\d.]+(?:e-?\d+)?', g('transform'))]).reshape(3, 2).T if g('transform') else np.eye(3)[:2]
        for q in poly(re.search(r'(?:^| )d="([^"]*)"', p)[1], m):
            c = (q.min(0) + q.max(0)) / 2
            for n, (b, _, _) in VIEWS.items():
                if b[0] < c[0] < b[2] and b[1] < c[1] < b[3]: R[n].append((float(g('stroke-width')) > .6, q))
    for n, (_, u, v) in VIEWS.items():
        a = np.vstack([q for o, q in R[n] if o]); lo, hi = a.min(0), a.max(0); m = (lo + hi) / 2; print(n, len(R[n]), 'outline', ((hi - lo) * 2).round(2), 'against', round(u[1] - u[0], 2), round(v[1] - v[0], 2))
        R[n] = [[int(o), np.c_[(q[:, 0] - m[0]) * 2 + sum(u) / 2, (m[1] - q[:, 1]) * 2 + sum(v) / 2].round(3).tolist()] for o, q in R[n]]
    json.dump(R, open(HERE + '/set/lines.json', 'w'), separators=(',', ':')); print(os.path.getsize(HERE + '/set/lines.json') // 1000, 'kB')

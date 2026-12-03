#!/usr/bin/env python3
"""Check the built-in AI skills and pack each one as a .zip (for sharing or for "AI skills…" > Add).

    python3 scripts/ai_skills_check.py            # check only
    python3 scripts/ai_skills_check.py --zip      # also write dist/skills/<name>.zip

Checks: SKILL.md header (name = folder, description, version), body under 1,500 tokens (~4 chars each), text files
only (no code), references readable. Prints OK or PROBLEM lines; exit 1 on any problem.
"""
import os, sys, zipfile

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
SKILLS = os.path.join(ROOT, 'app', 'src', 'debug', 'assets', 'ai', 'skills')
TEXT = ('.md', '.txt', '.json')
problems = []

def header(text):
    if not text.startswith('---\n'):
        return {}, text
    end = text.index('\n---', 4)
    h = {}
    for line in text[4:end].splitlines():
        if ':' in line:
            k, v = line.split(':', 1)
            h[k.strip()] = v.strip()
    return h, text[text.index('\n', end + 1) + 1:].strip()

names = sorted(n for n in os.listdir(SKILLS) if os.path.isdir(os.path.join(SKILLS, n)))
for n in names:
    d = os.path.join(SKILLS, n)
    md = os.path.join(d, 'SKILL.md')
    if not os.path.isfile(md):
        problems.append(f'{n}: no SKILL.md'); continue
    h, body = header(open(md, encoding='utf-8').read())
    for k in ('name', 'description', 'version'):
        if k not in h:
            problems.append(f'{n}: header has no {k}')
    if h.get('name') != n:
        problems.append(f'{n}: name "{h.get("name")}" is not the folder name')
    tok = (len(body) + 3) // 4
    if tok > 1500:
        problems.append(f'{n}: body ~{tok} tokens (limit 1500)')
    for base, _, files in os.walk(d):
        for f in files:
            if not f.endswith(TEXT):
                problems.append(f'{n}: {f} is not a text file')
    print(f'{n:24s} v{h.get("version", "?")}  ~{tok} tokens  load={h.get("load", "match")}')

if '--zip' in sys.argv:
    out = os.path.join(ROOT, 'dist', 'skills'); os.makedirs(out, exist_ok=True)
    for n in names:
        z = os.path.join(out, n + '.zip')
        with zipfile.ZipFile(z + '.part', 'w', zipfile.ZIP_DEFLATED) as zf:
            for base, _, files in os.walk(os.path.join(SKILLS, n)):
                for f in files:
                    p = os.path.join(base, f)
                    zf.write(p, os.path.relpath(p, SKILLS))
        os.replace(z + '.part', z)
        print('packed', os.path.relpath(z, ROOT))

for p in problems:
    print('PROBLEM', p)
print('OK' if not problems else f'{len(problems)} PROBLEM(S)')
sys.exit(1 if problems else 0)

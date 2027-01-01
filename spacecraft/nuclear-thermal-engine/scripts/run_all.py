"""Runs every step in order. Usage: python scripts/run_all.py      (or: python scripts/run_all.py report   for one step)"""
import subprocess,sys,time
from pathlib import Path
S=Path(__file__).resolve().parent; (S.parent/'output').mkdir(exist_ok=True)
STEPS=['calc','build_parts','assemble','check','verify_step','render','figures','report']
if __name__=='__main__':
    for n in sys.argv[1:] or STEPS:
        t=time.time(); print('==',n,flush=True); r=subprocess.run([sys.executable,str(S/f'{n}.py')]); print(f'   {time.time()-t:.0f} s, exit code {r.returncode}',flush=True)
        if r.returncode: sys.exit(f'Step {n} failed')

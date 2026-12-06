"""Owner 2026-12-04: the base score does not change, so it is computed once (eval_base.json) and reused: push.sh embeds
tools/train/eval_base.json into the kernel (embed_base.py), train.py's cached_base() gives it back only for the same
150 held-out turns (eval_sig). Run: python3 tools/train/tests/test_base.py"""
import ast, os, subprocess, sys, tempfile

here = os.path.dirname(__file__); root = os.path.join(here, "..")
src = open(os.path.join(root, "kernel", "train.py"), encoding="utf-8").read()
fns = [n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name in ("cached_base", "eval_sig", "full_prompt", "prompt_messages", "answer_text")]
assert len(fns) == 5, "train.py needs cached_base() and eval_sig()"
assert src.count('\nBASE = ""\n') == 1, "train.py needs the line BASE = \"\" for push.sh"

ev = [{"kind": "task", "messages": [{"role": "user", "content": "draw"}, {"role": "assistant", "content": '{"tool":"a"}'}]}]
g = {}; exec("import base64, gzip, hashlib, json\n", g); exec(compile(ast.Module(fns, []), "train.py", "exec"), g)
sig = g["eval_sig"](ev)
assert g["cached_base"]("", sig) is None                       # nothing saved yet: compute it

with tempfile.TemporaryDirectory() as d:
    import json
    saved = {"sig": sig, "exact": 0, "n": 1, "by_kind": {"task": [0, 1]}, "rows": [{"kind": "task", "got": "x", "want": "y"}]}
    bj = os.path.join(d, "eval_base.json"); json.dump(saved, open(bj, "w"))
    kt = os.path.join(d, "train.py"); open(kt, "w", encoding="utf-8").write(src)
    subprocess.run([sys.executable, os.path.join(root, "embed_base.py"), bj, kt], check=True)
    out = open(kt, encoding="utf-8").read()
    line = next(l for l in out.splitlines() if l.startswith("BASE = "))
    blob = ast.literal_eval(line[len("BASE = "):])
    assert g["cached_base"](blob, sig) == saved                 # same 150 turns: reused
    ev[0]["messages"][1]["content"] = '{"tool":"b"}'
    assert g["cached_base"](blob, g["eval_sig"](ev)) is None    # other turns: computed again
    assert out.replace(line, 'BASE = ""') == src                # nothing else changed
print("base cache: 4/4")

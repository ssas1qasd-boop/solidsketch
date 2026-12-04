"""Smoke run 2026-12-05 ended ERROR: on GPU 1 the first class (CausalLM) took 9.4 GB and then failed, nothing freed it, and
the fallback ran out of memory. load_first(): the class that worked before is tried first, memory is freed after each
failure, the device is given as "cuda:N". Run: python3 tools/train/tests/test_load.py"""
import ast, os

src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
fns = [n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "load_first"]
assert fns, "train.py needs load_first(classes, gpu, free, note)"
g = {}; exec(compile(ast.Module(fns, []), "train.py", "exec"), g)

calls = []; freed = []
class Bad:
    @staticmethod
    def from_pretrained(dev): calls.append(("Bad", dev)); raise AttributeError("'int' object has no attribute 'type'")
class Good:
    @staticmethod
    def from_pretrained(dev): calls.append(("Good", dev)); return "model"
order = [Bad, Good]
m = g["load_first"](order, 0, lambda: freed.append(1), lambda *a: None)
assert m == "model" and calls == [("Bad", "cuda:0"), ("Good", "cuda:0")] and freed == [1], (calls, freed)
assert order == [Good, Bad], "the class that worked goes first"
calls.clear()
assert g["load_first"](order, 1, lambda: freed.append(1), lambda *a: None) == "model" and calls == [("Good", "cuda:1")], calls
print("load: 1/1")

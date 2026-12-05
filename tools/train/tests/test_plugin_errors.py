"""npu.py's show_errors (run 47573542173: compile_litertlm failed with "apply_plugin failed ... See <tmp>.error for
details" and the .error text never reached the log). Run: python3 tools/train/tests/test_plugin_errors.py"""
import ast, os, sys, tempfile
src = open(os.path.join(os.path.dirname(__file__), "..", "export", "npu.py"), encoding="utf-8").read()
fn = next(n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "show_errors")
out = []; ns = {"os": os, "say": lambda *a: out.append(" ".join(map(str, a)))}
exec(compile(ast.Module([fn], []), "show_errors", "exec"), ns); show_errors = ns["show_errors"]
ok = n = 0
def check(name, c):
    global ok, n; n += 1; ok += bool(c); print("ok  " if c else "FAIL", name)
d = tempfile.mkdtemp(); os.makedirs(f"{d}/sub")
open(f"{d}/a.error", "w").write("QNN op Foo unsupported\n"); open(f"{d}/sub/b.error", "w").write("x" * 50000)
open(f"{d}/c.txt", "w").write("not me")
check("finds both .error files", show_errors(d) == 2)
t = "\n".join(out)
check("prints the text", "QNN op Foo unsupported" in t)
check("ignores other files", "not me" not in t)
check("long file cut to its tail", len(t) < 30000)
out.clear(); check("missing dir: 0, no crash", show_errors(d + "/none") == 0)
print(f"{ok}/{n}"); sys.exit(ok != n)

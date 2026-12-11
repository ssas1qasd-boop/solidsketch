# Tests for genie_io_check.py: Genie's validateModel "Check 4" (same-name graph I/O, KV *_in vs *_out, must share
# scale/offset across all graph variants) and the shared I/O quantization overrides that make a ctx bin pass it.
# Fixture: graph I/O of the phone's ctx bin (artifact qairt-npu-nolora-ctx of run 48331115591, printed by
# qnn-context-binary-utility in CI run 48797504155) - the ctx bin that gave GenieDialog_create -1 on the phone.
import json, os, subprocess, sys, tempfile
H = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
sys.path.insert(0, H)
import genie_io_check as g

FX = os.path.join(H, "tests", "data", "ctx_io_48331115591.json")
graphs = g.load_ctx_io(FX)
assert [n for n, _ in graphs] == ["ar128_cl8192", "ar1_cl8192"], [n for n, _ in graphs]
assert len(graphs[0][1]) == 69 and len(graphs[1][1]) == 69

# 1. the phone's ctx bin fails Genie's check, in either graph order (Genie's variant order is not fixed here)
errs = g.check4(graphs)
assert len(errs) == 65, len(errs)
assert len(g.check4(list(reversed(graphs)))) > 0
names = {t for _, t in errs}
for t in ("per_layer_inputs", "position_ids_cos", "swa_position_ids_sin", "swa_key_0_h0_in", "past_value_4_h0_in"):
    assert t in names, t
print("old ctx: 65 errors, as on the phone")

# 2. a single graph never fails (Genie stores the *_in name, so in/out only clash across variants)
assert g.check4(graphs[:1]) == []

# 3. overrides from the AR-128 graph: every I/O name, KV *_in takes its *_out encoding, logits left free
ov = g.make_overrides(graphs, ref="ar128_cl8192")
ae = ov["activation_encodings"]
assert "logits" not in ae and ov["param_encodings"] == {}
assert ae["swa_key_0_h0_in"] == ae["swa_key_0_h0_out"] and ae["past_value_14_h0_in"] == ae["past_value_14_h0_out"]
e = ae["swa_key_0_h0_out"][0]
assert e["bitwidth"] == 16 and e["dtype"] == "int" and e["is_symmetric"] == "False"
assert abs(e["min"] - e["scale"] * e["offset"]) < 1e-12 and abs(e["max"] - e["scale"] * (e["offset"] + 65535)) < 1e-9
assert e["offset"] == -41620  # ar128 swa_key_0_h0_out
assert ae["per_layer_inputs"][0]["offset"] == -34952

# 4. a ctx whose I/O follows the overrides passes, in both orders
fixed = g.apply_overrides(graphs, ov)
assert g.check4(fixed) == [] and g.check4(list(reversed(fixed))) == []
print("overrides: 0 errors")

# 5. CLI: check exits 1 with the count on the old ctx, overrides writes json, check passes on a fixed ctx json
r = subprocess.run([sys.executable, os.path.join(H, "genie_io_check.py"), "check", FX], capture_output=True, text=True)
assert r.returncode == 1 and "65 errors" in r.stdout, r.stdout
d = tempfile.mkdtemp(); o = f"{d}/ov.json"
r = subprocess.run([sys.executable, os.path.join(H, "genie_io_check.py"), "overrides", FX, "ar128_cl8192", o], capture_output=True, text=True)
assert r.returncode == 0, r.stderr
assert json.load(open(o)) == ov
fj = f"{d}/fixed.json"; g.save_ctx_io(fixed, fj)
r = subprocess.run([sys.executable, os.path.join(H, "genie_io_check.py"), "check", fj], capture_output=True, text=True)
assert r.returncode == 0 and "0 errors" in r.stdout, r.stdout

# 6. the committed overrides file is exactly what the fixture gives
assert json.load(open(os.path.join(H, "io_overrides.json"))) == ov
print("genie_io_check ok")

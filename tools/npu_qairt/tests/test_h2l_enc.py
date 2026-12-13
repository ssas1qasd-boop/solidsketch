#!/usr/bin/env python3
"""h2l_enc: KV in/out share one encoding, 0 is exact, cos/sin can be pinned, tiny float noise gives the same encoding."""
import os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import h2l_enc as E

s = E.Stats()
s.add("past_key_4_h0_in", np.array([0.0, 0.3])); s.add("past_key_4_h0_out", np.array([-0.61, 0.92]))
s.add("attention_mask", np.array([-1e4, 0.0])); s.add("inputs_embeds", np.array([-18.9, 21.9]))
names = ["attention_mask", "inputs_embeds", "past_key_4_h0_in", "past_key_4_h0_out", "position_ids_cos", "logits"]
ov = E.Stats.overrides(s, names, fixed={"position_ids_cos": (-1.0, 1.0)})["activation_encodings"]
assert "logits" not in ov
assert ov["past_key_4_h0_in"] == ov["past_key_4_h0_out"]
for n, (e,) in ov.items():
    assert e["min"] <= 0 <= e["max"], n
    assert abs(e["max"] - e["min"] - 65535 * e["scale"]) < 1e-6 * max(1, abs(e["max"])), n
    assert float(e["offset"]).is_integer(), n
k = ov["past_key_4_h0_out"][0]; assert k["min"] <= -0.61 and k["max"] >= 0.92
m = ov["attention_mask"][0]; assert m["min"] <= -1e4 and m["max"] == 0.0
c = ov["position_ids_cos"][0]; assert c["min"] <= -1 and c["max"] >= 1
for lo, hi in [(-0.6123, 0.9177), (-21.7884, 22.1201), (-1e4, 0.0), (-18.93, 21.87)]:
    assert E.encoding(lo, hi) == E.encoding(lo * (1 + 1e-7), hi * (1 + 1e-7)), (lo, hi)
assert E.kv_base("swa_value_13_h0_in") == "swa_value_13_h0" and E.kv_base("inputs_embeds") is None
print("test_h2l_enc OK")

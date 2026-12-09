# genie_lora.lora_block (owner 2026-12-09, phone: GenieDialog_create -1 with and without the lora block): no adapters -> no block;
# adapters carry bin-sections and never a "path"; lora-version 2.
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import genie_lora as G
assert G.lora_block("lora_alpha", []) is None, "no adapters must give no lora block"
b = G.lora_block("lora_alpha", ["worker", "judge"])
assert b["lora-version"] == 2 and b["alpha-tensor-name"] == "lora_alpha" and b["version"] == 1
assert [a["name"] for a in b["adapters"]] == ["worker", "judge"]
for a in b["adapters"]:
    assert "path" not in a, "v2 adapters must not carry path"
    assert a["bin-sections"] == [f"lora-{a['name']}.bin"] and a["version"] == 1
assert G.lora_block("a", ["x"], lora_version=3)["lora-version"] == 3
print("genie_lora ok")

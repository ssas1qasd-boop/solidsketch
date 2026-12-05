"""Run 47567510609: quantize failed with KeyError 'prefill_128_kv_cache_k_0': calibration rows are all longer than 128
tokens, so the prefill_128 signature never ran and had no stats. The NPU float bundle must have only prefill lengths the
calibration runs (1024). The CPU build keeps its lengths. Usage: python3 tools/train/tests/test_export_flags.py"""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "export"))
import export

ok = 0
def check(name, cond):
    global ok; print(("PASS " if cond else "FAIL ") + name); ok += bool(cond)

n = export.export_flags(True); c = export.export_flags(False)
check("npu: one prefill length, 1024", n["prefill_lengths"] == "1024")
check("npu: text-only, split cache, float", n["task"] == "text_generation" and n["split_cache"] == "True" and n["quantization_recipe"] == "")
check("npu: no vision recipe", "vision_encoder_quantization_recipe" not in n)
check("cpu: lengths kept", c["prefill_lengths"] == "128,256,1024" and c["task"] == "image_text_to_text")
print(f"{ok}/4"); sys.exit(0 if ok == 4 else 1)

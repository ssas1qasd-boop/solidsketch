#!/usr/bin/env python3
"""Creator role safetensors -> what qnn-context-binary-generator's adapter sections accept: int64 -> int32 (run 47926529873)
and 4-D conv weights stored [1,1,I,O] -> [O,I,1,1] (run 47931729487: "Expected 16 but got 1 at index 0").
usage: fix_adapters.py <file.safetensors>... (writes <name>_i32.safetensors next to each)"""
import sys, torch
from safetensors.torch import load_file, save_file
for f in sys.argv[1:]:
    t = load_file(f); out = {}; shown = 0
    for k, v in t.items():
        if shown < 4: print(f"  {k} {tuple(v.shape)} {v.dtype}"); shown += 1
        if v.dtype == torch.int64: v = v.to(torch.int32)
        if v.dim() == 4 and v.shape[0] == 1 and v.shape[1] == 1 and "Conv" in k: v = v.permute(3, 2, 0, 1).contiguous()
        out[k] = v
    save_file(out, f[:-len(".safetensors")] + "_i32.safetensors"); print(f, len(out), "tensors")

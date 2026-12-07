#!/usr/bin/env python3
"""Creator role safetensors -> what qnn-context-binary-generator's adapter sections accept: int64 -> int32 (run 47926529873)
and 4-D conv weights stored [1,1,I,O] -> [O,I,1,1] (run 47931729487: "Expected 16 but got 1 at index 0").
usage: fix_adapters.py [--layout keep|oihw|iohw|hwio] <file.safetensors>... (writes <name>_i32.safetensors next to each)"""
import sys, torch
a = sys.argv[1:]; LAY = "hwio"   # run 47942067032: creator writes OIHW, the DLC tensor is HWIO [1,1,I,O]
if a and a[0] == "--layout": LAY = a[1]; a = a[2:]
from safetensors.torch import load_file, save_file
for f in a:
    t = load_file(f); out = {}; shown = 0
    for k, v in t.items():
        if shown < 6 and v.dim() >= 2 and "indices" not in k: print(f"  {k} {tuple(v.shape)} {v.dtype}"); shown += 1
        if v.dtype == torch.int64: v = v.to(torch.int32)
        if v.dim() == 4 and "Conv" in k and LAY != "keep":
            if v.shape[0] == 1 and v.shape[1] == 1: v = v.permute(3, 2, 0, 1) if LAY == "oihw" else v.permute(2, 3, 0, 1)
            elif v.shape[2] == 1 and v.shape[3] == 1 and LAY == "iohw": v = v.permute(1, 0, 2, 3)
            elif v.shape[2] == 1 and v.shape[3] == 1 and LAY == "hwio": v = v.permute(2, 3, 1, 0)   # QNN conv weight layout
            v = v.contiguous()
        out[k] = v
    save_file(out, f[:-len(".safetensors")] + "_i32.safetensors"); print(f, len(out), "tensors")

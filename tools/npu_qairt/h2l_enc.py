#!/usr/bin/env python3
"""Shared I/O encodings for the h2loop-recipe build (path 2, owner 2026-12-13 10:50 UTC).

h2loop (huggingface.co/h2loop-ai/gemma-4-e2b-a16w8-hexagon): int16 activations, min-max ranges taken from real
chat-formatted decode data, finite attention-mask value. Genie (Check 4) also needs every I/O tensor to carry the
same encoding in AR-128 and AR-1, and each KV *_in the encoding of its *_out. The two graphs are built in separate
jobs, so the ranges are rounded outward on a coarse grid: both jobs see the same float data and land on the same grid.
"""
import math

BW = 65535  # 16-bit


def _grid(lo, hi):
    m = max(abs(lo), abs(hi), 1e-6)
    return 2.0 ** (math.floor(math.log2(m)) - 8)


def encoding(lo, hi):
    """Asymmetric 16-bit encoding covering [lo, hi] and 0, rounded outward (deterministic across jobs)."""
    lo, hi = min(float(lo), 0.0), max(float(hi), 0.0)
    g = _grid(lo, hi)
    lo, hi = math.floor(lo / g) * g, math.ceil(hi / g) * g
    if hi - lo <= 0: hi = lo + g
    offset = min(0, max(-BW, int(round(lo / ((hi - lo) / BW)))))
    if offset == 0: scale = hi / BW
    elif offset == -BW: scale = -lo / BW
    else: scale = max(lo / offset, hi / (BW + offset))   # both ends covered, 0 exact (integer offset)
    lo = offset * scale
    return {"bitwidth": 16, "dtype": "int", "is_symmetric": "False", "min": lo, "max": lo + BW * scale,
            "offset": offset, "scale": scale}


def kv_base(name):
    """past_key_4_h0_in / _out -> past_key_4_h0 ; None for non-KV names."""
    if name.startswith(("past_", "swa_")) and name.endswith(("_in", "_out")):
        return name[: name.rfind("_")]
    return None


class Stats:
    def __init__(self): self.r = {}

    def add(self, name, arr):
        k = kv_base(name) or name
        lo, hi = float(arr.min()), float(arr.max())
        o = self.r.get(k)
        self.r[k] = (lo, hi) if o is None else (min(o[0], lo), max(o[1], hi))

    def overrides(self, names, fixed=None):
        """qairt-converter --quantization_overrides json for every name in `names` (graph inputs + KV outputs)."""
        fixed = fixed or {}; ae = {}
        for n in names:
            if n == "logits": continue
            k = kv_base(n) or n
            lo, hi = fixed[n] if n in fixed else self.r[k]
            ae[n] = [encoding(lo, hi)]
        return {"activation_encodings": dict(sorted(ae.items())), "param_encodings": {}}

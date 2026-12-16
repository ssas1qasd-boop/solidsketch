#!/usr/bin/env python3
"""Option 1 (owner 2026-12-16 07:04 "اختياري رقم ١"): the 4 role adapters in the layout qairt-lora-model-creator gives a use case.
The creator ran once, on the worker graph (lora_graphs.py LG_PART=role): its role.safetensors is the template (names, shapes,
dtypes, the integer *_indices). Every role is written from its own HF adapter with the same mapping trunk_lora.load_trained /
lora_graphs.mlp_lora use (q/k/v: lora_A = A, lora_B = the rows of head h; o_proj_conv and mlp: A, B), so no extra export is needed.
Where the creator puts the HF scaling (alpha / r) is not assumed: the worker built here must equal the creator's worker for one of
the placements A*1,B*1 | A*1,B*s | A*s,B*1, otherwise PROBLEM and nothing is written.
usage: lora4_sft.py <creator role.safetensors> <out dir> worker=<dir> retry=<dir> judge=<dir> plan=<dir>   (worker first)"""
import json, re, sys
import numpy as np
from safetensors.numpy import load_file, save_file

KEY = re.compile(r"^(.+)_lora([AB])_Conv.*weight$")
SHA = re.compile(r"layers[._](\d+)[._]self_attn[._]([qkv])_proj_sha[._](\d+)$")
OPJ = re.compile(r"layers[._](\d+)[._]self_attn[._]o_proj_conv$")
MLP = re.compile(r"layers[._](\d+)[._]mlp[._](gate|up|down)_proj$")


def hf(d):
    """{(layer, proj): (A [r,in], B [out,r])} of the language model + the HF scaling."""
    sd = load_file(f"{d}/adapter_model.safetensors"); ac = json.load(open(f"{d}/adapter_config.json")); out = {}
    for k, A in sd.items():
        if re.search(r"vision|audio", k): continue
        m = re.search(r"layers\.(\d+)\.(?:self_attn|mlp)\.(\w+?)_proj\.lora_A\.(?:[^.]+\.)?weight$", k)
        if m: out[(int(m.group(1)), m.group(2))] = (A.astype(np.float32), sd[k.replace("lora_A", "lora_B")].astype(np.float32))
    r, al = ac.get("r", 16), ac.get("lora_alpha", 32)
    return out, al / (r ** 0.5 if ac.get("use_rslora") else r)


def build(tmpl, aps, heads, d):
    """Tensors for adapter d in the template's names, unscaled: {ap: (A, B)} with conv shapes."""
    w, s = hf(d); res = {}; miss = []
    for ap in aps:
        m = SHA.search(ap); o = OPJ.search(ap); p = MLP.search(ap)
        if m:
            i, pj, h = int(m.group(1)), m.group(2), int(m.group(3)); A, B = w.get((i, pj), (None, None))
            if A is not None: hd = B.shape[0] // heads[(i, pj)]; B = B[h * hd:(h + 1) * hd]
        elif o: A, B = w.get((int(o.group(1)), "o"), (None, None))
        elif p: A, B = w.get((int(p.group(1)), p.group(2)), (None, None))
        else: raise SystemExit(f"PROBLEM: attach point name not understood: {ap}")
        if A is None: miss.append(ap); continue
        res[ap] = (A[:, :, None, None], B[:, :, None, None])
    if miss: raise SystemExit(f"PROBLEM: {d}: {len(miss)} attach points without an HF LoRA tensor, e.g. {miss[:4]}")
    for ap, (A, B) in res.items():
        ta, tb = tmpl[aps[ap]["A"]], tmpl[aps[ap]["B"]]
        if A.shape != ta.shape or B.shape != tb.shape:
            raise SystemExit(f"PROBLEM: {d}: {ap} shapes A {A.shape} B {B.shape} vs creator A {ta.shape} B {tb.shape}")
    return res, s


def main():
    tp, od = sys.argv[1], sys.argv[2]; roles = dict(a.split("=", 1) for a in sys.argv[3:])
    tmpl = load_file(tp); aps = {}
    for k in tmpl:
        m = KEY.match(k)
        if m: aps.setdefault(m.group(1), {})[m.group(2)] = k
    bad = [a for a, v in aps.items() if set(v) != {"A", "B"}]
    if bad: raise SystemExit(f"PROBLEM: attach points without both A and B in the template: {bad[:4]}")
    heads = {}
    for ap in aps:
        m = SHA.search(ap)
        if m: heads[(int(m.group(1)), m.group(2))] = heads.get((int(m.group(1)), m.group(2)), 0) + 1
    other = [k for k in tmpl if not KEY.match(k)]
    print(f"template {tp}: {len(tmpl)} tensors, {len(aps)} attach points, other tensors {len(other)} "
          f"(dtypes {sorted({str(tmpl[k].dtype) for k in other})}), weight dtypes {sorted({str(tmpl[v['A']].dtype) for v in aps.values()})}", flush=True)
    first = next(iter(roles)); res, s = build(tmpl, aps, heads, roles[first])
    best = None
    for ca, cb, nm in ((1.0, 1.0, "no scaling in the weights"), (1.0, s, "B * alpha/r"), (s, 1.0, "A * alpha/r")):
        err = 0.0
        for ap, (A, B) in res.items():
            ta, tb = tmpl[aps[ap]["A"]].astype(np.float32), tmpl[aps[ap]["B"]].astype(np.float32)
            for x, t in ((A * ca, ta), (B * cb, tb)):
                err = max(err, float(np.abs(x - t).max() / (np.abs(t).max() + 1e-12)))
        print(f"{first} vs creator, {nm}: max relative error {err:.3g}", flush=True)
        if err < 1e-3 and best is None: best = (ca != 1.0, cb != 1.0, nm)
    if best is None: raise SystemExit("PROBLEM: no scaling placement reproduces the creator's worker tensors; nothing written")
    sa, sb, nm = best; print(f"placement: {nm}", flush=True)
    for r, d in roles.items():
        res, s = build(tmpl, aps, heads, d) if r != first else (res, s); out = {k: tmpl[k] for k in other}
        for ap, (A, B) in res.items():
            out[aps[ap]["A"]] = (A * (s if sa else 1.0)).astype(tmpl[aps[ap]["A"]].dtype)
            out[aps[ap]["B"]] = (B * (s if sb else 1.0)).astype(tmpl[aps[ap]["B"]].dtype)
        assert set(out) == set(tmpl)
        save_file(out, f"{od}/{r}.safetensors")
        print(f"{r}: {d} (scale {s:g}) -> {od}/{r}.safetensors, {len(out)} tensors, "
              f"mean |B| {np.mean([np.abs(out[v['B']]).mean() for v in aps.values()]):.4g}", flush=True)


if __name__ == "__main__":
    main()

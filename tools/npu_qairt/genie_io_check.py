#!/usr/bin/env python3
"""Genie graph I/O quantization check + shared I/O overrides (owner 2026-12-11 14:16 UTC: rebuild the ctx).

Root cause of GenieDialog_create -1 on the phone (QAIRT 2.52 Genie source, qualla/engines/qnn-htp/nsp-model.cpp):
NspEngine::load -> QnnNspModel::validateModel() "Check 4 - Quantization parameter match": every tensor name that
appears in more than one graph variant (AR-128 and AR-1 here) must carry the same scale/offset, and each KV cache
input <prefix>*_in is compared with its <prefix>*_out. Our AR-128 and AR-1 graphs were quantized separately, so 65
I/O tensors differ and the KV inputs got an empty range. Genie reports this only on stderr (QNN_ERROR is fprintf
stderr off-Hexagon), which Android drops, so the phone log stopped after "Model Init complete".

  check <ctx.json>                      simulate Check 4 on a qnn-context-binary-utility json; exit 1 on any error
  overrides <ctx.json> <graph> <out>    qairt-converter --quantization_overrides json: every graph I/O name of <graph>
                                        (logits excluded, as in Genie), KV *_in = encoding of its *_out
"""
import json, sys

KV_PREFIXES = ("past_", "swa_")  # the cache-groups of genie_config.json
OUTPUT = "logits"                 # m_layerNames[LayerType::OUTPUT], skipped by Check 4


def load_ctx_io(path):
    """[(graph_name, [(tensor_name, scale, offset, kind)])] from a qnn-context-binary-utility json."""
    j = json.load(open(path)); info = j.get("info", j); out = []
    for gr in info.get("graphs", []):
        gi = gr.get("info", gr); ts = []
        for kind in ("graphInputs", "graphOutputs"):
            for t in gi.get(kind, []):
                ti = t.get("info", t); so = (ti.get("quantizeParams") or {}).get("scaleOffset") or {}
                ts.append((ti["name"], so.get("scale"), so.get("offset"), kind))
        out.append((gi["graphName"], ts))
    return out


def save_ctx_io(graphs, path):
    gs = []
    for name, ts in graphs:
        gi = {"graphName": name, "graphInputs": [], "graphOutputs": []}
        for t, s, o, kind in ts:
            gi[kind].append({"info": {"name": t, "quantizeParams": {"scaleOffset": {"scale": s, "offset": o}}}})
        gs.append({"info": gi})
    json.dump({"info": {"graphs": gs}}, open(path, "w"), indent=0)


def _out_name(t):
    if t.endswith("_in") and t.startswith(KV_PREFIXES):
        return t[: t.rfind("_")] + "_out"
    return t


def check4(graphs):
    """Genie's Check 4, line for line: inputs then outputs per variant; the first sight of a tensor is stored
    under its own name (so a KV *_in is stored as *_in), later sights are compared under the *_out name."""
    seen, errs = {}, []
    for gname, ts in graphs:
        for kind in ("graphInputs", "graphOutputs"):
            for t, s, o, k in ts:
                if k != kind: continue
                name = _out_name(t)
                if name == OUTPUT: continue
                if name in seen:
                    if seen[name] != (s, o): errs.append((gname, t))
                else:
                    seen[t] = (s, o)
    return errs


def make_overrides(graphs, ref):
    ts = dict(graphs)[ref]; enc = {t: (s, o) for t, s, o, _ in ts}; ae = {}
    for t, _, _, _ in ts:
        if t == OUTPUT: continue
        s, o = enc[_out_name(t)] if _out_name(t) in enc else enc[t]
        ae[t] = [{"bitwidth": 16, "dtype": "int", "is_symmetric": "False",
                  "min": s * o, "max": s * (o + 65535), "offset": o, "scale": s}]
    return {"activation_encodings": dict(sorted(ae.items())), "param_encodings": {}}


def apply_overrides(graphs, ov):
    ae = ov["activation_encodings"]
    return [(n, [(t, ae[t][0]["scale"], ae[t][0]["offset"], k) if t in ae else (t, s, o, k) for t, s, o, k in ts])
            for n, ts in graphs]


def main(a):
    if len(a) >= 2 and a[0] == "check":
        graphs = load_ctx_io(a[1])
        errs = check4(graphs) or check4(list(reversed(graphs)))  # Genie order first; the other order must agree
        print(f"Genie Check 4 on {[n for n, _ in graphs]}: {len(errs)} errors")
        for gname, t in errs[:80]: print(f"  {gname} : {t} - Non-identical quantization parameters")
        return 1 if errs else 0
    if len(a) == 4 and a[0] == "overrides":
        ov = make_overrides(load_ctx_io(a[1]), a[2]); json.dump(ov, open(a[3], "w"), indent=1)
        print(f"{len(ov['activation_encodings'])} I/O encodings from {a[2]} -> {a[3]}"); return 0
    print(__doc__); return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

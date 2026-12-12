#!/usr/bin/env python3
"""LoRA v3 creator inputs on the Genie-layout graph (qai-hub-models 0.68.0 templates/gemma4, BSD-3, local CPU):
base ONNX + one ONNX per role with Conv LoRA branches on the SHA projections (q/k/v_proj_sha.<h>, o_proj_conv), static
AR-<seq> / CL-<ctx>, Genie I/O names. Tiny mode (cut layers, random init) for the smoke; full mode loads the E2B weights.
usage: trunk_lora.py <hf_ckpt_dir> <out> <layers> <seq> <ctx>"""
import json, os, shutil, sys
from pathlib import Path
import numpy as np, torch

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import re
import smoke_lora as S   # scopes()

# The template's dynamo graph keeps no module scopes on its Conv nodes (run 47913697932), so attach points are named from
# the Conv weight initializer: ...layers.<i>.self_attn.<q|k|v>_proj_sha.<h>[.base_layer].weight or ...o_proj_conv...
AP = re.compile(r"layers[._](\d+)[._]self_attn[._]((?:q|k|v)_proj_sha[._]\d+|o_proj_conv)(?:[._]base_layer)?[._]weight$")


def ap_name(w):
    if "lora" in w: return None
    m = AP.search(w)
    return f"layers.{m.group(1)}.self_attn." + re.sub(r"sha_(\d+)$", r"sha.\1", m.group(2)) if m else None


def rename_ap(path):
    import onnx
    g = onnx.load(path); seen = set()
    for n in g.graph.node:
        if n.op_type == "Conv" and len(n.input) > 1:
            a = ap_name(n.input[1])
            if a and a not in seen: seen.add(a); n.name = a
    onnx.save(g, path, save_as_external_data=True, all_tensors_to_one_file=True, location=os.path.basename(path) + ".data")
    return seen

ck, out = Path(sys.argv[1]), os.path.abspath(sys.argv[2]); L, SEQ, CTX = (int(x) for x in sys.argv[3:6])
ROLES = S.ROLES
S.TS = tuple(f"{p}_proj_sha.{h}" for p in "qkv" for h in range(8)) + ("o_proj_conv",)
TARGET = r"^(?!.*(?:vision|audio)).*layers\.\d+\.self_attn\.((q|k|v)_proj_sha\.\d+|o_proj_conv)$"

full = json.load(open(ck / "config.json")); ft = full.get("text_config", full)
tiny = L < ft["num_hidden_layers"]; shared = L // 2 if tiny else ft["num_kv_shared_layers"]
cdir = ck
if tiny:
    cdir = Path("/mnt/q/ckpt_cut"); cdir.mkdir(parents=True, exist_ok=True)
    for f in ck.iterdir():
        if f.name != "config.json" and not (cdir / f.name).exists(): os.symlink(f, cdir / f.name)
    c = json.load(open(ck / "config.json")); t = c.get("text_config", c)
    t["num_hidden_layers"] = L; t["layer_types"] = t["layer_types"][:L]; t["num_kv_shared_layers"] = shared
    json.dump(c, open(cdir / "config.json", "w"), indent=1)

from qai_hub_models.models.templates.gemma4.model import Gemma4PreSplitBase


class E2B(Gemma4PreSplitBase):
    num_layers = L; hidden_size = ft["hidden_size"]; num_attention_heads = ft["num_attention_heads"]
    num_key_value_heads = ft["num_key_value_heads"]; head_dim = ft["head_dim"]; global_head_dim = ft.get("global_head_dim") or 512
    num_kv_shared_layers = shared; sliding_window_pattern = 5; sliding_window = ft["sliding_window"]
    hidden_size_per_layer_input = ft["hidden_size_per_layer_input"]; hf_repo_name = str(cdir); split_model_name = "Gemma4_E2B"
    num_splits = 1; num_layers_per_split = None; split_lm_head = False; splitting_points = [L]
    model_id = "gemma_4_e2b_it_local"; model_asset_version = 1; min_memory_recommended = 16


def build(keep_tables=False):
    torch.manual_seed(0); m = E2B(checkpoint=str(cdir), load_pretrained=not tiny); m._exporting_onnx = True
    if not keep_tables: drop_tables(m)
    qnn_norms(m)   # owner 2026-12-12 20:02 "الطريق الأول"
    return m


def drop_tables(m):
    """The graph takes inputs_embeds + per_layer_inputs (host LUTs), so the token and PLE tables (1.6 + 9.4 GB fp32 on E2B)
    are dead weight in the export; the full build's runner died during the export (run 47932972271)."""
    tm = m.model.model; heads = {id(p) for n, p in m.model.named_parameters() if "lm_head" in n}
    for name in ("embed_tokens_per_layer", "embed_tokens"):
        e = getattr(tm, name, None); w = getattr(e, "weight", None)
        if w is None or id(w) in heads or w.data_ptr() in {p.data_ptr() for n, p in m.model.named_parameters() if "lm_head" in n}: continue
        e.weight = torch.nn.Parameter(torch.zeros(1, w.shape[1]), requires_grad=False); del w
    import gc; gc.collect()


class QNorm(torch.nn.Module):
    """Qualcomm's QNNCompatibleRMSNorm form (qai_hub_models gemma4/vision_encoder_adaptations.py): x / sqrt(mean(x^2)+eps) * w
    with no casts, which qairt-converter fuses into one RmsNorm op. The template's rsqrt form (pow -0.5) stayed as separate
    16-bit ops whose x^2 ranges reached 3.3e6 in the phone's DLC (run 49008928008), so most squares rounded to 0."""
    def __init__(s, eps, w=None):
        super().__init__(); s.eps = eps
        if w is not None: s.weight = torch.nn.Parameter(w, requires_grad=False)

    def forward(s, x):
        y = x / torch.sqrt(x.pow(2).mean(-1, keepdim=True) + s.eps)
        return y * s.weight if hasattr(s, "weight") else y


def qnn_norms(m):
    """Swap every *RMSNorm module for QNorm, checked numerically against the original (weight w or 1+w)."""
    n = 0
    for name, mod in list(m.named_modules()):
        if isinstance(mod, QNorm) or not type(mod).__name__.endswith("RMSNorm"): continue
        eps = float(getattr(mod, "eps", getattr(mod, "variance_epsilon", 1e-6)))
        w = getattr(mod, "weight", None) if getattr(mod, "with_scale", True) else None
        x = torch.randn(3, w.shape[-1] if w is not None else 8)
        with torch.no_grad():
            ref = mod(x).float()
            for c in ([None] if w is None else [w.detach().float().clone(), 1 + w.detach().float()]):
                q = QNorm(eps, c)
                if torch.allclose(q(x), ref, atol=1e-4, rtol=1e-3): break
            else: raise RuntimeError(f"no QNN RMSNorm form matches {name} ({type(mod).__name__})")
        parent, _, leaf = name.rpartition("."); setattr(m.get_submodule(parent) if parent else m, leaf, q); n += 1
    print("RMSNorms in QNN form:", n, flush=True); return n


class Wrap(torch.nn.Module):
    def __init__(s, m): super().__init__(); s.m = m
    def forward(s, *a): return tuple(s.m(*a))


def export(m, path):
    spec = m.get_input_spec(sequence_length=SEQ, context_length=CTX)
    args = tuple(torch.zeros(tuple(v.shape), dtype=torch.int32 if "int" in str(v.dtype) else torch.float32) for v in spec.values())
    os.makedirs(os.path.dirname(path), exist_ok=True)
    torch.onnx.export(Wrap(m), args, path, input_names=list(spec), output_names=list(m.get_output_spec()), opset_version=18,
                      dynamo=True, external_data=True)
    print(path, "attach points named:", len(rename_ap(path)), flush=True); return spec


def load_trained(m, d):
    """HF PEFT q/k/v/o LoRA (A [r,in], B [out,r]) -> the SHA convs: per head h, lora_A = A, lora_B = B rows of head h."""
    from safetensors.torch import load_file
    sd = load_file(f"{d}/adapter_model.safetensors"); mods = dict(m.model.named_modules()); ok = skip = 0
    nh = {"q": E2B.num_attention_heads, "k": E2B.num_key_value_heads, "v": E2B.num_key_value_heads}
    for k, A in sd.items():
        mm = re.search(r"layers\.(\d+)\.self_attn\.([qkvo])_proj\.lora_A\.(?:[^.]+\.)?weight$", k)
        if not mm: continue
        i, p = int(mm.group(1)), mm.group(2); B = sd[k.replace("lora_A", "lora_B")]
        if i >= L: continue
        if p == "o": targets = [(f"layers.{i}.self_attn.o_proj_conv", B)]
        else:
            hd = B.shape[0] // nh[p]; targets = [(f"layers.{i}.self_attn.{p}_proj_sha.{h}", B[h * hd:(h + 1) * hd]) for h in range(nh[p])]
        for name, b in targets:
            mod = next((v for kk, v in mods.items() if kk.endswith(name) and hasattr(v, "lora_A")), None)
            if mod is None: skip += 1; continue   # KV-shared layers have no k/v projections
            mod.lora_A["a"].weight.copy_(A.float()[:, :, None, None]); mod.lora_B["a"].weight.copy_(b.float()[:, :, None, None]); ok += 1
    print(f"trained adapter {d}: {ok} SHA modules loaded, {skip} skipped (no projection in KV-shared layers)", flush=True)
    if ok == 0: raise SystemExit("PROBLEM: no adapter tensor matched")


def merge_unload(m):
    """No-LoRA graph (owner 2026-12-09): fold every injected LoRA branch into its base conv and put the base conv back, so the
    export has no LoRA ops. Same outputs as the LoRA-on model."""
    from peft.tuners.tuners_utils import BaseTunerLayer
    for name, mod in list(m.model.named_modules()):
        for cn, ch in list(mod.named_children()):
            if isinstance(ch, BaseTunerLayer):
                ch.merge(adapter_names=["a"]); setattr(mod, cn, ch.get_base_layer())
    assert not [n for n, _ in m.model.named_parameters() if "lora_" in n], "lora parameters left"


def drop_base(out):
    """Disk (runs 48286323688 / 48286328148: 'No space left on device'): the plain base export (~10 GB with its external data) is not
    needed once the merged graph is built from the model itself, so the no-LoRA path deletes it before that export."""
    shutil.rmtree(f"{out}/base", ignore_errors=True)


def calib(spec):
    """input_list.txt: TL_CALIB = a training jsonl (training rows only; never eval/held-out) -> real Genie inputs via the
    template's build_gemma4_genie_inputs; without it, placeholder tensors (smoke)."""
    rd = f"{out}/calib"; os.makedirs(rd, exist_ok=True); lines = []; cf = os.environ.get("TL_CALIB", ""); n = int(os.environ.get("TL_NCAL", "16"))
    samples = []
    if cf:
        from transformers import AutoTokenizer
        from qai_hub_models.models.templates.gemma4.model import build_gemma4_genie_inputs, Gemma4RopeEmbedding
        tok = AutoTokenizer.from_pretrained(str(ck)); m = build(keep_tables=True); rope = Gemma4RopeEmbedding(max_length=CTX, config=m.llm_config)
        for line in open(cf, encoding="utf-8"):
            if len(samples) >= n: break
            if not line.strip(): continue
            row = json.loads(line); ms = row.get("messages")
            text = tok.apply_chat_template(ms, tokenize=False) if ms else row.get("text", "")
            ids = list(tok(text, add_special_tokens=False)["input_ids"])   # (run 47949036422: tokenize=True gave a BatchEncoding -> 0 rows)
            if len(ids) < SEQ: continue
            st = (len(samples) * 37) % max(1, len(ids) - SEQ + 1) if SEQ == 1 else 0
            with torch.no_grad():
                d = build_gemma4_genie_inputs(torch.tensor([ids[st:st + SEQ]]), m.model.model, m.llm_config, SEQ, CTX, E2B.num_layers, 5,
                                              E2B.num_kv_shared_layers, E2B.head_dim, E2B.global_head_dim, E2B.sliding_window, rope)
            samples.append({k: d[k].float().numpy() for k in spec})
        del m; print(f"calibration: {len(samples)} training rows from {cf}", flush=True)
        if not samples: raise SystemExit("PROBLEM: no calibration row long enough")
    rng = np.random.default_rng(0)
    for k in range(len(samples) or 4):
        parts = []
        for name, v in spec.items():
            shp = tuple(v.shape)
            if samples: a = samples[k][name].astype(np.float32).reshape(shp)
            elif "mask" in name: a = np.zeros(shp, np.float32)
            elif name.endswith("_cos"): a = np.ones(shp, np.float32)
            elif name.endswith("_sin"): a = np.zeros(shp, np.float32)
            elif name.endswith("_in"): a = (rng.standard_normal(shp) * 0.1).astype(np.float32)
            else: a = (rng.standard_normal(shp) * 0.05).astype(np.float32)
            f = f"{rd}/{name}_{k}.raw"; a.tofile(f); parts.append(f"{name}:={f}")
        lines.append(" ".join(parts))
    open(f"{out}/input_list.txt", "w").write("\n".join(lines) + "\n")


def nolora_main():
    """One graph with no LoRA ops (owner 2026-12-09): the first TL_ADAPTERS adapter merged into the base (none: plain base). ONE model in
    memory and ONE export: the first version exported the plain base first and lost the runner in AR-128 (run 48306982675)."""
    from peft import LoraConfig, inject_adapter_in_model
    d = next(iter(dict(x.split("=", 1) for x in os.environ.get("TL_ADAPTERS", "").split(",") if x).values()), None)
    m = build()
    if d:
        ac = json.load(open(f"{d}/adapter_config.json"))
        inject_adapter_in_model(LoraConfig(r=ac.get("r", 16), lora_alpha=ac.get("lora_alpha", 32), lora_dropout=0.0, target_modules=TARGET), m.model, adapter_name="a")
        with torch.no_grad(): load_trained(m, d); merge_unload(m)
    spec = m.get_input_spec(sequence_length=SEQ, context_length=CTX); calib(spec)
    export(m, f"{out}/nolora/nolora.onnx"); del m
    print("no-LoRA graph:", f"{out}/nolora/nolora.onnx", "merged adapter:", d, flush=True); return 0


def main():
    import onnx, yaml
    from peft import LoraConfig, inject_adapter_in_model
    if os.environ.get("TL_NOLORA") == "1": return nolora_main()
    spec = export(build(), f"{out}/base/base.onnx")
    g = onnx.load(f"{out}/base/base.onnx", load_external_data=False)
    io = {"inputs": {i.name: [d.dim_value for d in i.type.tensor_type.shape.dim] for i in g.graph.input},
          "outputs": {o.name: [d.dim_value for d in o.type.tensor_type.shape.dim] for o in g.graph.output}}
    json.dump(io, open(f"{out}/genie_io.json", "w"), indent=1); print("IO", json.dumps(io)[:2500], flush=True)
    mapping = {n.name: n.name for n in g.graph.node if n.op_type == "Conv" and n.name.startswith("layers.")}
    print("attach points:", len(mapping), sorted(mapping)[:6], flush=True)
    if not mapping:
        print("conv nodes (first 12):", [(n.name, list(n.input)) for n in g.graph.node if n.op_type == "Conv"][:12]); return 1
    json.dump(mapping, open(f"{out}/base/node_mapping.json", "w"), indent=1)
    use = [{"name": "base", "adapter_names": [], "model_name": f"{out}/base/base.onnx"}]; ad = []
    calib(spec)
    # TL_ADAPTERS="worker=<peft dir>,retry=...": trained adapters (stage 2: the same dir in every slot -> one graph);
    # a role without a dir gets a random adapter (smoke)
    ads = dict(x.split("=", 1) for x in os.environ.get("TL_ADAPTERS", "").split(",") if x)
    graphs = {}
    for r in ROLES:
        src = ads.get(r, "random")
        if src not in graphs:
            rank, alpha = 16, 32
            if src != "random":
                ac = json.load(open(f"{src}/adapter_config.json")); rank, alpha = ac.get("r", 16), ac.get("lora_alpha", 32)
            m = build(); inject_adapter_in_model(LoraConfig(r=rank, lora_alpha=alpha, lora_dropout=0.0, target_modules=TARGET), m.model, adapter_name="a")
            with torch.no_grad():
                if src == "random":
                    for n, p in m.model.named_parameters():
                        if "lora_B" in n: p.normal_(0, 0.02)
                else: load_trained(m, src)
            gp = f"{out}/g{len(graphs)}/g{len(graphs)}.onnx"; export(m, gp); del m; graphs[src] = (gp, rank, alpha)
        gp, rank, alpha = graphs[src]; os.makedirs(f"{out}/{r}", exist_ok=True)
        c = {"name": r, "peft_type": "LORA", "rank": rank, "alpha": alpha, "r": rank, "lora_alpha": alpha, "lora_dropout": 0.0, "bias": "none",
             "target_modules": ["q_proj", "k_proj", "v_proj", "o_proj"], "task_type": "CAUSAL_LM", "target_operator_names": sorted(mapping)}
        json.dump(c, open(f"{out}/{r}/{r}.json", "w"), indent=1)
        ad.append({"name": r, "lora_config": f"{out}/{r}/{r}.json"})
        use.append({"name": r, "adapter_names": [r], "model_name": gp, "adapter_alphas": [1.0]})
    yaml.safe_dump({"adapter": ad, "attach_point_onnx_mapping": f"{out}/base/node_mapping.json", "use-case": use},
                   open(f"{out}/lora.yaml", "w"), sort_keys=False)
    return 0


if __name__ == "__main__":
    sys.exit(main())

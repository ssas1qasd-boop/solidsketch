"""Owner 2026-12-05: after stage 1, before stage 2: stage 1's LoRA merged into Gemma 4 E2B-it and exported to a CPU
.litertlm (litert-torch export_hf, vision encoder included: the app sends the drawing's picture), for the 240 chat test on
the emulator. A private Kaggle CPU kernel. Inputs: the Kaggle model google/gemma-4 (transformers, gemma-4-e2b-it) and the
dataset with stage 1's adapter (export.sh). WHICH = "base" exports the base the same way (a control: export loss vs training).
The merge writes W + (alpha / r) * B @ A straight into the base's own safetensors files, so every key keeps its name
(a model saved after merge_and_unload renames Gemma4ClippableLinear keys, litert-torch issue 998), tested on the host
(tools/train/tests/test_merge.py). Ends with a CPU check: the .litertlm loaded by litert_lm, one short answer."""
import glob, json, os, shutil, subprocess, sys, time

WHICH = os.environ.get("SS_WHICH", "trained")
NPU = os.environ.get("SS_TARGET") == "npu"   # owner 2026-12-05: the float bundle for the phone NPU build (npu.py)
ADAPTER_DS = "solidsketch-lora-f-final"
# On a Kaggle kernel the paths below; on the GitHub runner (train.yml train-export-gh: 16 GB RAM + swap, because Kaggle's
# 30 GB was killed building the per-layer embedder) SS_MODEL_DIR / SS_ADAPTER_DIR / SS_OUT / SS_TMP point at local folders.
OUT = os.environ.get("SS_OUT", "/kaggle/working"); TMP = os.environ.get("SS_TMP", "/kaggle/tmp")
T0 = time.time()
def say(*a):
    s = f"[{(time.time() - T0) / 60:6.1f} min] " + " ".join(str(x) for x in a); print(s, flush=True)
    open(f"{OUT}/export.log", "a").write(s + "\n")


def lora_pairs(adapter):
    """{base key: (A, B)} from a PEFT adapter state dict ('base_model.model.<path>.lora_A.weight')."""
    out = {}
    for k, v in adapter.items():
        if ".lora_A." not in k: continue
        path = k.replace("base_model.model.", "", 1).split(".lora_A.")[0]
        out[path] = (v, adapter[k.replace(".lora_A.", ".lora_B.")])
    return out


def base_key(path, keys):
    for k in (path + ".weight", path + ".linear.weight"):
        if k in keys: return k
    return None


def merge_file(tensors, pairs, scale, done):
    """W += scale * B @ A for every pair whose base key is in this file (in float32, then the file's own dtype)."""
    import torch
    for path, (a, b) in pairs.items():
        k = base_key(path, tensors)
        if k is None: continue
        w = tensors[k]; tensors[k] = (w.float() + scale * (b.float() @ a.float())).to(w.dtype); done.add(path)
    return tensors


def export_flags(npu):
    flags = {"externalize_embedder": "True", "task": "image_text_to_text", "export_vision_encoder": "True",
             "vision_encoder_quantization_recipe": "dynamic_wi8_afp32", "quantization_recipe": "dynamic_wi8_afp32",
             "prefill_lengths": "128,256,1024", "cache_length": "8192", "bundle_litert_lm": "True",
             "experimental_transpile_chat_template_for_minijinja": "True",
             "experimental_lightweight_conversion": "True"}
    if npu:   # owner 2026-12-05: the phone's NPU build starts from a float bundle (tools/train/export/npu.py quantizes it)
        flags.update({"split_cache": "True", "quantization_recipe": "", "prefill_lengths": "1024",
                      "cache_length": os.environ.get("SS_NPU_CACHE", "4096"),
                      # run 47542423100: a vision encoder forces a single-token embedder, and the NPU calibration needs the
                      # prefill_embedder_<n> signatures; the NPU build is text-only (the app sends no picture to such a model)
                      # run 47567510609: calibration rows are all > 128 tokens, so a prefill_128 signature never ran
                      # and quantize had no stats for it (KeyError prefill_128_kv_cache_k_0): only 1024
                      "task": "text_generation", "export_vision_encoder": "False"})
        flags.pop("vision_encoder_quantization_recipe", None)
    return flags


def main():
    if not os.environ.get("SS_MODEL_DIR"):
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "transformers==5.16.1", "litert-torch", "litert-lm",
                        "protobuf>=6.31.1,<7"], check=False)
    import torch
    from safetensors.torch import load_file, save_file
    os.makedirs(OUT, exist_ok=True); os.makedirs(TMP, exist_ok=True)
    mdir = os.environ.get("SS_MODEL_DIR") or os.path.dirname(sorted(glob.glob("/kaggle/input/**/gemma-4-e2b-it/**/config.json", recursive=True))[0])
    say("model", mdir, "which", WHICH)
    src = mdir
    if WHICH != "base":   # trained (stage 1) and final (stage 2): both merge their LoRA
        # owner 2026-12-05 19:12: stage 3 = a fresh r=32 LoRA on stage 2 merged in: SS_ADAPTER_DIR lists both (a:b), in order
        ad = os.environ["SS_ADAPTER_DIR"].split(":") if os.environ.get("SS_ADAPTER_DIR") else \
             [os.path.dirname(f) for f in glob.glob("/kaggle/input/**/adapter_model.safetensors", recursive=True) if f"/{ADAPTER_DS}/" in f]
        if not ad: say("STOP: no adapter in", ADAPTER_DS); sys.exit(2)
        adapters = []
        for d in ad:
            cfg = json.load(open(f"{d}/adapter_config.json")); scale = cfg["lora_alpha"] / cfg["r"]
            pairs = lora_pairs(load_file(f"{d}/adapter_model.safetensors")); adapters.append((pairs, scale, set()))
            say(f"adapter {d}: {len(pairs)} LoRA pairs, r {cfg['r']}, scale {scale}")
        src = f"{TMP}/merged"; shutil.rmtree(src, ignore_errors=True); shutil.copytree(mdir, src, ignore=shutil.ignore_patterns("*.safetensors"))
        for f in sorted(glob.glob(f"{mdir}/*.safetensors")):
            t = load_file(f)
            for pairs, scale, done in adapters: t = merge_file(t, pairs, scale, done)
            save_file(t, f"{src}/{os.path.basename(f)}", metadata={"format": "pt"})
            # SS_DROP_BASE=1 (CI): the base shard goes once merged, so the runner's disk holds one copy of the model
            if os.environ.get("SS_DROP_BASE") == "1": del t; os.remove(f)
        for pairs, scale, done in adapters:
            missing = sorted(set(pairs) - done)
            if missing: say("STOP: LoRA pairs with no base weight:", len(missing), missing[:5]); sys.exit(2)
        say(f"merged all {sum(len(d) for _, _, d in adapters)} pairs of {len(adapters)} adapter(s) into", src, "| disk free GB:", shutil.disk_usage(TMP).free // 2**30)
    out = f"{TMP}/export"; shutil.rmtree(out, ignore_errors=True)
    # litert-torch 0.10.0 (PyPI, 2026-12): MODEL OUTPUT_DIR are positional; no --jinja_chat_template_override, the template
    # is transpiled for the runtime's minijinja instead; no delete_in_memory_params (needs use_v2; the runner has 64 GB swap)
    flags = export_flags(NPU)
    _h = subprocess.run(["litert-torch", "export_hf", "--help"], capture_output=True, text=True); help_text = _h.stdout + _h.stderr
    unknown = [f for f in flags if f"--{f}=" not in help_text]
    if unknown: say("STOP: this litert-torch has no flag(s)", unknown); sys.exit(3)
    cmd = ["litert-torch", "export_hf", src, out] + [f"--{k}={v}" for k, v in flags.items()]
    say("export:", " ".join(cmd))
    r = subprocess.run(cmd, capture_output=True, text=True)
    # the converter dumps whole MLIR modules on failure; drop those lines so the real error stays in the kept tail
    def no_ir(t): return "\n".join(l for l in t.splitlines() if "vhlo." not in l and not l.lstrip().startswith(("%", "^bb")))
    open(f"{OUT}/export-tool.log", "w").write(no_ir(r.stdout)[-20000:] + "\n--- stderr ---\n" + no_ir(r.stderr)[-30000:])
    found = sorted(glob.glob(f"{out}/**/*.litertlm", recursive=True))
    if r.returncode or not found: say("STOP: export failed, rc", r.returncode, "see export-tool.log"); sys.exit(3)
    name = f"{OUT}/gemma-4-E2B-it-solidsketch-{WHICH}{'-float' if NPU else ''}.litertlm"; shutil.move(found[0], name)
    say(f"exported {name}: {os.path.getsize(name) / 2 ** 30:.2f} GB")
    if NPU:   # a float NPU bundle is not a CPU model: npu.py comes next
        json.dump({"which": WHICH, "file": os.path.basename(name), "bytes": os.path.getsize(name), "cpu_check_rc": 0,
                   "cpu_answer": "skipped (NPU float bundle)"}, open(f"{OUT}/export.json", "w"), indent=1); return
    check = ("import litert_lm, sys; e = litert_lm.Engine(sys.argv[1], max_num_tokens=2048); c = e.create_conversation(system_message='You are a helpful assistant.'); "
             "r = c.send_message('Reply with the single word OK.', max_output_tokens=16); print('CPU ANSWER:', r)")
    r = subprocess.run([sys.executable, "-c", check, name], capture_output=True, text=True, timeout=1800)
    say("CPU check rc", r.returncode, (r.stdout + r.stderr)[-1500:])
    json.dump({"which": WHICH, "file": os.path.basename(name), "bytes": os.path.getsize(name), "cpu_check_rc": r.returncode,
               "cpu_answer": r.stdout[-500:]}, open(f"{OUT}/export.json", "w"), indent=1)


if __name__ == "__main__":
    main()

"""Owner 2026-12-05: the compressed (quantized) NPU build of a trained model for the owner's S25 Ultra (Snapdragon 8 Elite,
SM8750). The emulator keeps the CPU .litertlm (x86_64 has no Qualcomm NPU); this file is for the phone only.
Input: the float .litertlm that export.py writes with SS_TARGET=npu (split cache, embedders outside, no quantization).
Steps (litert-torch 0.10.0's own NPU stages, run one by one so a late failure keeps the earlier work):
  1. the two embedders (token + per-layer, they stay on the CPU) weight-only int8 (ai_edge_quantizer weight_only_wi8_afp32):
     the per-layer embedder is ~9 GB in float32;
  2. calibration over the rows of tools/train/npu/calib.py (training rows only, its gate refuses held-out/test/exam rows);
  3. static quantization int8 weights / int16 activations (the a16w8 default), with the int8 embedders bundled;
  4. AOT compilation for Qualcomm SM8750 (QAIRT 2.52 from ai-edge-litert-sdk-qualcomm 2.4.1, owner 2026-12-06:
     the app ships QAIRT 2.52; qairt.py refuses any other compile version before the hours of calibration).
Usage: python3 npu.py <float.litertlm> <calib.jsonl> <out.litertlm> <work dir> <cache length>"""
import json, os, shutil, sys, tempfile, time, types

from ai_edge_quantizer import quantizer, recipe
from litert_torch.generative.export_hf.experimental.calib.calibrate import calibrate
from litert_torch.generative.export_hf.experimental.calib.quantize import quantize
from litert_torch.generative.export_hf.experimental.litert_lm_npu_compiler.litert_lm_npu_compiler import compile_litertlm
from litert_torch.generative.export_hf.experimental.litertlm_bundle import litertlm_bundle
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import qairt


def say(*a): print(time.strftime("%H:%M:%S"), *a, flush=True)


def gb(p): return f"{os.path.getsize(p) / 2 ** 30:.2f} GB"


def shrink_swap(env, run, key="SS_SWAP_AFTER_CALIB_GB"):
    """Run 47561447013: quantize filled / (the swap file is on the same disk). After calibration the swap file is cut
    to SS_SWAP_AFTER_CALIB_GB (0 = off). Nothing without SS_SWAP_FILE. False if swapoff fails (the file is kept)."""
    f = env.get("SS_SWAP_FILE"); g = int(env.get(key, "0") or 0)
    if not f or (key != "SS_SWAP_AFTER_CALIB_GB" and key not in env): return False   # before-calibrate cut: only if set
    if run(["sudo", "swapoff", f]).returncode != 0: say("swapoff failed, swap kept"); return False
    run(["sudo", "rm", "-f", f])
    if g > 0:
        run(["sudo", "fallocate", "-l", f"{g}G", f]); run(["sudo", "chmod", "600", f]); run(["sudo", "mkswap", f])
        run(["sudo", "swapon", f])
    say("swap now", f"{g} GB"); return True


def show_errors(d, tail=20000):
    """Print the *.error files the AOT compiler plugin leaves under d (its exception only names the path)."""
    n = 0
    for root, _, files in os.walk(d):
        for f in sorted(files):
            if f.endswith(".error"):
                n += 1; t = open(os.path.join(root, f), encoding="utf-8", errors="replace").read()
                say("plugin error file", f, len(t), "chars:\n" + t[-tail:])
    return n


def main(src, calib, out, work, cache):
    qrc, qmsg = qairt.check(); say(qmsg)   # owner 2026-12-06: the compile QAIRT must be the app's (2.52)
    if qrc: sys.exit(qrc)
    os.makedirs(work, exist_ok=True)
    un = litertlm_bundle.unpack_litertlm(src, f"{work}/unpacked")
    say("bundle parts:", {k: os.path.basename(v) for k, v in un.items() if isinstance(v, str)})
    q = {}
    for key in ("tf_lite_embedder", "tf_lite_per_layer_embedder"):
        if not un.get(key): continue
        dst = f"{work}/{key}_wi8.tflite"
        if not os.path.exists(dst):
            qz = quantizer.Quantizer(un[key]); qz.load_quantization_recipe(recipe.weight_only_wi8_afp32())
            qz.quantize().export_model(dst, overwrite=True)
        q[key] = dst; say(key, gb(un[key]), "->", gb(dst))
    shutil.rmtree(f"{work}/unpacked", ignore_errors=True)   # calibrate() and quantize() unpack the bundle again, each in a
    tempfile.tempdir = f"{work}/t"                             # mkdtemp they never delete: kept under work, freed after each stage
    os.makedirs(tempfile.tempdir, exist_ok=True)
    cdir = f"{work}/calib_in"; os.makedirs(cdir, exist_ok=True); shutil.copy(calib, f"{cdir}/ALL.jsonl")
    rows = sum(1 for l in open(calib, encoding="utf-8") if l.strip())
    say("calibration:", rows, "rows, cache", cache)
    import subprocess   # run 47605916687: / had 31 GB before calibrate (/mnt is on / here): cut the swap first
    shrink_swap(os.environ, lambda c: subprocess.run(c, stdout=subprocess.DEVNULL), "SS_SWAP_BEFORE_CALIB_GB")
    res = f"{work}/calibration_results"   # calibrate() skips examples already done: a rerun with the same work dir goes on
    calibrate(input_litertlm=src, calibration_dataset_dir=cdir, calibration_result_save_dir=res, kv_cache_max_len=cache,
              calibration_dataset_format="jsonl", calibration_eval_task_names="ALL",
              max_calibration_decode_steps=int(os.environ.get("SS_CALIB_DECODE", "16")),
              use_profiler_based_calibration=True, enable_min_max_calibration_update=True, ema_smoothing_factor=0.95,
              overwrite=False)
    shutil.rmtree(tempfile.tempdir, ignore_errors=True); os.makedirs(tempfile.tempdir)
    say("calibration done")
    import subprocess; shrink_swap(os.environ, lambda c: subprocess.run(c, stdout=subprocess.DEVNULL))
    os.system("free -g; df -h / | tail -1")
    qd = f"{work}/quantized.litertlm"
    quantize(input_litertlm=src, output_litertlm=qd, calibration_dir=res, use_float_input_output_normalizer=False,
             skip_mlir_passes=True, calibration_range_scale=1.0, quantization_recipe=None,
             embedder_model_path=q.get("tf_lite_embedder"), ple_model_path=q.get("tf_lite_per_layer_embedder"))
    shutil.rmtree(tempfile.tempdir, ignore_errors=True); os.makedirs(tempfile.tempdir)
    say("quantized:", gb(qd))
    try:
        compile_litertlm(input_litertlm=qd, output_litertlm=out, backend="qualcomm", soc_model="SM8750", model_name=None,
                         intermediate_dir=f"{work}/compile", overwrite=True)
    except Exception:
        show_errors(work); raise
    say("compiled for SM8750:", out, gb(out))
    json.dump({"file": os.path.basename(out), "bytes": os.path.getsize(out), "soc": "SM8750", "calib_rows": rows,
               "cache": cache, "qairt": qairt.version(qairt.sdk_dir()), "quant": "static int8 weights / int16 activations, embedders weight-only int8"},
              open(os.path.splitext(out)[0] + ".npu.json", "w"), indent=1)


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) != 5: print(__doc__); sys.exit(2)
    main(a[0], a[1], a[2], a[3], int(a[4]))

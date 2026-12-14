#!/usr/bin/env python3
"""Path 2, AI Hub try (owner 2026-12-14 01:13 "جرب", 01:29 "يضغط بالطريقة الجديدة"): quantize the same float no-LoRA AR-128 graph
(stage-2 adapter merged) with Qualcomm AI Hub's quantize job (AIMET based) instead of qairt-quantizer min-max.
Calibration = the same h2loop-style samples h2l_graphs.py wrote (training rows only). Weights int8, activations int16.
usage: aihub_h2l.py submit <graph_dir> <out_dir>      -> uploads model + data, submits, writes <out_dir>/aihub_job.txt
       aihub_h2l.py status <job_id>                   -> prints the job status as AI Hub reports it
The API token comes from `qai-hub configure` (secret AIHUB_TOKEN); it is never printed."""
import glob, os, shutil, sys, time
import numpy as np


def status(job_id):
    import qai_hub as hub
    j = hub.get_job(job_id); s = j.get_status()
    print(f"job {j.job_id} name={j.name} status={s.code} message={s.message!r}", flush=True)
    for k in ("date", "creation_time", "start_time", "completion_time", "duration"):
        if hasattr(j, k): print(f"  {k}: {getattr(j, k)}", flush=True)
    print("  url:", j.url, flush=True)
    return j, s


def submit(gdir, odir):
    import onnx, qai_hub as hub
    src = f"{gdir}/nolora"; md = "/mnt/q/aihub_model"; shutil.rmtree(md, ignore_errors=True); os.makedirs(md)
    datas = [f for f in os.listdir(src) if not f.endswith(".onnx")]
    if datas == ["nolora.onnx.data"]:
        for f in ("nolora.onnx", "nolora.onnx.data"): os.link(f"{src}/{f}", f"{md}/{f}")
    else:   # AI Hub takes one .onnx + at most one .data
        m = onnx.load(f"{src}/nolora.onnx"); onnx.save(m, f"{md}/nolora.onnx", save_as_external_data=True,
                                                       all_tensors_to_one_file=True, location="nolora.data"); del m
    sz = sum(os.path.getsize(f"{md}/{f}") for f in os.listdir(md)); print(f"model dir {os.listdir(md)} {sz/1e9:.2f} GB", flush=True)
    g = onnx.load(f"{md}/nolora.onnx", load_external_data=False)
    shp = {i.name: tuple(d.dim_value for d in i.type.tensor_type.shape.dim) for i in g.graph.input}; names = list(shp)
    cal = {n: [] for n in names}
    for line in open(f"{gdir}/input_list.txt"):
        if not line.strip(): continue
        d = dict(x.split(":=", 1) for x in line.split())
        for n in names: cal[n].append(np.fromfile(d[n], np.float32).reshape(shp[n]))
    ns = len(cal[names[0]]); print(f"calibration: {ns} samples x {len(names)} inputs, {sum(a.nbytes for v in cal.values() for a in v)/1e9:.2f} GB", flush=True)
    t0 = time.time(); model = hub.upload_model(md); t1 = time.time()
    print(f"UPLOAD model {model.model_id} took {(t1-t0)/60:.1f} min", flush=True)
    ds = hub.upload_dataset(cal, name="solidsketch-h2l-calib-train"); t2 = time.time()
    print(f"UPLOAD calibration {ds.dataset_id} took {(t2-t1)/60:.1f} min", flush=True)
    job = hub.submit_quantize_job(model=model, calibration_data=ds, weights_dtype=hub.QuantizeDtype.INT8,
                                  activations_dtype=hub.QuantizeDtype.INT16, name="solidsketch-h2l-ar128-w8a16")
    print(f"SUBMITTED quantize job {job.job_id} at {time.strftime('%H:%M', time.gmtime())} UTC  {job.url}", flush=True)
    os.makedirs(odir, exist_ok=True); open(f"{odir}/aihub_job.txt", "w").write(f"{job.job_id}\n{job.url}\n")
    for _ in range(int(os.environ.get("AH_POLL_MIN", "15"))):   # show the first minutes of queue/run, then leave it to AI Hub
        status(job.job_id); s = job.get_status()
        if s.finished: break
        time.sleep(60)


if __name__ == "__main__":
    if sys.argv[1] == "submit": submit(sys.argv[2], sys.argv[3])
    else: status(sys.argv[2])

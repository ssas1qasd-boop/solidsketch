"""Owner 2026-12-05: the T4 has no fast bf16, so fp16 mixed precision (fp16 weights, fp32 LoRA, fp16 autocast, GradScaler),
both T4s data parallel; the smoke log shows each GPU's use and steps per second. gpu_use() reads nvidia-smi's CSV.
Run: python3 tools/train/tests/test_gpu_log.py"""
import ast, os

src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
fns = [n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "gpu_use"]
assert fns, "train.py needs gpu_use(csv_text)"
g = {}; exec(compile(ast.Module(fns, []), "train.py", "exec"), g)
assert g["gpu_use"]("0, 97, 13950, 15360\n1, 95, 13800, 15360\n") == "GPU0 97% 13.6/15.0 GB, GPU1 95% 13.5/15.0 GB"
assert g["gpu_use"]("") == "GPU use: n/a"
# fp16 on a GPU without bf16: fp16 weights, fp16 autocast, GradScaler on
assert "dt = torch.bfloat16 if bf16 else torch.float16" in src and "GradScaler(enabled=not bf16)" in src
assert 'torch.autocast("cuda", dtype=dt)' in src and "p.data = p.data.float()" in src
assert "steps/s" in src and "gpu_use(" in src.split("def gpu_use")[1], "the step log shows steps/s and both GPUs"
print("gpu log: 1/1")

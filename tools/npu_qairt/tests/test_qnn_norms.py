"""qnn_norms (owner 2026-12-12 20:02 "الطريق الأول"): every RMSNorm becomes Qualcomm's QNNCompatibleRMSNorm form
x / sqrt(mean(x^2)+eps) * w with the same output, and nothing that is not an RMSNorm changes."""
import os, torch
from torch import nn
src = open(os.path.join(os.path.dirname(__file__), "..", "trunk_lora.py")).read()
g = {"torch": torch}; exec(src[src.index("class QNorm"):src.index("class Wrap")], g)
QNorm, qnn_norms = g["QNorm"], g["qnn_norms"]


class QhmRMSNorm(nn.Module):            # qai_hub_models gemma4 model_adaptations.Gemma4RMSNorm (rsqrt + casts)
    def __init__(s, d, with_scale=True):
        super().__init__(); s.eps = 1e-6; s.with_scale = with_scale
        if with_scale: s.weight = nn.Parameter(torch.randn(d))
    def forward(s, x):
        t = x.dtype; x = x.float(); x = x * torch.rsqrt(x.pow(2).mean(-1, keepdim=True) + s.eps)
        return (x * s.weight.float() if s.with_scale else x).to(t)


class OnePlusRMSNorm(nn.Module):        # Gemma 2/3 style (1 + w)
    def __init__(s, d): super().__init__(); s.variance_epsilon = 1e-6; s.weight = nn.Parameter(torch.randn(d) * 0.1)
    def forward(s, x): return x * torch.rsqrt(x.pow(2).mean(-1, keepdim=True) + s.variance_epsilon) * (1 + s.weight)


class M(nn.Module):
    def __init__(s):
        super().__init__(); s.a = QhmRMSNorm(16); s.b = QhmRMSNorm(8, with_scale=False); s.c = OnePlusRMSNorm(16)
        s.lin = nn.Linear(16, 16); s.sub = nn.Sequential(QhmRMSNorm(16))
    def forward(s, x): return s.c(s.sub(s.a(s.lin(x)))) + s.b(x[..., :8]).sum(-1, keepdim=True)


torch.manual_seed(0); m = M(); x = torch.randn(2, 5, 16)
with torch.no_grad(): ref = m(x)
assert qnn_norms(m) == 4
assert all(isinstance(mod, QNorm) for mod in (m.a, m.b, m.c, m.sub[0])) and isinstance(m.lin, nn.Linear)
with torch.no_grad(): out = m(x)
assert torch.allclose(out, ref, atol=1e-4, rtol=1e-4), (out - ref).abs().max()
assert not hasattr(m.b, "weight")
assert qnn_norms(m) == 0                 # idempotent


class Weird(nn.Module):                  # a norm whose math matches neither form must stop the build
    def __init__(s): super().__init__(); s.eps = 1e-6; s.weight = nn.Parameter(torch.randn(4))
    def forward(s, x): return x * 3
class WeirdRMSNorm(Weird): pass
try:
    qnn_norms(nn.Sequential(WeirdRMSNorm())); raise SystemExit("FAIL: mismatching norm was replaced")
except RuntimeError: pass
print("test_qnn_norms OK")

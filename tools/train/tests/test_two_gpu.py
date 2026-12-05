"""Owner 2026-12-05: both T4s in parallel = one process per GPU (torchrun). Each rank backpropagates its half of a step
(shards), the LoRA gradients are summed in one all_reduce (sync_grads), and every rank takes the same optimizer step:
the result must equal one GPU doing all the examples. The full run goes on across Kaggle sessions: save_state /
load_state must give back the same LoRA weights, optimizer and position. Also the smoke and full settings.
Run: python3 tools/train/tests/test_two_gpu.py"""
import ast, json, os, shutil, tempfile, torch

src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
want = ("shards", "flat_grads", "set_grads", "sync_grads", "settings", "save_state", "load_state", "train_sig")
fns = [n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name in want]
assert sorted(f.name for f in fns) == sorted(want), [f.name for f in fns]
g = {}; exec("import torch, json, os, shutil, hashlib\n", g); exec(compile(ast.Module(fns, []), "train.py", "exec"), g)

assert g["shards"](list(range(7)), 2) == [[0, 2, 4, 6], [1, 3, 5]]
assert g["shards"](list(range(3)), 1) == [[0, 1, 2]]

# two ranks, simulated: rank r's flat gradients; the all_reduce is their sum
torch.manual_seed(0)
xs = [torch.randn(4) for _ in range(9)]
def make():
    torch.manual_seed(1); return torch.nn.Sequential(torch.nn.Linear(4, 3), torch.nn.Linear(3, 1))
one = make(); ranks = [make(), make()]
for x in xs: one(x).pow(2).sum().backward()
for m, part in zip(ranks, g["shards"](xs, 2)):
    for x in part: m(x).pow(2).sum().backward()
ranks[1][1].weight.grad = None                                      # a parameter that got no gradient on one rank
ps = [list(m.parameters()) for m in ranks]
flats = [g["flat_grads"](p) for p in ps]; summed = flats[0] + flats[1]
for p in ps: g["sync_grads"](p, lambda t: t.copy_(summed))         # what dist.all_reduce does on each rank
ones = list(one.parameters())
ones_flat = g["flat_grads"](ones)
ranks_two = [make(), make()]                                         # again without the dropped gradient: must match one GPU
for m, part in zip(ranks_two, g["shards"](xs, 2)):
    for x in part: m(x).pow(2).sum().backward()
f2 = [g["flat_grads"](list(m.parameters())) for m in ranks_two]; s2 = f2[0] + f2[1]
for m in ranks_two: g["sync_grads"](list(m.parameters()), lambda t: t.copy_(s2))
for m in ranks_two:
    for p, q in zip(ones, m.parameters()): assert torch.allclose(p.grad, q.grad, atol=1e-6)
opts = [torch.optim.AdamW(m.parameters(), lr=0.1) for m in ranks_two]
for o in opts: o.step()
for p, q in zip(ranks_two[0].parameters(), ranks_two[1].parameters()): assert torch.equal(p, q), "same step on every rank"
assert torch.equal(ps[0][2].grad, ps[1][2].grad), "the rank with no gradient gets the sum too"
g["sync_grads"](ps[0], None)                                         # one process: nothing to do

# resume: a tiny PEFT model, state saved and loaded into a fresh copy
from peft import LoraConfig, get_peft_model
class Tiny(torch.nn.Module):
    def __init__(self):
        super().__init__(); self.q_proj = torch.nn.Linear(4, 4); self.config = type("C", (), {"to_dict": lambda s: {}, "use_return_dict": True})()
    def forward(self, x): return self.q_proj(x)
def lora():
    torch.manual_seed(2); return get_peft_model(Tiny(), LoraConfig(r=2, target_modules=["q_proj"]))
a = lora(); tr = [p for p in a.parameters() if p.requires_grad]
opt = torch.optim.AdamW(tr, lr=0.1); sc = torch.amp.GradScaler("cpu", enabled=False)
for _ in range(3): a(torch.randn(2, 4)).pow(2).sum().backward(); opt.step(); opt.zero_grad()
d = tempfile.mkdtemp(); meta = {"step": 3, "seen": 24, "of": 96, "train_sig": "x", "sessions": 1, "done": False}
g["save_state"](os.path.join(d, "resume"), a, opt, sc, meta)
g["save_state"](os.path.join(d, "resume"), a, opt, sc, meta)        # a second save replaces the first
assert sorted(os.listdir(d)) == ["resume"], os.listdir(d)
b = lora(); trb = [p for p in b.parameters() if p.requires_grad]; optb = torch.optim.AdamW(trb, lr=0.1)
assert not all(torch.equal(x, y) for x, y in zip(tr, trb))
got = g["load_state"](os.path.join(d, "resume"), b, optb, sc)
assert got == meta, got
for x, y in zip(tr, trb): assert torch.equal(x, y), "LoRA weights back"
assert optb.state_dict()["state"][0]["step"] == opt.state_dict()["state"][0]["step"], "optimizer back"
shutil.rmtree(d)
assert g["train_sig"]([([1, 2, 3], 1)]) != g["train_sig"]([([1, 2], 1)])

s = g["settings"]("smoke")
assert (s["EPOCHS"], s["REUSE_BASE"]) == (1, False) and 80 <= s["TRAIN_N"] <= 120 and s["EVAL_N"] <= 20 and s["TIME_H"] <= 1, s
f = g["settings"]("full")
assert f["TRAIN_N"] is None and f["EVAL_N"] == 150 and f["REUSE_BASE"] and f["TIME_H"] == 6.5 and f["SAVE_EVERY"] > 0, f
assert src.count('\nMODE = "full"\n') == 1 and src.count('\nRESUME_DS = ""\n') == 1, "push.sh sets MODE and RESUME_DS"
assert "torch.distributed.run" in src and "on_gpus" not in src
print("two GPUs + resume: 1/1")
# smoke 2026-12-05 session 2: the base was scored after the resumed adapter was loaded (4/16 = the trained model's score).
# The base is scored with the adapter off, and carried in the resume point so later sessions reuse it.
assert src.count("with model.disable_adapter():") >= 1 and 'state["base"] = base' in src and 'state.get("base")' in src
print("base with the adapter off: 1/1")
# owner 2026-12-05: stage 1 = 2,800 factory rows, stage 2 = 2,800 Zero-to-CAD rows from stage 1's adapter
assert src.count('\nTRAIN_N_SET = 0\n') == 1 and src.count('\nINIT_DS = ""\n') == 1 and 'if TRAIN_N_SET: S["TRAIN_N"] = TRAIN_N_SET' in src
assert '"train_n": TRAIN_N_SET' in src and '"init_ds": INIT_DS' in src, "a resumed session keeps the stage's rows and start"
print("stages: 1/1")
# stage 1 v1 2026-12-05: NameError, TRAIN_N_SET was used (settings) before the line that defines it. Every name push.sh
# sets is defined before its first use.
import io, tokenize
toks = [t for t in tokenize.generate_tokens(io.StringIO(src).readline) if t.type == tokenize.NAME]
for name in ("MODE", "TRAIN_N_SET", "INIT_DS", "RESUME_DS", "TRAIN_DS", "BASE"):
    lines = [t.start[0] for t in toks if t.string == name]
    first_def = min(t.start[0] for t in toks if t.string == name and t.start[1] == 0)
    assert first_def == min(lines), f"{name} used on line {min(lines)} before it is defined on line {first_def}"
print("names before use: 1/1")

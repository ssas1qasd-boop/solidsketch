"""train.py's answer_loss(): Kaggle 2026-12-04, v2 #3: "torch.OutOfMemoryError: CUDA out of memory. Tried to allocate
2.39 GiB" in ForCausalLMLoss (logits.float() over the whole sequence x 262k vocab on a 15 GB T4). The loss must ask the
model only for the answer's logits (logits_to_keep, no labels) and still equal the full causal loss on the answer.
Run: python3 tools/train/tests/test_loss.py (needs torch, CPU is enough)"""
import ast, os
import torch
import torch.nn.functional as F

src = open(os.path.join(os.path.dirname(__file__), "..", "kernel", "train.py"), encoding="utf-8").read()
fn = next(n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "answer_loss")
g = {"torch": torch, "F": F}; exec(compile(ast.Module([fn], []), "train.py", "exec"), g); answer_loss = g["answer_loss"]

V = 50; torch.manual_seed(0); table = torch.randn(V, V)


class Out:
    def __init__(self, logits): self.logits = logits


class Fake(torch.nn.Module):   # logits at t depend on token t; refuses labels and full logits like a 262k-vocab T4 would
    def forward(self, input_ids, labels=None, logits_to_keep=0):
        assert labels is None, "labels make the model build the full-sequence loss (OOM)"
        if isinstance(logits_to_keep, torch.Tensor):   # transformers: a 1-D tensor = the sequence positions to keep
            assert logits_to_keep.dim() == 1 and len(logits_to_keep) < input_ids.shape[1], "full-sequence logits (OOM)"
            return Out(table[input_ids][:, logits_to_keep])
        assert 0 < logits_to_keep < input_ids.shape[1], "full-sequence logits (OOM)"
        return Out(table[input_ids][:, -logits_to_keep:])


ids = [3, 7, 1, 9, 4, 4, 2, 8, 5]; n_prompt = 5
ref = F.cross_entropy(table[torch.tensor(ids)][n_prompt - 1:-1].float(), torch.tensor(ids[n_prompt:]))
got = answer_loss(Fake(), ids, n_prompt, dev="cpu")
assert abs(got.item() - ref.item()) < 1e-5, (got.item(), ref.item())
# stage 6 multi-turn: only the masked-in tokens count (the tool Result between two turns is context)
mask = [1, 1, 0, 0]
lg = table[torch.tensor(ids)][n_prompt - 1:-1].float(); keep = [i for i, m in enumerate(mask) if m]
ref2 = F.cross_entropy(lg[keep], torch.tensor(ids[n_prompt:])[keep])
got2 = answer_loss(Fake(), ids, n_prompt, mask, dev="cpu")
assert abs(got2.item() - ref2.item()) < 1e-5, (got2.item(), ref2.item())
print("answer_loss: 2/2")

#!/usr/bin/env python3
"""plan=qairt-why: the 24 failed QDC prompts (+5 passing controls) on the float model off-device (no AI Hub compression), same app
system prompt (qdc_app_prompt.txt with the question put in both places, as qdc.sh does), greedy. TL_MLP=0 = the adapter as the AI Hub
model has it (attention LoRA only); TL_MLP=1 = attention + mlp LoRA. The app prompts share their first tokens, so that KV is computed
once (same 128-token chunks from position 0 as h2l_graphs.prefill). usage: float_why.py <hf_ckpt> <out> <prompts.txt>"""
import os, sys, time, torch
ck, out, pf = sys.argv[1:4]
sys.argv = [sys.argv[0], ck, out, "35", "128", "8192"]
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H)
import h2l_graphs as G
SEED = "cylinder diameter 5o mm , height 10 mm at x 0 , y 0"
app = open(f"{H}/qdc_app_prompt.txt", encoding="utf-8").read()
rows = [l.rstrip("\n").split("|", 2) for l in open(pf, encoding="utf-8") if l.strip()]
texts = [app.replace(SEED, q) if k == "app" else f"<|turn>user\n{q}<turn|>\n<|turn>model\n" for _, k, q in rows]
ids = [[G.tok.bos_token_id] + list(G.tok(t, add_special_tokens=False)["input_ids"]) for t in texts]
P = min(next((i for i, (a, b) in enumerate(zip(ids[0], x)) if a != b), min(len(ids[0]), len(x))) for x in ids)
P0 = (P // G.C) * G.C; t0 = time.time(); kv0, _ = G.prefill(ids[0][:P0]) if P0 else (None, None)
v = os.environ.get("TL_MLP", "1"); print(f"variant mlp={v}: shared prefix {P0} tokens of ~{len(ids[0])} ({time.time()-t0:.0f}s)", flush=True)
for (n, k, q), x in zip(rows, ids):
    t0 = time.time(); kv = kv0; lg = None
    for st in range(P0, len(x), G.C):
        _, lg, new = G.step(x[st:st + G.C], G.C, kv, st)
        kv = new if kv is None else [torch.cat([a, b], -2) for a, b in zip(kv, new)]
    got = []; nxt = int(lg[0, -1].argmax())
    while len(got) < 90 and nxt not in G.STOP:
        got.append(nxt); _, lg, new = G.step([nxt], 1, kv, len(x) + len(got) - 1)
        kv = [torch.cat([a, b], -2) for a, b in zip(kv, new)]; nxt = int(lg[0, -1].argmax())
    print(f"FLOAT mlp={v}|{n}|{q}|{G.tok.decode(got)!r}|{time.time()-t0:.0f}s", flush=True)

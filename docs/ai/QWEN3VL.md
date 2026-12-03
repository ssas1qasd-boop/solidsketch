# Qwen3-VL-4B-Instruct on the new way: check before coding (owner 2026-12-03, branch `ai-qwen-vl`)

Gemma is dropped. One model, Qwen3-VL-4B-Instruct (reads pictures), on llama.cpp from GenieX 0.12.0's libraries, all
agents decoded together (1 to 50). Everything below was checked in the files themselves (the GenieX AAR's libraries, the
GGUF headers read from Hugging Face). **NOT VERIFIED (phone only): NPU use, speed, memory, image speed, answer quality.**

## 1. The files

| File | Bytes | sha256 | Link |
| --- | --- | --- | --- |
| `Qwen3-VL-4B-Instruct-Q4_0.gguf` (the text model) | 2,375,774,496 | `09965766e92778b591ab9da5209463b843d000449b38d909055b399d8dbd3d76` | https://huggingface.co/unsloth/Qwen3-VL-4B-Instruct-GGUF/resolve/main/Qwen3-VL-4B-Instruct-Q4_0.gguf |
| `mmproj-F16.gguf` (the vision part) | 836,180,640 | `1b9f4e92f0fbda14d7d7b58baed86039b8a980fe503d9d6a9393f25c0028f1fc` | https://huggingface.co/unsloth/Qwen3-VL-4B-Instruct-GGUF/resolve/main/mmproj-F16.gguf |

- The Q4_0 file is the one Qualcomm AI Hub links for **GENIEX_LLAMACPP q4_0** (huggingface.co/qualcomm/Qwen3-VL-4B-Instruct,
  `release_assets.json`, AI Hub release 0.68.0). AI Hub links no mmproj; the same unsloth repo has F16 / BF16 / F32 ones.
  F16 is the one taken (BF16 needs CPU support the Hexagon path may lack; F32 is twice the size).
- From the GGUF header: architecture `qwen3vl`, 36 layers, 32 heads, **8 KV heads**, head size 128, M-RoPE (4 sections),
  3 deepstack layers, chat template inside (ChatML with `<tool_call>` support). mmproj: `clip`, projector `qwen3vl_merger`,
  415 M, 24 layers, patch 16, merge 2, image up to 768 px.
- Licence: **Apache-2.0** (Qwen; the GGUF metadata says so). Qualcomm's model page adds "Usage and Limitations": 16 uses
  that are not allowed (biometrics, law enforcement, employment, education, social scoring, critical infrastructure,
  …); a CAD assistant is none of them. Before any release: OWNER DECISION on Qualcomm's terms (`docs/LICENSES.md`).
- Speed on AI Hub (their numbers, not ours): GENIEX_LLAMACPP q4_0 **21.0 / 21.0 / 22.4 tokens/s at context 512 on the
  "8 Elite Gen 5 For Galaxy"**, and 21.0 / 19.8 / 17.2 on Dragonwing Q-8750 (the 8 Elite's chip family). AI Hub lists **no
  GENIEX_LLAMACPP number for "8 Elite For Galaxy" (sm8750)**; for that phone it lists only GENIEX_QAIRT (21.0 tokens/s at 512,
  16.3 at 4096). At context 4096 the llama.cpp numbers drop to 5.3 to 14.8. So ~21 tokens/s is a hope for one sequence,
  not a promise for the owner's phone.

## 2. llama.cpp in GenieX 0.12.0 (commit 93cf736a): Qwen3-VL and pictures

- `libllama.so` has `llama_model_qwen3vl` (load, tensors, graph): the text model loads.
- `libmtmd.so` (1,558,440 bytes, sha256 `8ca566f3…6d40`) is in the AAR: the vision part, with `mtmd_graph_qwen3vl`,
  `mtmd_image_preprocessor_qwen3vl`, `mtmd_init_from_file`, `mtmd_tokenize`, `mtmd_helper_bitmap_init_from_buf` and
  **`mtmd_helper_eval_chunks(..., seq_id, ...)`**. It needs only libllama and ggml (already in the app). Added to
  `scripts/fetch_geniex.sh`.
- **A picture goes only into the sequence that needs it**: `mtmd_helper_eval_chunks` writes the image's embeddings into one
  `seq_id` (the planner's, or the single agent's), and returns the next position. Qwen3-VL uses M-RoPE: an image takes fewer
  positions than tokens, so each sequence keeps its own position counter from that call. The image runs between two batched
  steps (the scheduler waits one step), so the other agents are not mixed with it. Pictures are made at most 512 px on the
  long side before encoding (about 256 image tokens instead of 576 at 768 px).

## 3. Strict tool calls: a GBNF grammar per sequence

- `libllama.so` has `llama_sampler_init_grammar` (and the lazy variants). Each agent's sequence gets its own sampler chain:
  grammar + greedy. The grammar is the command dictionary's (`docs/ai/COMMANDS.md`): exactly one line, one of the
  dictionary's tool calls (keys in order, numbers only), `{"answer":"..."}` or `{"cannot":"..."}`. Nothing else can come out:
  no "Result:" lines, no fences, no `tool_calls` arrays.
- Arabic: GBNF works on Unicode code points, so `[^"\\]` takes Arabic letters in an answer. A JVM test checks the same
  language as a regex with Arabic answers; the phone shows the real one.
- The planner writes freely (no grammar): its plan JSON is checked by `AiPlan.parse`; a bad plan gets one short line
  and the request runs as one agent.
- Without the grammar (if the sampler cannot be made), the parser still takes Qwen's native
  `<tool_call>{"name":...,"arguments":{...}}</tool_call>`, code fences, `tool_calls` arrays and string arguments.

## 4. Memory for 50 agents with a 4B model

The KV cache of Qwen3-VL-4B is 2 (K, V) x 36 layers x 8 KV heads x 128 x 2 bytes = **144 KiB per token** (f16), about 10
times Gemma 4 E2B's. 50 sequences x 2048 tokens (the old setting) would be 14 GiB: impossible.

New setting:

| | Before (Gemma) | Now (Qwen3-VL-4B) |
| --- | --- | --- |
| Agents' cache | 52 sequences x 2048, each its own part | **one shared cache of 16,384 tokens (2.25 GiB)**, `kv_unified` |
| System prompt | written into every sequence | **computed once** (sequence 0) and copied to each agent with `llama_memory_seq_cp` (shared cells, no extra memory) |
| Per agent | 2048 | (16,384 - the prompt, about 1,300) / N: **about 300 tokens at 50 agents**, 1,900 at 8, 5,000 at 3 |
| Planner | 8,192 | **4,096** (0.56 GiB), its own context; a picture takes about 256 of them |

An agent that reaches its share stops with a cross and "out of room for this many agents" (fewer agents give more room).
With the planner writing each agent's calls (up to 8 agents) and the app running dictionary commands directly, 300 tokens
cover a task, two or three calls and the answer. Total: model 2.21 GiB + mmproj 0.78 GiB + caches 2.81 GiB + compute
about 0.5 GiB = **about 6.3 GiB**. Quantized (q8_0) caches would halve the cache, but the Hexagon backend may not run
attention on them; that stays a phone test (benchmark) before any change.

## 5. APK size

Model 2,375,774,496 + mmproj 836,180,640 = 3,211,955,136 bytes (2.99 GiB) + the app and libraries (about 57 MB) =
**about 3.27 GB: under 4 GB.** Packed as before (parts of at most 1 GiB, stored uncompressed, joined and sha256-checked
on the first start). The CI / emulator APK packs nothing and reads both files from Download.

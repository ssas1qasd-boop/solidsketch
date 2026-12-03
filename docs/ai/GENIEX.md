# AI engine: GenieX / llama.cpp, many agents on one model (owner 2026-12-03, branch `ai-geniex`)

## Checks before coding (done 2026-12-03, from the sources; NOT run on the phone)

1. **Hexagon NPU on Snapdragon 8 Elite (sm8750): yes, in the sources.** GenieX's `llama_cpp` runtime is upstream
   llama.cpp with the GGML Hexagon backend (`ggml/src/ggml-hexagon`, by Qualcomm). The 8 Elite is Hexagon **v79**; the
   GenieX AAR 0.12.0 ships `libggml-hexagon.so` + `libggml-htp-v79.so` (and v73/v75/v81/v85). llama.cpp's own
   `docs/backend/snapdragon/README.md` shows `Hexagon Arch version v79` runs on Android (llama-bench, Llama 3.2 1B Q4_0:
   tg 51.5 tokens/s on HTP). The backend is marked "experimental" there. Ops the NPU does not have fall back to the CPU
   inside the same graph. **NOT VERIFIED on the owner's phone**: the benchmark screen shows which device ran.
2. **Parallel sequences: GenieX hides them.** `geniex.h` has `n_seq_max` in the model config, but `geniex_llm_generate`
   takes one prompt per handle and the `llama_cpp` plugin always decodes `seq_id = 0` (`sdk/plugins/llama_cpp/src/llm.cpp`).
   Two handles = two model copies. So, per the owner's rule, the app uses **llama.cpp's C API directly** (MIT): one
   `llama_context` with `n_seq_max = agents`, one `llama_batch` per step holding one token of every active sequence
   (`seq_id` = agent), `llama_memory_seq_rm` when an agent ends. It uses **GenieX's own built libraries** (the llama.cpp
   commit GenieX 0.12.0 pins, `93cf736a`, the one with Gemma 4 support), so no Hexagon SDK is needed to build.
   GenieX's C API itself is not used (it would be one sequence at a time).
3. **Model:** `google/gemma-4-E2B-it-qat-q4_0-gguf`, file `gemma-4-E2B_q4_0-it.gguf`, 3,349,516,256 bytes,
   sha256 `fa401b55b07ee70a54c6dae3903c783a6e65064312529ea57175cb5f8dec6634`, public (not gated), Apache-2.0 (model card).
   Why this one: Q4_0 is the type the Hexagon matmul kernels run (K-quants mostly fall back to the CPU); Google's QAT
   (quantisation-aware training) keeps quality closer to the full model than a plain Q4_0 (ggml-org's Q4_0 is 2.84 GB
   but not QAT). Tool calling: the card lists native function calling; the app keeps its own one-line JSON protocol (works
   with any model) and applies Gemma 4's chat template from the GGUF (`llama_chat_apply_template`). Arabic: the card
   lists 35+ languages supported out of the box, 140+ pre-trained. **Plan quality in Arabic: NOT VERIFIED (phone).**

## What is used from the GenieX AAR 0.12.0 (sha256 a758c08c…)

`libllama.so libggml.so libggml-base.so libggml-cpu.so libggml-opencl.so libggml-hexagon.so libggml-htp-v79.so
libggml-htp-v81.so` (sizes and sha256 in `scripts/fetch_geniex.sh`). Not used: `libgeniex*.so`, all `libQnn*.so`
(those belong to GenieX's other runtime, `qairt`), `libPlatformValidatorShared.so`, `libhta_*`, `libmtmd.so`.
The phone side needs `libcdsprpc.so` and `libOpenCL.so` from /vendor: declared with `<uses-native-library>` (debug
manifest), as the AAR does. `libggml-hexagon.so` loads `libggml-htp-v79.so` on the DSP through `ADSP_LIBRARY_PATH`
= the app's nativeLibraryDir (legacy packaging, debug only, as before).

## Design

- Process `:ai` (as before, a native abort cannot take the editor down). One model load, one `llama_context`,
  `n_seq_max = 50`, `kv_unified = false`, context per sequence 4096 tokens.
- One decode thread: every step it takes the next token (or prompt chunk) of each active sequence, decodes them in one
  batch, samples each sequence's own token. Agents join and leave between steps.
- Each agent keeps its own conversation in its own sequence (the KV cache keeps it; a new turn only adds its tokens).
- Geometry: a CPU thread pool (size = cores) with a queue; overlapping targets still wait in plan order.
- The number of agents comes only from the user's message (`AiCount`), up to 50.

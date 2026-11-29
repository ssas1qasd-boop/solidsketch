# SolidSketch Developer mode: on-phone AI model and training plan

Nov 29, 2026

A model on the phone's NPU writes new Sky tools in C++ from a spoken or typed description, after it is trained on about 5,000 tested examples. This plan is separate from the Sky mode plan (M10) and starts once Sky's deformers and slicer exist.

## Goal and decisions

In Developer mode the owner describes a new Sky tool in words. A model on the phone's NPU writes it in C++ against `skycore`. GitHub Actions builds and tests it as a `.so` plugin, and the developer build loads it.

- **Real C++, built off the phone.** Android cannot compile C++ on the phone, so the build runs in GitHub Actions with the app's own NDK and settings. A tool takes minutes, not seconds. D5 then tests compiling on the phone itself, offline and in seconds.
- **Developer build only.** Google Play forbids loading `.so` files from outside the store, so plugins load only in the build the owner installs himself. A tool that proves itself goes into the app in the next normal release.
- **One model on the phone.** Qwen3.8-9B does both the chat and the code, so only one model sits in the 12 GB of RAM.
- **Hard tools go to Claude.** Tools that need slicing or body-to-body contact, or that the phone model fails after 5 attempts, are passed to Claude automatically.
- **The tool API comes from Sky.** The plugin calls the same `skycore` engines as the built-in Sky tools (axis and frame, deformers, slicer, Manifold booleans). This plan starts after Sky K4, when those engines exist.
- **Every new tool is a history step.** Using a plugin tool is recorded in SolidSketch's history with undo and redo, like any Sky tool.

## Model choice

The phone model is Qwen3.8-9B (empero-ai, Apache-2.0): a community distillation of Qwen 3.8 into the Qwen3.5-9B architecture. Q4_K_M is 5.78 GB. It runs on the owner's phone (Snapdragon 8 Elite Gen 5, SM8850, 12 GB RAM).

| Candidate | Q4 size | On a 12 GB phone | Notes |
| --- | --- | --- | --- |
| **Qwen3.8-9B (chosen)** | 5.78 GB | Fits, loaded only while writing a tool | MMLU about 0.55 to 0.75 over base; 63% (Q4_K_M) to 70% (Q5_K_M) on an independent 60-task Python test |
| Qwen3.5-9B | about 5.6 to 6.2 GB | Fits | Official Qwen, published scores; the fallback if Qwen3.8-9B disappoints |
| Qwen3.5-4B / 4B Agentic Coder | about 3 GB | Fits easily | Lighter, weaker; the Coder fine-tune publishes no scores |
| gpt-oss-20B | 11.5 GB even at Q2_K | Does not fit | Already 4-bit from OpenAI, so it barely shrinks |

Two ways to run it on the NPU:

1. **Qualcomm AI Hub bundle for SM8850.** 100% NPU through GenieX. Needs AI Hub to accept the fine-tuned model.
2. **GGUF through GenieX (llama.cpp).** Uses the NPU by default, but some operations may fall back to the CPU.

Avoid models sold as distilled from Claude (for example the "Qwythos" builds).

## Milestones

Five milestones, one at a time. D1 decides whether training is worth it; D4 decides whether the model ships; D5 moves the compiler onto the phone.

1. **D1 Baseline test (before any training).** A fixed `skycore` tool API and template, plus three example tools (Twist, Neck, Taper). The untrained model writes 10 tools (4 easy, 4 medium, 2 hard), with up to 5 attempts each and compiler and test errors fed back. Result: tools passed and attempts used. This is the number training must beat.
2. **D2 Dataset.** The generator and Qwen3.8 on the PC produce 5,000 kept examples plus 300 set aside for testing (see Dataset).
3. **D3 Training.** QLoRA on the owner's RTX 3060 12 GB, then merge, export Q4_K_M GGUF and compile for SM8850 (see Training steps).
4. **D4 Gate and integration.** On the 300 set-aside examples, the trained model passes at least 80% of easy and medium tools within 5 attempts and clearly beats D1. Pass: it goes into Developer mode. Fail: add data up to 10,000 and train again. Fail again: the phone model keeps chat and small edits, and code goes to Claude.

**D5 On-phone compile (after D4, developer build only).** The compiler moves from GitHub Actions to the phone. clang from LLVM (Apache-2.0 with LLVM exception) ships inside the developer APK, packaged as a `lib*.so` in the native library folder, the place Android allows programs to run from. It compiles the tool against the `skycore` headers into a `.so`, which the app marks read-only and loads. Benefits: no internet, seconds instead of minutes. Decided: the full clang toolchain ships inside the APK, not trimmed and not downloaded later. Estimated sizes: APK download about 140 to 180 MB (today's app about 60 MB plus clang compressed, about 80 to 120 MB); on the phone about 350 to 430 MB, because Android must unpack the compiler (about 200 to 250 MB) to run it. The Qwen3.8-9B model (about 5.8 GB) is downloaded separately. The real numbers are measured when the build is made. Google Play does not allow this, so proven tools still reach users in normal releases. Done when: a D4-passing tool compiles and loads on the owner's phone, with compile time measured. Until D5 passes, GitHub Actions stays the build path.

Calling existing tools is a separate, easier path that needs none of this: the assistant (Gemma 4B) runs Sky's existing commands with values (tool calling), offline and in the normal Play build. Only a tool that does not exist yet needs new code and a compile.

## Dataset

About 5,000 tested examples are enough, not 200,000: the task is narrow and the compiler and tests check every example. Text-to-CadQuery used about 170,000 examples to teach a whole CAD language; ProCAD-coder improved Qwen2.5-7B with 1,600 curated ones.

- **Generator (written once by Claude Code).** It combines building blocks: about 15 motions (twist, wave, bulge, tilt, taper and so on), about 10 ways to spread a motion along the axis, about 8 finger gestures, value ranges, and pairs of motions. For each combination it writes the correct C++ tool and a plain description.
- **Request wording (Qwen3.8 on the PC).** Each description is rewritten as a natural request in Egyptian Arabic or English.
- **Repair examples (automatic).** A correct tool is broken on purpose (a missing bracket, a wrong type, a flipped sign) and compiled. The broken code, the error and the correct code are kept.
- **Medium tools (Qwen3.8 on the PC).** It writes the tools the generator cannot; only those that pass are kept.
- **Filter.** Every kept example compiles with the app's NDK and passes the tests: watertight result, a time limit, no crash, the expected shape on the test bodies. Stop at 5,000 kept. 300 more are set aside and never trained on.

| Kind of example | Share | Count (of 5,000) | What it teaches |
| --- | --- | --- | --- |
| New tool from a description | 60% | 3,000 | Write a working tool from words (easy and medium) |
| Repair | 25% | 1,250 | Read a compiler or test error and fix the code |
| Edit an existing tool | 15% | 750 | Change a value, gesture or behaviour of a tool |

## Training steps

Training runs on the owner's PC (RTX 3060 12 GB, 32 GB RAM, Windows 10). Claude Code writes the scripts (`train.py`, `eval.py`, `export.sh`) and the owner runs them.

1. **Set up the PC once.** WSL2 with Ubuntu; an NVIDIA driver with CUDA for WSL; Python, PyTorch and Unsloth. About 60 GB free disk: base model about 18 GB, plus checkpoints and exports.
2. **Prepare the data.** The generator writes `train.jsonl` (5,000 lines) and `eval.jsonl` (300 lines, never trained on). Each line is a chat with three parts: the instructions (rules and the `skycore` API summary), the request (or, for repairs, the broken code and the error), and the answer (the correct code).
3. **Load the base model.** `empero-ai/Qwen3.8-9B` in BF16. Unsloth loads it in 4-bit so that it fits in 12 GB of video memory.
4. **Train with QLoRA.** Only small added LoRA layers learn; the base model stays unchanged. Starting settings: rank 16, alpha 32, all linear layers; up to 4,096 tokens per example; batch 1 with 16-step gradient accumulation; learning rate 2e-4; 2 passes over the data; loss on the answer only; gradient checkpointing; a checkpoint saved regularly so a power cut loses little. Estimated time: about 10 million tokens per pass, 6 to 10 hours in total; the first hour gives the real rate.
5. **Test on the 300 set-aside examples.** The trained model writes each tool with up to 5 attempts. Each result is compiled and tested (watertight, time limit, no crash, expected shape) and compared with the untrained model from D1. Pass mark: at least 80% of easy and medium tools.
6. **Export for the phone.** Merge the LoRA layers into the base model, convert to GGUF with llama.cpp, quantize to Q4_K_M (about 5.8 GB), and run part of the 300 again to check that compression lost nothing.
7. **Run on the phone.** (a) GGUF through GenieX on the NPU: works, but not always 100% NPU. (b) Compile in Qualcomm AI Hub for SM8850: 100% NPU, if AI Hub accepts the fine-tuned model. Measure speed and heat on the phone.
8. **If it falls short.** Find where it fails (repairs, gestures, some motion), have the generator add examples there, and train again from the base model, not on top of the last run. At 10,000 examples with no pass, the phone model keeps chat and small edits, and code goes to Claude.

## Open items and risks

The main unknown is whether a 9B model writes correct geometry C++ at all; D1 answers that before any training money or time is spent.

| Risk | Effect | Fallback |
| --- | --- | --- |
| Qwen3.8-9B was tested on Python only, never C++ | Low pass rate on tools | D1 measures it; switch to official Qwen3.5-9B or send code to Claude |
| 12 GB of RAM shared with SolidSketch | Out-of-memory on large bodies | Load the model only while writing a tool, unload after |
| Model heat and battery on the phone | Throttling, slow answers | Measure in step 7; keep tools short |

Open items:

- [ ] Confirm that Qualcomm AI Hub compiles a fine-tuned Qwen3.5-architecture 9B for SM8850 with a context of at least 8,000 tokens; otherwise use GGUF through GenieX.
- [ ] Confirm that QLoRA on a 9B fits in 12 GB of video memory at 4,096 tokens; otherwise use 2,048-token examples or rent a cloud GPU for training.
- [ ] Confirm Unsloth support for this Qwen3.5-architecture model under WSL.
- [x] Who writes the examples: Claude Code writes the generator program; the examples come from the generator, request wording from Qwen3.8 on the PC, and the compiler and tests filter everything.

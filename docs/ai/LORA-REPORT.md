# Stage 5 workers: the two setups compared, and how LoRA works

Agent 1, 2026-12-07. All measured numbers come from the GitHub runner's x86 CPU (agent 4's runs 47735561036, 47749519029, 47759781376, 47764483667) with **untrained** models. Nothing here has been measured on the S25 Ultra yet. Estimates are marked "est.".

## 1. The two setups (owner's decision, PIPELINE 72892ca8)

- **A.** The main model **Gemma 4 E2B** (coordinator, on the NPU) **+ 4 Gemma 3 1B models**, one per worker role (planner, worker, judge, retry). Each 1B is trained for its role.
- **B.** The main model **Gemma 4 E2B alone + 4 role LoRA adapters**, swapped per task. E2B does the worker roles itself.

## 2. Comparison

| | A: E2B + 4 × 1B | B: E2B + 4 LoRAs |
|---|---|---|
| Models on the phone | 1 coordinator + 4 worker models | 1 model (+4 adapters of a few MB) |
| Extra disk | 4 × 557 MB = 2.2 GB (int4 LiteRT) | 4 × ~10-20 MB adapters (est.) |
| Extra RAM next to the ~5 GB coordinator | 4 × 0.5 GB (LiteRT int4) to 4 × 1.2 GB (llama.cpp) = **2-4.8 GB** | **B2:** ~0 (same model on the NPU). **B1:** a second E2B on CPU/GPU, ~3 GB (est.) |
| Real parallelism of the 4 workers | small: 4 engines gave ×1.06-1.11 on CPU; on the NPU they queue (one graph at a time) | none (one model, one task at a time), the same in practice |
| Worker speed | 1B: 7 s/task free text on runner CPU; on the NPU much faster (not measured) | **B2:** NPU speed of E2B. **B1:** E2B on phone CPU/GPU, slower than 1B (not measured) |
| Expected quality | 1B is small: untrained 0/50 without the grammar; needs the training | E2B is larger and already knows our tools (stages 1-4), so it should learn the roles more easily (expectation, not measured) |
| Runtime on the phone | Works with today's tools: each trained 1B is merged and exported like any model (LiteRT, even its sm8750 NPU build) | LiteRT-LM has **no LoRA**. **B1:** llama.cpp (MIT) with a second E2B copy. **B2:** Qualcomm QAIRT/Genie "LoRA v3" on the NPU: our own context binaries, leaving LiteRT-LM for this model; Qualcomm's example is Llama 3.2 3B, not Gemma 4 |
| Engineering effort | low-medium | B1 medium, **B2 high** |
| GPU training | 4 adapters on 1B: ~2.3-3.3 GPU h on one T4 | 4 adapters on E2B: ~6-9 GPU h on 2 × T4 |

## 3. Which is more efficient

- **Most efficient on paper: B, done as B2** (one E2B on the NPU with adapters swapped). It uses one set of weights, adds only megabytes, runs at NPU speed and uses the stronger model. Its cost is engineering risk: LoRA on the NPU for Gemma 4 E2B is unproven, and it means leaving LiteRT-LM for that model.
- **B1 is the least efficient:** a second E2B in RAM (est. +3 GB) on the slower CPU/GPU.
- **A works today with known tools, but "4 copies" is wasteful:** 4 copies cost 2-4.8 GB extra RAM for about 10 % more speed, because the workers queue anyway. The same trained 1B adapters can run as **1 copy of 1B + 4 swapped adapters** (llama.cpp: 1.23 GB RAM, switch cost +4 %). That gives the same quality as 4 copies at about a quarter of the memory.

**Recommendation:**
1. Train both sets of adapters (1B for A, E2B for B), as planned.
2. Measure quality on the frozen worker set (200) and team set (120).
3. Measure speed and RAM on the emulator, then on the phone.
4. In parallel, check whether QAIRT LoRA v3 works for Gemma 4 E2B. If it does, and B's quality is at least A's, **B2 wins**. If not, **A wins**, and it should run as 1 copy of 1B + 4 adapters, not 4 copies.

## 4. LoRA explained precisely

**The idea.** A model layer is a big matrix **W** (for example 1152 × 1152 in Gemma 3 1B, about 1.33 million numbers). Full fine-tuning changes all of W. LoRA keeps W **frozen** and learns a small correction made of two thin matrices:

  **W' = W + (α / r) · B · A**

- **A** has r rows and k columns, **B** has d rows and r columns, and **r** is the "rank": we use **r = 16**. α is a scale factor.
- For a 1152 × 1152 layer, the correction has 16 × (1152 + 1152) = **36,864 numbers, about 2.8 % of the layer**.
- We put this correction on every attention projection (q, k, v, o) and every MLP projection (gate, up, down).
- **Result:** the whole adapter for Gemma 3 1B is **5.7 MB** (measured), against a 1,019 MB base.

**Training (Kaggle).**
- The base weights don't change; only A and B learn.
- Settings: learning rate 1e-4, 2 epochs, max length 4,608 tokens, fp16 on the T4.
- The loss counts **only the assistant's correct turns**. A wrong claim inside a training conversation (for example "Made ..." before the tool ran) has weight 0, so the model doesn't learn it.
- Each role (planner, worker, judge, retry) gets its own adapter, trained only on that role's examples, with the leak gate at 0 overlaps against every test set.

**Using it on the phone: two ways, and they are exactly A and B.**
1. **Merge:** compute W' = W + B·A once and save it as a normal model. There is no extra cost per request, but each role becomes a full copy of the model (setup A).
2. **Swap:** keep W once and compute x·W + (x·A)·B at run time. The extra work is tiny (+4 % measured on 1B), and switching roles only changes which A and B are used, in milliseconds (setup B, or 1 copy of 1B + adapters).

The same trained adapters work both ways, so quality is the same. What differs is memory and runtime support.

**Limits.**
- LiteRT-LM (our current runtime) can't swap adapters.
- llama.cpp can, on the CPU or the Adreno GPU.
- Qualcomm's QAIRT/Genie can on the NPU, with custom builds.
- An adapter only fits the exact base it was trained on: a 1B adapter can't be used on E2B.

## 5. Not verified

- All phone numbers: NPU speed of 1B and E2B, and RAM next to the coordinator.
- QAIRT LoRA v3 on Gemma 4 E2B.
- Gemma 4 E2B GGUF speed and RAM, and converting its adapters to GGUF.
- Trained quality of either setup.
- Whether the E2B adapters fit on 2 × T4.

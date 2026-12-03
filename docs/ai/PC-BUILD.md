# Build the debug APK with the AI model inside (owner's PC, Windows, Git Bash, `C:\solidsketch-new`)

Owner 2026-12-03, branch `ai-geniex`. The engine is llama.cpp with the Hexagon backend, from Qualcomm AI Hub GenieX 0.12.0
(see `docs/ai/GENIEX.md`). Paste the commands in **Git Bash**, one block at a time, in this order.
Free disk needed on the PC: about 14 GB (model download 3.35 GB + packed parts 3.35 GB + Gradle's copies and the APK).
Free space needed on the phone: about 7 GB (the APK 3.4 GB + the model unpacked on the first start 3.35 GB).

## 0. Get the branch

```bash
cd /c/solidsketch-new
```

```bash
git fetch origin ai-geniex && git checkout ai-geniex && git pull origin ai-geniex
```

## 1. Delete the old LiteRT-LM setup

The packed `.litertlm` parts, the old Qualcomm NPU (QNN / LiteRT) libraries and their folder:

```bash
rm -rf ./app/src/debug/assets/model ./app/src/debug/assets/npu
```

```bash
rm -f app/src/debug/jniLibs/arm64-v8a/libQnn*.so app/src/debug/jniLibs/arm64-v8a/libLiteRt*.so app/src/debug/jniLibs/arm64-v8a/liblitertlm*.so app/src/debug/jniLibs/arm64-v8a/libGemmaModelConstraintProvider.so app/src/debug/jniLibs/arm64-v8a/.done
```

Optional (frees 3 GB; the app no longer reads it):

```bash
rm -f "$USERPROFILE/Downloads/gemma-4-E2B-it_qualcomm_sm8750.litertlm"
```

## 2. Download the GenieX libraries and the model

`scripts/fetch_geniex.sh` downloads the GenieX 0.12.0 AAR from Maven Central (92 MB, sha256 checked), takes out the 8
llama.cpp / ggml libraries (each size + sha256 checked) into `app/src/debug/jniLibs/arm64-v8a/` and writes `.done` last.
`--model` also downloads `gemma-4-E2B_q4_0-it.gguf` (3,349,516,256 bytes, sha256 `fa401b55…6634`, from
huggingface.co/google/gemma-4-E2B-it-qat-q4_0-gguf, public) into `third_party/models/`. Downloads go to `.part` first
and resume if cut; the script is safe to run again (it skips what is done).

```bash
bash scripts/fetch_geniex.sh --model
```

Last line: `OK: model in third_party/models/gemma-4-E2B_q4_0-it.gguf`.

## 3. Pack the model into the APK

Splits the GGUF into 4 parts of at most 1 GiB (`part000.gguf` … `part003.gguf`, stored uncompressed: `noCompress 'gguf'`)
plus `manifest.tsv` (sizes and sha256) in `app/src/debug/assets/model/`. The app joins them into its files folder on the
first start and checks every part and the whole file with sha256 (a progress line shows in the chat).

```bash
bash scripts/pack_model.sh
```

Last line: `OK: app/src/debug/assets/model (4 parts)`.

## 4. Check before building

Fails if any old `.litertlm` part or QNN / LiteRT library is still there, if a GenieX library is missing, or if the packed
parts do not add up.

```bash
bash scripts/check_before_build.sh
```

Last line: `OK: ready to build`.

## 5. Build

```bash
bash scripts/gradlew.sh assembleDebug > logs/geniex-assembleDebug.log 2>&1; tail -3 logs/geniex-assembleDebug.log
```

```bash
mkdir -p dist && cp app/build/outputs/apk/debug/solidsketch_v27-debug.apk dist/solidsketch-geniex-$(date +%F).apk && ls -l dist/solidsketch-geniex-*.apk
```

**Expected APK size: about 3.41 GB** (3,349,516,256 bytes of model + about 56 MB app and libraries; the CI APK without
the model is 55.7 MB). It must stay under 4 GB.

## 6. On the phone

Copy the APK, install it, open the editor, open the chat (robot button). First start: "Unpacking the model from the APK…
N %", then "Loading the model (llama.cpp)…", then "Model ready · Gemma 4 E2B · llama.cpp on HTP0" (on the NPU) or
"… on CPU" (the Hexagon backend did not start: ⋮ > the chat's Model line > Diagnostics shows why).
Then ⋮ > Developer > **Agents benchmark** > Start, and send me a screenshot of the table.

## The emulator APK (CI)

The GitHub Actions APK has no model packed (`check_before_build.sh --no-model`); on a phone it reads
`/sdcard/Download/gemma-4-E2B_q4_0-it.gguf` (needs "All files access"). The x86 emulator cannot run the engine, so it uses
the scripted TEST model.

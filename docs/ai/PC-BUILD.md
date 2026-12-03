# Build the debug APK with Qwen3-VL-4B inside (owner's PC, Windows, Git Bash, `C:\solidsketch-new`)

Owner 2026-12-03, branch `ai-qwen-vl`. The engine is llama.cpp with the Hexagon backend, from Qualcomm AI Hub GenieX 0.12.0
(`docs/ai/GENIEX.md`); the model is Qwen3-VL-4B-Instruct Q4_0 + its vision part (mmproj F16), `docs/ai/QWEN3VL.md`.
Paste the commands in **Git Bash**, one block at a time, in this order.
Free disk needed on the PC: about 14 GB (downloads 3.2 GB + packed parts 3.2 GB + Gradle's copies and the APK).
Free space needed on the phone: about 7 GB (the APK 3.27 GB + the two files unpacked on the first start 3.2 GB).

## 0. Get the branch

```bash
cd /c/solidsketch-new
```

```bash
git fetch origin ai-qwen-vl && git checkout ai-qwen-vl && git pull origin ai-qwen-vl
```

## 1. Delete the Gemma GGUF and its parts

The packed Gemma parts (`app/src/debug/assets/model/`, 4 parts), the downloaded Gemma GGUF and its marker:

```bash
rm -rf ./app/src/debug/assets/model ./app/src/debug/assets/model.tmp ./app/src/debug/assets/npu
```

```bash
rm -f third_party/models/gemma-4-E2B_q4_0-it.gguf third_party/models/gemma-4-E2B_q4_0-it.gguf.done "$USERPROFILE/Downloads/gemma-4-E2B_q4_0-it.gguf"
```

The GenieX libraries stay; step 2 adds `libmtmd.so` (pictures) to them.

## 2. Download libmtmd and the Qwen files

`scripts/fetch_geniex.sh` checks the 9 GenieX libraries (it adds `libmtmd.so`, 1,558,440 bytes, sha256 `8ca566f3…6d40`,
from the same AAR). `--model` downloads into `third_party/models/`, from huggingface.co/unsloth/Qwen3-VL-4B-Instruct-GGUF
(public, Apache-2.0):

| File | Bytes | sha256 |
| --- | --- | --- |
| `Qwen3-VL-4B-Instruct-Q4_0.gguf` | 2,375,774,496 | `09965766…3d76` |
| `mmproj-F16.gguf` | 836,180,640 | `1b9f4e92…f1fc` |

Downloads go to `.part` first and resume if cut; safe to run again.

```bash
bash scripts/fetch_geniex.sh --model
```

Last lines: `OK: third_party/models/Qwen3-VL-4B-Instruct-Q4_0.gguf` and `OK: third_party/models/mmproj-F16.gguf`.

## 3. Pack both into the APK

The model becomes 3 parts of at most 1 GiB in `app/src/debug/assets/model/`, the mmproj 1 part in
`app/src/debug/assets/mmproj/` (`partNNN.gguf`, stored uncompressed, + `manifest.tsv` with sizes and sha256). The app joins
them on the first start and checks the sha256 (a progress line shows in the chat).

```bash
bash scripts/pack_model.sh
```

Last lines: `OK: app/src/debug/assets/model (3 parts)` and `OK: app/src/debug/assets/mmproj (1 parts)`.

## 4. Check before building

Fails if a Gemma part is still there, a GenieX library (or libmtmd) is missing, or the parts do not add up.

```bash
bash scripts/check_before_build.sh
```

Last line: `OK: ready to build`.

## 5. Build (2 workers, 10 GB for Gradle)

```bash
bash scripts/gradlew.sh assembleDebug --max-workers=2 -Dorg.gradle.jvmargs=-Xmx10g > logs/qwen-assembleDebug.log 2>&1; tail -3 logs/qwen-assembleDebug.log
```

```bash
mkdir -p dist && cp app/build/outputs/apk/debug/solidsketch_v27-debug.apk dist/solidsketch-qwen-$(date +%F).apk && ls -l dist/solidsketch-qwen-*.apk
```

**Expected APK size: about 3.27 GB** (3,211,955,136 bytes of model + mmproj, + about 57 MB app and libraries). Under 4 GB.

## 6. On the phone

Copy the APK, install it, open the editor, open the chat (robot button). First start: "Unpacking the model from the APK…
N %", then "Loading the model (llama.cpp)…", then **"Model ready · Qwen3-VL-4B · llama.cpp on HTP0"** (the NPU) or
"… on CPU" (the Hexagon backend did not start: the Model line > Diagnostics shows why). "· text only" means the vision
part did not load (Diagnostics says why).
Then ⋮ > Developer > **Agents benchmark** > Start, and send me a screenshot of the table; ⋮ > Developer > **Share AI log**
after any wrong answer.

## The emulator APK (CI)

The GitHub Actions APK has no model packed (`check_before_build.sh --no-model`); on a phone it reads
`/sdcard/Download/Qwen3-VL-4B-Instruct-Q4_0.gguf` and `/sdcard/Download/mmproj-F16.gguf` (needs "All files access"). The
x86 emulator cannot run the engine, so it uses the scripted TEST model.

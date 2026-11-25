# Building the debug APK with the AI model inside (Windows PC)

AI-0d (owner 2026-11-26). The cloud build machine cannot hold the 3 GB model, so the APK with the model is built on the PC.
The model goes only into **debug** APKs (`app/src/debug/assets/model/`, git-ignored); release builds never contain it
(`scripts/verify_release_no_bypass.sh` checks this).

## What you need
- The project (`git pull` on branch `ai-npu`), Git Bash, JDK 17 (see CLAUDE.md "My machine").
- The model `gemma-4-E2B-it_qualcomm_sm8750.litertlm` (3,016,294,400 bytes, sha256 `41dd675f…cebd4e`,
  Hugging Face litert-community/gemma-4-E2B-it-litert-lm, commit 6b78abd0) in `%USERPROFILE%\Downloads`.
- About 10 GB free on the PC (model copy in the assets, Gradle's merged assets, the APK).
- On the phone: about 6.5 GB free (the 3.1 GB APK + the 3 GB unpacked model).

## Steps
1. Qualcomm libraries (once; Git Bash, from the project folder):
   `bash scripts/fetch_qnn_libs.sh`
   It prints `OK: default set = Maven Dispatch 2.4.0 + QAIRT 2.52.0 (System API 1.16.0) ...`.
2. Pack the model (PowerShell, from the project folder):
   `powershell -ExecutionPolicy Bypass -File scripts\pack_model.ps1`
   It checks the size and sha256, then writes `app\src\debug\assets\model\part000..002.litertlm` (1 GiB each, the last one
   smaller) and `manifest.tsv`. Another model path: `-Model D:\path\file.litertlm`.
3. Build (Git Bash): `bash scripts/gradlew.sh assembleDebug > logs/ai-model-assembleDebug.log 2>&1`
   APK: `app/build/outputs/apk/debug/solidsketch_v27-debug.apk` (about 3.1 GB). Copy it to `dist/solidsketch-ai-model-<date>.apk`.
4. Check that the model is stored, not compressed:
   `unzip -v dist/solidsketch-ai-model-<date>.apk | grep assets/model` shows `Stored` for each part.
5. Install on the phone (copy the APK, open it). First start of the AI panel: "Unpacking the model from the APK (first start
   only)… N %", then "Loading the model on the NPU…", then "Model ready (NPU)". Diagnostics' first line:
   `model: in the APK (3 parts), unpacked to …/files/model/…, sha256 41dd675fbe73… checked`.
   No file-access permission is needed when the model is in the APK.

## Without the model
Delete `app\src\debug\assets\model\` and build again: the APK is about 117 MB and reads the model from Download as before.

## If something fails
- `PROBLEM: sha256 …` from the pack script: the model file is not the right one; download it again.
- "Not enough free space to unpack the model" on the phone: free about 3.2 GB and open the AI panel again.
- "Model part partNNN: sha256 …": the APK is damaged; copy it again.

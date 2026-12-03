# PC build: branch ai-agents-skills, Gemma model inside the debug APK (Windows, Git Bash)

The model parts go inside the APK the same way as before (`app/src/debug/assets/model/`, git-ignored, debug only;
see `docs/BUILD-ON-PC.md` for the model file and its sha256).

## 1. Get the branch
```bash
git fetch origin ai-agents-skills
```
```bash
git checkout ai-agents-skills
```
```bash
git pull origin ai-agents-skills
```

## 2. Checks (each must print OK)
```bash
bash scripts/verify_state.sh
```
```bash
python scripts/ai_skills_check.py
```
Once only, if `app/src/debug/assets/model/.done` is missing (Qualcomm libraries + model parts):
```bash
bash scripts/fetch_qnn_libs.sh
```
```bash
powershell -ExecutionPolicy Bypass -File scripts\pack_model.ps1
```

## 3. Build
```bash
bash scripts/gradlew.sh assembleDebug --max-workers=2 -Dorg.gradle.jvmargs=-Xmx10g > logs/ai-skills-assembleDebug.log 2>&1
```
The last line of the log must be `BUILD SUCCESSFUL`. Then the release check (it reads the built APKs, so it runs after
the build; it needs `assembleRelease` too):
```bash
bash scripts/gradlew.sh assembleRelease --max-workers=2 -Dorg.gradle.jvmargs=-Xmx10g > logs/ai-skills-assembleRelease.log 2>&1
```
```bash
bash scripts/verify_release_no_bypass.sh
```

## 4. Where the APK is
`app/build/outputs/apk/debug/solidsketch_v27-debug.apk` (about 3.1 GB with the model). Copy it to
`dist/solidsketch-ai-skills-<date>.apk`, then check that the parts are stored:
```bash
unzip -v app/build/outputs/apk/debug/solidsketch_v27-debug.apk | grep assets/model
```
Each `part00N.litertlm` line shows `Stored`.

## 5. On the phone (NOT VERIFIED: only your phone can show these)
- AI panel: "Model ready (NPU)". The log line `model context: N tokens` shows the real context.
- ⋮ > AI skills…: five skills, each with an on/off switch, Open, Export and Delete (built-ins can only be switched off).
- Chat > + > PDF: attach `tests/ai/bolt/Bolt_M12_drawing.pdf`, send "Model the part in the attached drawing."
  Expected: 2 bodies. Bolt: 21.94 x 19 x 88, z −8..80, about 10789.5 mm³. Nut: z 40..47, about 1464.6 mm³.
- The 3 passing runs used the CPU build of the same model on the PC and on the emulator. The NPU build may answer
  a little differently.

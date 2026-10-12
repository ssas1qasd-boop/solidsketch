# Progress

## Current milestone
**Milestone 0 done (2026-10-12).** Waiting for the owner's go-ahead before milestone 1 (NDK + CMake + JNI hello world).

## What works (and how it was verified)
- `app/src/main/assets/index.html` is now the gated web build: byte-identical to `reference/solidsketch_v25.html`
  (15,268,239 bytes, sha256 d4f4b08a…a62a). Verified with `cmp`/`sha256sum`, and inside the APK with `unzip -lv`
  (stored uncompressed, 15,268,239 bytes).
- Debug build succeeds: `bash scripts/gradlew.sh assembleDebug` → `app/build/outputs/apk/debug/solidsketch_v25-debug.apk`
  (16.5 MB), copied to `dist/solidsketch-m0-2026-10-12.apk`. Log: `logs/m0-assembleDebug.log`.
- Lemon Squeezy API sends `access-control-allow-origin: *`, so the gate's `fetch` works from the WebView origin
  `https://appassets.androidplatform.net` (checked with curl and a dummy key; reply `license_key not found.`).
- Buy links (`target=_blank`) go through `shouldOverrideUrlLoading` in MainActivity and open in the phone browser.
- `scripts/verify_state.sh` prints OK.
- Not verified on a phone yet (owner installs the APK by hand).

## Half done
- Nothing.

## Next step
1. Owner: install `dist/solidsketch-m0-2026-10-12.apk`, check the lock screen, and say go for milestone 1.
2. Milestone 1: add `externalNativeBuild` (CMake 4.1.2, `ndkVersion "30.0.16248370"`), a JNI hello world, abiFilters arm64-v8a + x86_64.

## How to build on this machine (important)
- Use `bash scripts/gradlew.sh <task>` (Git Bash). **`gradlew.bat` cannot run here**: `C:\Windows\System32\cmd.exe`
  is missing (only `C:\Windows\SysWOW64\cmd.exe` exists), and the wrapper's `-classpath ""` is rejected by JDK 17.0.2.
  The script runs `java -jar gradle/wrapper/gradle-wrapper.jar`, which is all `gradlew.bat` does.
- JDK: `java` on PATH is Oracle JDK 17.0.2 (used). Android Studio's `jbr` is Java 25, which Gradle 8.10.2 cannot run on.

## Known problems
- System `cmd.exe` missing in System32 (see above). Owner may want to repair Windows (`sfc /scannow`); not touched.
- Web gate names devices "Web xxxxxx"; the native LicenseManager must use "Android xxxxxx" (later milestone).
- GPL-3 questions: CGAL (planned) and LibreDWG (already in the web build). See `docs/LICENSES.md`.

## Decisions
- Engines: CGAL Epeck booleans; OpenCASCADE for fillet/chamfer/shell/STEP at milestone 8 (per CLAUDE.md).
- Repo: git initialised on branch `main`. No remote `origin` yet.
- Autosave kit: `scripts/autosave.sh`, `scripts/statusline.mjs`, hooks in `.claude/settings.json` (from `claude/settings.project.json`).

# Progress

## Current milestone
**Milestone 1 done (2026-10-12): NDK + CMake + JNI hello world.** Waiting for the owner's phone check and
go-ahead before milestone 2 (Boost headers, GMP, MPFR for Android).

## What works (and how it was verified)
- M0 (owner verified on phone): the gated web build runs in the WebView shell.
- M1: `sscore/` is a separate C++17 static library with a C API (`sscore/include/sscore.h`: `sscore_version`,
  `sscore_build_info`, `sscore_selftest`). `app/src/main/cpp/` builds `libsscore_jni.so` (JNI glue + sscore),
  loaded by `SsCore.java`. Debug builds show a toast at start: "Native core OK: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17".
- Gradle: `ndkVersion '30.0.16248370'`, CMake `version '4.1.2'`, abiFilters arm64-v8a + x86_64, `ANDROID_STL=c++_shared`.
  AGP 8.7.3 accepted both versions with no error. Clang 21.0.0.
- `bash scripts/gradlew.sh assembleDebug` → BUILD SUCCESSFUL (log `logs/m1-assembleDebug.log`).
  APK `dist/solidsketch-m1-2026-10-12.apk`, 19,401,189 bytes (+2.9 MB vs M0, mostly `libc++_shared.so` x2).
- Checked on the host: APK holds `lib/{arm64-v8a,x86_64}/{libsscore_jni.so,libc++_shared.so}`; JNI symbols exported
  (llvm-nm); ELF LOAD segments 16 KB aligned (llvm-readelf, 0x4000); `zipalign -c -P 16` passes.
- Not yet verified on the phone (owner).

## Half done
- Nothing.

## Next step
1. Owner: install `dist/solidsketch-m1-2026-10-12.apk`, confirm the "Native core OK" toast, say go for milestone 2.
2. Milestone 2: write `scripts/build_deps.sh` (idempotent, `.part` downloads, `.done` markers, logs in `logs/`)
   for Boost headers (BSL-1.0), GMP (LGPL-3), MPFR (LGPL-3) as shared libraries for arm64-v8a and x86_64.
   GMP/MPFR use autotools (`./configure`): needs a POSIX shell + make. Git Bash has no `make`; check options
   (e.g. MSYS2, or prebuilt Android GMP) and **ask the owner before downloading**.

## How to build on this machine (important)
- `bash scripts/gradlew.sh <task>` (Git Bash). Not `gradlew.bat`: `C:\Windows\System32\cmd.exe` is missing
  (only SysWOW64), and the wrapper's `-classpath ""` is rejected by JDK 17.0.2.
- The script also sets `COMSPEC=C:\Windows\SysWOW64\cmd.exe`: CMake/Ninja link through `%COMSPEC% /C`.
- JDK 17 (`java` on PATH). Android Studio's `jbr` is Java 25, too new for Gradle 8.10.2.

## Known problems
- System `cmd.exe` missing in System32. Worked around per build; repairing Windows (`sfc /scannow`) is the owner's call.
- Gradle warns "SDK XML versions up to 3 but version 4 encountered" (newer SDK tools than AGP 8.7.3). Harmless so far.
- AGP auto-installed build-tools 34.0.0 at milestone 0 (not reported then). Could pin `buildToolsVersion '36.0.0'` if wanted.
- No host-side native test yet: there is no host C++ compiler set up (only the NDK's Android-targeting clang). Needed
  from milestone 3 (geometry tests). Options to decide then.
- GPL-3 questions: CGAL (planned) and LibreDWG (in the web build). See `docs/LICENSES.md`.

## Decisions
- Engines: CGAL Epeck booleans; OpenCASCADE for fillet/chamfer/shell/STEP at milestone 8.
- `c++_shared` STL (one C++ runtime shared by sscore and the future GMP/MPFR/OCCT .so files).
- App code stays Java for now; Kotlin + Compose get added when the first Compose UI is needed (license screen / M3 viewer).
- Native-core status toast only in debuggable builds (`FLAG_DEBUGGABLE`), so release behaviour is unchanged.
- Repo: `main` on `origin` https://github.com/ssas1qasd-boop/solidsketch.git (private); autosave branch pushed by hooks.

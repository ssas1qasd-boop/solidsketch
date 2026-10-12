# Progress

## Current milestone
**Milestone 2 done (2026-10-12).** CGAL 6.2.1 exact booleans run on Android with Boost.Multiprecision (no GMP),
verified on the owner's phone: "CGAL exact union OK (2 cases), 5 ms". GMP/MPFR deferred to the milestone 4 benchmark.
**Milestone 3 in progress:** sscore primitives + CGAL booleans + mesh to Kotlin + OpenGL ES viewer.

## What works (and how it was verified)
- M0, M1: owner verified on phone (M1 toast "Native core OK: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17").
- M2a: `scripts/fetch_deps.sh` fetches CGAL 6.2.1 headers (5.4 MB) and Boost 1.92.0 headers (52.6 MB archive, 187 MB
  unpacked) into `third_party/` (git-ignored), sha256-checked, `.done` markers. `sscore` compiles CGAL with
  `CGAL_DISABLE_GMP=1` (Epeck exact numbers = Boost `cpp_rational`), `-O2` even in debug.
  `sscore_boolean_selftest()`: Epeck + `PMP::corefine_and_compute_union` on (a) two overlapping 2-cubes, exact volume 15,
  (b) two 2-cubes with coplanar faces, exact volume 12; also checks closed + bounds a volume.
  On the phone (m2a) the toast was cut to 2 lines, so the CGAL result was not visible.
- M2b: debug builds now show the results in a dialog (AlertDialog, OK button, selectable text), one per line:
  "Native library: loaded", "Build: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17", "C++ runtime self-test: OK",
  "CGAL exact union OK (2 cases), N ms". Build OK (`logs/m2b-assembleDebug.log`),
  `dist/solidsketch-m2b-2026-10-12.apk` (23,241,623 bytes; same size as m2a by alignment padding, sha256 differs,
  dialog strings checked in classes3.dex).
  **Owner verified on phone (Android 12+):** "Native library: loaded", "C++ runtime self-test: OK",
  "CGAL exact union OK (2 cases), 5 ms" (arm64-v8a, debug APK, sscore at -O2).
  Build OK (`logs/m2a-assembleDebug.log`). APK `dist/solidsketch-m2a-2026-10-12.apk` 23,241,623 bytes (+3.8 MB);
  `libsscore_jni.so` 1.85 MB arm64 / 1.98 MB x86_64; 705 Boost `cpp_int` symbols, 0 GMP symbols; 16 KB aligned.
  **Not yet run on a phone** (no host compiler or emulator here).
- M1: `sscore/` is a separate C++17 static library with a C API (`sscore/include/sscore.h`: `sscore_version`,
  `sscore_build_info`, `sscore_selftest`). `app/src/main/cpp/` builds `libsscore_jni.so` (JNI glue + sscore),
  loaded by `SsCore.java`. Debug builds show a toast at start: "Native core OK: sscore 0.1.0 | arm64-v8a | clang 21.0 | C++17".
- Gradle: `ndkVersion '30.0.16248370'`, CMake `version '4.1.2'`, abiFilters arm64-v8a + x86_64, `ANDROID_STL=c++_shared`.
  AGP 8.7.3 accepted both versions with no error. Clang 21.0.0.
- `bash scripts/gradlew.sh assembleDebug` → BUILD SUCCESSFUL (log `logs/m1-assembleDebug.log`).
  APK `dist/solidsketch-m1-2026-10-12.apk`, 19,401,189 bytes (+2.9 MB vs M0, mostly `libc++_shared.so` x2).
- Checked on the host: APK holds `lib/{arm64-v8a,x86_64}/{libsscore_jni.so,libc++_shared.so}`; JNI symbols exported
  (llvm-nm); ELF LOAD segments 16 KB aligned (llvm-readelf, 0x4000); `zipalign -c -P 16` passes.
- M1 verified on the phone by the owner.

## Half done
- Nothing from M2. GMP/MPFR deliberately deferred (see Decisions).

## Next step
1. Milestone 3: sscore primitives (box, cylinder, sphere), union/subtract/intersect via CGAL, mesh to Kotlin,
   OpenGL ES viewer with normals; on-device test table in the debug dialog.

## How to build on this machine (important)
- `bash scripts/gradlew.sh <task>` (Git Bash). Not `gradlew.bat`: `C:\Windows\System32\cmd.exe` is missing
  (only SysWOW64), and the wrapper's `-classpath ""` is rejected by JDK 17.0.2.
- The script also sets `COMSPEC=C:\Windows\SysWOW64\cmd.exe`: CMake/Ninja link through `%COMSPEC% /C`.
- JDK 17 (`java` on PATH). Android Studio's `jbr` is Java 25, too new for Gradle 8.10.2.

## Known problems
- No host C++ compiler (no MSVC, no mingw gcc): native tests only run on the phone for now.
- CI (.github/workflows/build.yml) now runs fetch_deps.sh, but has not been checked with NDK 30 / CMake 4.1.2 on GitHub.
- System `cmd.exe` missing in System32. Worked around per build; repairing Windows (`sfc /scannow`) is the owner's call.
- Gradle warns "SDK XML versions up to 3 but version 4 encountered" (newer SDK tools than AGP 8.7.3). Harmless so far.
- AGP auto-installed build-tools 34.0.0 at milestone 0 (not reported then). Could pin `buildToolsVersion '36.0.0'` if wanted.
- No host-side native test yet: there is no host C++ compiler set up (only the NDK's Android-targeting clang). Needed
  from milestone 3 (geometry tests). Options to decide then.
- GPL-3 questions: CGAL (planned) and LibreDWG (in the web build). See `docs/LICENSES.md`.

## Decisions
- **2026-10-12, owner: option D. Keep Boost.Multiprecision (`CGAL_DISABLE_GMP=1`) as the exact number type; no
  GMP/MPFR for now.** Reason: the exact union test takes 5 ms on the phone. Revisit with the milestone 4 benchmark
  (CGAL vs Manifold on real cases); if exact arithmetic is the bottleneck there, build GMP/MPFR (options then: MSYS2,
  WSL2, prebuilt). Nothing was installed for GMP/MPFR.
- Engines: CGAL Epeck booleans; OpenCASCADE for fillet/chamfer/shell/STEP at milestone 8.
- `c++_shared` STL (one C++ runtime shared by sscore and the future GMP/MPFR/OCCT .so files).
- App code stays Java for now; Kotlin + Compose get added when the first Compose UI is needed (license screen / M3 viewer).
- Native-core status toast only in debuggable builds (`FLAG_DEBUGGABLE`), so release behaviour is unchanged.
- Repo: `main` on `origin` https://github.com/ssas1qasd-boop/solidsketch.git (private); autosave branch pushed by hooks.
- Fresh clone: run `bash scripts/fetch_deps.sh` before building (CMake stops with a clear message otherwise).

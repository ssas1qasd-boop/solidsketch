# M10 Fix 2: Clipper2 size (2026-11-29, arm64-v8a debug APK)

Clipper2 commit 46f639177fe418f9689e8ddb74f08a870c71f5b4 (the one Manifold 3.5.4 pins), one copy: its own CMake target
`clipper2`, linked by Manifold's CrossSection (`manifold_core`) and by `skycore`. OpenCASCADE is not rebuilt (separate prefix).

| | before (K2 APK, no Clipper2) | after | change |
|---|---|---|---|
| `libsscore_jni.so` raw | 7,024,264 B | 7,215,928 B | **+191,664 B (+0.19 MB)** |
| `libsscore_jni.so` compressed in the APK | 2,519,167 B | 2,604,994 B | **+85,827 B** |
| all APK entries, compressed | 81,836,219 B | 81,922,359 B | **+86,140 B** |
| APK file | 81,876,439 B | 84,481,493 B | +2.6 MB, of which 2.5 MB is empty space Gradle's incremental packaging leaves inside the file (not content; a clean build drops it) |

Against `docs/M8-SIZE.md`: OpenCASCADE added 17.7 MB compressed (45.6 MB raw) to the arm64 APK; Clipper2 + CrossSection
add 0.09 MB compressed (0.19 MB raw), about 0.5 % of that.

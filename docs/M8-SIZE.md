# M8 step 8.0: OpenCASCADE size report (2026-11-15)

OCCT **V7_9_3** (commit a016080bf6738d6aeae020badee4e888ad1540a5), shared libraries, NDK 30.0.16248370, `-Os`, `--gc-sections`,
stripped, no FreeType / TBB / RapidJSON / visualization / Draw / OCAF modules (`scripts/build_occt.sh`). The libraries link
dynamically to `libc++_shared.so` (the same runtime as `libsscore_jni.so`). **arm64-v8a measured. x86_64 (emulator only)
was still building when this was written: its numbers are not in this report and do not affect the decision.**

## Result for the owner's decision (arm64-v8a phone APK, debug)
| | Size |
|---|---|
| m7.5 APK, both ABIs (measured before) | 40.6 MB (native libs stored uncompressed) |
| m7.5 like-for-like, arm64 only (estimate: minus the x86_64 libs) | about 32 MB |
| **m8.0 APK, arm64 only (measured)** | **45.0 MB** (`dist/solidsketch-m8.0-2026-11-15-arm64.apk`) |
| OCCT inside it, compressed | **17.7 MB** (28 libraries, 45.6 MB raw, extracted on the phone at install) |
| of which modeling only (fillet, chamfer, shell, booleans, mesh) | 11.4 MB compressed, 29.8 MB raw |
| of which the STEP chain (TKDESTEP + what it pulls in) | 4.9 MB compressed, 15.9 MB raw |
| rest of the APK (index.html 15.3 MB, dex, sscore) | unchanged |
| both ABIs in one APK (arm64 + x86_64), estimate | about 62 to 64 MB (the emulator ABI is about the same size) |

**My estimate in `M8-PLAN.md` was too low** (I said +10 to +18 MB for both ABIs; the real cost is about +17.7 MB for arm64 alone, about
+35 MB with both ABIs). Release builds should ship arm64 only (Play app bundles split by ABI anyway): per-phone download
about +17.7 MB compressed, installed size about +45.6 MB because the libraries are extracted (`useLegacyPackaging`, which the
LGPL plan uses to keep them separate, replaceable files).

## Where the size is
| Toolkit | raw (stripped) KB | compressed in APK KB | group |
|---|---|---|---|
| TKDESTEP | 6992 | 1963 | STEP-chain |
| TKGeomBase | 4019 | 1861 | core |
| TKGeomAlgo | 3700 | 1459 | core |
| TKBool | 2830 | 1084 | core |
| TKV3d | 2644 | 930 | STEP-chain |
| TKTopAlgo | 2263 | 815 | core |
| TKShHealing | 2031 | 805 | core |
| TKBO | 1981 | 674 | core |
| TKFillet | 1897 | 777 | core |
| TKXSBase | 1830 | 604 | STEP-chain |
| TKernel | 1816 | 537 | core |
| TKMath | 1719 | 736 | core |
| TKOffset | 1421 | 530 | core |
| TKService | 1068 | 367 | STEP-chain |
| TKMesh | 1026 | 284 | core |
| TKBRep | 965 | 311 | core |
| TKG3d | 951 | 334 | core |
| TKHLR | 939 | 357 | core |
| TKLCAF | 871 | 252 | STEP-chain |
| TKXCAF | 841 | 265 | STEP-chain |
| TKFeat | 799 | 318 | core |
| TKCAF | 506 | 165 | STEP-chain |
| TKCDF | 354 | 118 | STEP-chain |
| TKG2d | 345 | 114 | core |
| TKPrim | 334 | 113 | core |
| TKVCAF | 241 | 78 | STEP-chain |
| TKDE | 144 | 50 | STEP-chain |
| TKXMesh | 30 | 14 | core |

## Ways to cut it (not done; the owner decides)
1. Build only the toolkits needed instead of whole modules: `TKFeat`, `TKXMesh`, `TKHLR` are about 1.8 MB raw, maybe 0.7 MB compressed.
2. STEP is the big optional piece: its chain is 4.9 MB compressed; `TKDESTEP` alone is 7.2 MB raw because STEP reading and writing are one library
   (no write-only build in 7.9). Dropping STEP export would leave 11.4 MB.
3. The STEP chain drags in `TKService` and `TKV3d` (visualization toolkits) through `TKXCAF`; they cannot be removed without patching OCCT, which we do not do (LGPL plan: unchanged sources).
4. No x86_64 in phone APKs (already the plan).

## Notes
- OCCT's Release build defines `No_Exception`: the `Raises` checks are off, real failures still throw `Standard_Failure`;
  every OCCT call must be in a try / catch of `Standard_Failure` plus explicit validity checks (8.1+).
- `libsscore_jni.so` has 28 `DT_NEEDED` entries for the OCCT libraries (dynamic linking verified, none compiled in).
- On-device check (owner): the self-test dialog shows an "OpenCASCADE:" line, expected
  `OCCT 7.9.3 · box 10x20x30 volume 6000 · STEP writer ok`. I could not run it here (no device, and no host build of OCCT yet).

## Update m8.0b (2026-11-15): install failure on the S25 Ultra
The first m8.0 APK (`useLegacyPackaging = true`, libraries compressed, `extractNativeLibs=true`) was reported as "App not installed" on a
Galaxy S25 Ultra. Checked here: `aapt dump badging` fine (package com.solidsketchapp.app, minSdk 24, targetSdk 35, native-code arm64-v8a),
`apksigner verify` OK (v2), zipalign OK, every OCCT / sscore library has 16 KB ELF segment alignment (LOAD align 0x4000). So no structural
fault was found; **the exact cause could not be reproduced without the phone.** The only difference from the APK that installed (m7.5) is the
compressed + extracted native libraries (45.6 MB of OCCT extracted at install), so m8.0b goes back to the default packaging:
`useLegacyPackaging = false` (libraries stored uncompressed, 16 KB aligned inside the APK, `extractNativeLibs=false`, loaded straight from the APK).
They are still separate `.so` files (LGPL plan unchanged). Checked: 31 libraries, none compressed, none misaligned, signature v2 OK.
**Size of m8.0b: 78.2 MB APK file** (libraries stored raw); the Play download is compressed (about the 45 MB measured above) and nothing is extracted
on the phone, so the installed size is about the same as the APK.

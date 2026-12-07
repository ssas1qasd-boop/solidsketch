# Licenses

> **WARNING: OPEN DECISION, MUST BE SETTLED BEFORE ANY PUBLIC RELEASE**
> The planned boolean engine, CGAL, is GPL-3 for most useful packages (Polygon Mesh Processing,
> Nef polyhedra). Linking it into a closed-source paid app requires a **commercial CGAL license from
> GeometryFactory** (or another resolution chosen by the owner). Development may go ahead; release may not
> until this is decided. Claude does not make this decision.
>
> **Also open (found at milestone 0):** the current web build, and therefore the current APK, embeds
> **LibreDWG** (`libredwg-web.wasm`, used by Import DWG). LibreDWG is **GPL-3**. The same question applies to
> the shipped web/WebView build. Needs the owner's decision.

Rule: every dependency is listed here with its license *before* it is added.

## Android app (current, milestone 0)
| Dependency | Version | License | How it is used |
|---|---|---|---|
| androidx.webkit:webkit | 1.12.1 | Apache-2.0 | WebViewAssetLoader in the WebView shell |
| Android NDK r30 LLVM libc++ (`libc++_shared.so`) | 30.0.16248370 | Apache-2.0 WITH LLVM-exception | C++ runtime, shipped in the APK (milestone 1) |
| sscore (our own code) | 0.1.0 | proprietary (owner) | native core, `sscore/` |
| Android Gradle Plugin | 8.7.3 | Apache-2.0 | build only, not shipped |
| CMake 4.1.2 / Ninja (Android SDK) | 4.1.2 | BSD-3-Clause / Apache-2.0 | build only, not shipped |
| Kotlin stdlib (org.jetbrains.kotlin:kotlin-stdlib, + org.jetbrains:annotations 13.0) | 2.0.21 | Apache-2.0 | shipped in the APK (milestone 3, Kotlin viewer) |
| Kotlin Gradle plugin + compiler (Maven Central) | 2.0.21 | Apache-2.0 | build only, not shipped |
| Gradle wrapper | 8.10.2 | Apache-2.0 | build only, not shipped |
| llvm-mingw (host clang for PC-side native tests) | 20261006 (clang 23.1.3) | Apache-2.0 WITH LLVM-exception; mingw-w64 runtime ZPL/public domain | build/test only, not shipped; `scripts/fetch_host_toolchain.sh`, sha256 317492c456aa27ee607a5919f1d2d38dcdc1112516a24d0bf4b00d078f52d17a |

## Test-only dependency added at milestone 6 (step 6.7, 2026-11-05)
| Dependency | Version | License | How it is used |
|---|---|---|---|
| junit:junit | 4.13.2 | EPL-1.0 | `testImplementation` only: JVM unit tests of the Editor's pure rules (`app/src/testDebug`); never in an APK |
| org.hamcrest:hamcrest-core (pulled in by JUnit) | 1.3 | BSD-3-Clause | test only, with JUnit |
| org.json:json | 20240303 | Public Domain (JSON-java, since 20231013) | `testImplementation` only (step 7.2, owner's M7 answer 1): the JVM unit tests of the .ss document, which the app itself reads and writes with Android's built-in `org.json` (not a shipped dependency); never in an APK |
| zlib (the host's system library, Linux only) | as installed (1.2.x / 1.3.x) | Zlib (permissive) | host tests only (step 7.1): reads the gzipped golden .ss files from the web build; linked only where `/usr/include/zlib.h` exists; never in an APK |

## Android dependencies added at milestone 5 (Jetpack Compose, owner approved 2026-10-19, D1)
Debug builds only for now: the native Editor is debug-only (D2), so these are `debugImplementation` and are not in
the release APK (checked by `scripts/verify_release_no_bypass.sh`). The release build only sees the Compose runtime
at compile time (`releaseCompileOnly`, which the Compose compiler plugin needs); none of it is packaged.

| Dependency | Version | License | How it is used |
|---|---|---|---|
| androidx.compose:compose-bom (ui, ui-graphics, foundation, runtime, material3 and the androidx libraries they pull in: core, lifecycle, savedstate, annotation, collection, emoji2, profileinstaller) | BOM 2024.12.01 (Compose 1.7.6, Material3 1.3.1) | Apache-2.0 | Editor screen UI (tool bar, panels) around the GL view |
| androidx.activity:activity-compose | 1.9.3 | Apache-2.0 | `setContent` for the Editor activity |
| kotlinx-coroutines-core / -android (pulled in by Compose) | as resolved by the BOM | Apache-2.0 | Compose runtime dependency |
| Kotlin Compose compiler plugin (org.jetbrains.kotlin.plugin.compose) | 2.0.21 | Apache-2.0 | build only, not shipped |

## Libraries inside the web build (`app/src/main/assets/index.html`)
| Library | License | Notes |
|---|---|---|
| three.js | MIT | 3D rendering |
| Manifold (WASM) | Apache-2.0 | mesh booleans |
| OpenCascade.js (WASM) | LGPL-2.1 with OCCT exception | "Exact engine (beta)" |
| LibreDWG (WASM) | **GPL-3** | DWG import; see warning above |

## Native dependencies (added at milestone 2, fetched by `scripts/fetch_deps.sh`, not committed)
| Dependency | Version | License | Source (sha256) | How it is used |
|---|---|---|---|---|
| CGAL (headers) | 6.2.1 | **GPL-3+** (Polygon Mesh Processing, Nef, most packages); LGPL-3+ (kernel, support) ; commercial from GeometryFactory | github.com/CGAL/cgal/releases v6.2.1, `CGAL-6.2.1-library.tar.xz` (8e7ce1e30e8ffcb3e69d153c3a561bb1f38bbb4becd8e6544cbaa0fb2889af62) | header-only, compiled into `libsscore_jni.so`. **See the warning at the top.** |
| Boost (headers only) | 1.92.0 | BSL-1.0 | github.com/boostorg/boost/releases boost-1.92.0, `boost-1.92.0-b2-nodocs.tar.xz` (ea7b982002cc9dfbe59b0b217b206f470dc75f3de0bb2973d844118934d82411) | Boost.Multiprecision as CGAL's exact number type (no GMP), plus headers CGAL needs |

## Native dependencies added at milestone 4 (fetched by `scripts/fetch_deps.sh`, not committed)
| Dependency | Version | License | Source (sha256) | How it is used |
|---|---|---|---|---|
| Manifold | 3.5.4 (released 2026-09-25) | Apache-2.0 | github.com/elalish/manifold/releases v3.5.4, `manifold-3.5.4.tar.gz` (db2a8e7aac6abac12fe54fa7b055d24741362b5706fee6f5c5b8f0bccd2de4ec, same as GitHub's published asset digest) | second boolean engine for the M4 benchmark; its `src/` + `include/` compiled statically into `libsscore_jni.so`. Built **without** its optional dependencies: no TBB (`MANIFOLD_PAR=-1`), no CrossSection (so no Clipper2), no Tracy, no Python/WASM bindings. |

**Modified file (Apache-2.0 section 4b):** `src/sdf.cpp` is changed by `scripts/patches/manifold-3.5.4-levelset-empty.patch` (2026-12-04: `CreateLevelSet` read `vertPos[-1]` when its hash table filled before any vertex moved; the change is marked "SolidSketch patch" in the file). No other Manifold file is changed.

Third-party code that ships inside Manifold's own sources (all permissive, all compiled in with it):
| File in Manifold | Origin | License |
|---|---|---|
| `include/manifold/linalg.h` | linalg.h 2.2 by Sterling Orsten | public domain (Unlicense), modifications Apache-2.0 |
| `include/manifold/math.h` | FreeBSD msun via musl libc (sin/cos/tan/acos/atan) | Sun Microsystems 1993 notice: free use, notice must be preserved; musl MIT |
| `src/svd.h` | wi-re (2019) | MIT |
| `src/tri_dist.h` | NVIDIA-Omniverse PhysX | BSD-3-Clause |
| `src/quickhull.cpp/.h` | Antti Kuukka's QuickHull | public domain, modifications Apache-2.0 |

What Apache-2.0 / MIT / BSD-3 / the Sun notice require of us (for the licenses screen, milestone 10): include the
Apache-2.0 license text and Manifold's copyright/NOTICE lines, the MIT notice of `svd.h`, the BSD-3 notice of
PhysX, and the Sun msun notice. No source disclosure, no linking restrictions.

## Native dependency added at M10 (Sky mode, Fix 2, owner approved 2026-11-29; fetched by `scripts/fetch_deps.sh`)
| Dependency | Version | License | Source | How it is used |
|---|---|---|---|---|
| Clipper2 | commit 46f639177fe418f9689e8ddb74f08a870c71f5b4 (2026-03-05, the commit Manifold 3.5.4 pins) | Boost Software License 1.0 | github.com/AngusJohnson/Clipper2 (git checkout of that commit, verified; only `CPP/Clipper2Lib` and `LICENSE`) | Statically linked, one copy: Manifold's CrossSection (now enabled) and skycore's 2D work on slices (offsets with round and miter joins, polygon booleans). Size: `docs/sky/CLIPPER2-SIZE.md`. |

What BSL-1.0 requires: keep the license text with source copies; binary-only distribution needs no notice (it will
still be listed on the licenses screen). No source disclosure, no linking restrictions.

## AI-0, debug builds only (owner 2026-11-24): Gemma 4 E2B on the Qualcomm NPU
| Dependency | Version | License | How it is used |
|---|---|---|---|
| com.google.ai.edge.litertlm:litertlm-android (+ litert, litert-gpu 2.4.0, gson 2.14.0, kotlin-reflect, kotlinx-coroutines) | 0.20.0 | Apache-2.0 | `debugImplementation`: runs the model in process `:ai` |
| com.google.ai.edge.litert:litert-npu-runtime-qualcomm (`libLiteRtDispatch_Qualcomm.so`, `libLiteRtCompilerPlugin_Qualcomm.so`) | 2.4.0 | Apache-2.0 (Maven POM) | `debugImplementation`: the NPU dispatch for LiteRT |
| Gemma 4 E2B model `gemma-4-E2B-it_qualcomm_sm8750.litertlm` | commit 6b78abd0 of litert-community/gemma-4-E2B-it-litert-lm | Apache-2.0 | NOT in the APK: read from the phone's Download folder |
| Qualcomm QAIRT 2.52.0 runtime (`libQnnSystem.so` System API 1.16.0, `libQnnHtp.so`, `libQnnHtpV79Skel.so`, `libQnnHtpV79Stub.so`), official, Maven Central `com.qualcomm.qti:qnn-runtime:2.52.0` (AAR sha256 02fb79bc…) | 2.52.0.261104115025 | **"Qualcomm AI Hub Model License" (POM): OWNER DECISION before any release** | debug `jniLibs` only, the default NPU set (AI-0c, 2026-11-25); `scripts/fetch_qnn_libs.sh`, git-ignored |
| `libGemmaModelConstraintProvider.so` (jniLibs, default set; constrained decoding is off but LiteRT-LM may load it), from google-ai-edge/litert-samples commit 895b13b (PR #407), sha256 45ca57e5… | from that commit | **origin/terms not stated in the sample: OWNER DECISION before any release** | debug only |
| Gemma 4 E2B model inside the debug APK (AI-0d, `scripts/pack_model.ps1`, 3 parts in `assets/model/`) | sha256 41dd675f… | Apache-2.0 (model card) | debug only, git-ignored; built on the owner's PC (`docs/BUILD-ON-PC.md`) |
| Qualcomm QNN 2.44.0 runtime, PR #407 set only (debug "PR #407" choice) (`libQnnHtp.so`, `libQnnHtpV79Skel.so`, `libQnnHtpV79Stub.so`, `libQnnSystem.so`) + `libGemmaModelConstraintProvider.so`, from google-ai-edge/litert-samples commit 895b13b (PR #407) | QNN 2.44.0 | **Qualcomm AI Engine Direct SDK licence, redistribution terms unclear: OWNER DECISION before any release** | debug `jniLibs` only (`scripts/fetch_qnn_libs.sh`, git-ignored); release builds contain none of it |
| DeepCAD dataset (`data.tar`, cad_json sketch + extrude sequences) and its parser ideas, https://github.com/ChrisWu1997/DeepCAD (LICENSE file read 2026-12-04: MIT, Copyright (c) 2022 Rundi Wu); data http://www.cs.columbia.edu/cg/deepcad/data.tar (208,074,561 bytes), parsed from public Onshape documents (ABC dataset links) | repo HEAD 2026-12-04 | MIT | AI plan Phase 1: tests and factory examples ONLY; downloaded by `scripts/fetch_deepcad.sh` into `tests/ai/factory/deepcad/data/` (git-ignored); never in the APK |
| Zero-to-CAD 1M dataset (CadQuery construction sequences, Autodesk Research), https://huggingface.co/datasets/0x3/Zero-To-CAD-1m (dataset card read 2026-12-04: `license: apache-2.0`, not gated) | main 2026-12-04 | Apache-2.0 | AI plan Phase 1 third source: about 15,000 taken, 10,000 that convert and build, 1,000 held out as an exam; downloaded by script into a git-ignored folder; never committed, never in the APK |
| CadQuery 2.8 (pip `cadquery`) with its OCP / OpenCASCADE wheels | 2.8.0 | CadQuery Apache-2.0; OCP and OCCT LGPL-2.1 | data-generation tool only, host / CI (`scripts/fetch_zero2cad.sh`, venv in git-ignored `build/z2c`): runs the Zero-to-CAD programs to convert them; never in the APK |
| `fsspec`, `aiohttp`, `requests`, `pyarrow` | latest | BSD-3 / Apache-2.0 | host / CI only: reads only the code columns of the Zero-to-CAD parquet files |

## Planned (not added yet)
| Dependency | License | Milestone | Notes |
|---|---|---|---|
| GMP | LGPL-3 / GPL-2 dual | deferred (M4 benchmark) | link dynamically (.so) to satisfy LGPL |
| MPFR | LGPL-3 | deferred (M4 benchmark) | link dynamically (.so) |
| OpenCASCADE | LGPL-2.1 with OCCT exception | 8 | **V7_9_3**, git tag, commit a016080bf6738d6aeae020badee4e888ad1540a5, https://github.com/Open-Cascade-SAS/occt ; built unchanged by `scripts/build_occt.sh` as shared libs (`libTK*.so`, `useLegacyPackaging`), dynamic linking, see below |
| Jetpack Compose | Apache-2.0 | when the first Compose screen is built | |
| androidx.security:security-crypto (EncryptedSharedPreferences) | Apache-2.0 | license gate | |

## What LGPL dynamic linking requires (OpenCASCADE, GMP, MPFR)
- Ship the library as a separate shared object (`libTKernel.so` …, `libgmp.so`, `libmpfr.so`) in the APK, not
  statically linked into `libsscore.so`.
- State in the app's licenses screen that the library is used, its license text, and where its source is.
- Provide (or offer) the source of the exact LGPL library version used, including any changes we make.
- Allow the user to replace the library with a modified version: do not prevent relinking (no obfuscation of the
  interface, and the .so files stay separate). Reverse engineering for debugging such changes must not be forbidden.

## Phase 10 training (owner 2026-12-04): Kaggle, CI only, nothing in the app or the repo
| Item | Version | Licence | Use |
|---|---|---|---|
| Kaggle CLI (`kaggle`, with `six`) | >= 1.7 | Apache-2.0 (six: MIT) | CI runner only (`.github/workflows/train.yml`); token = secret MON2, never printed or committed |
| Gemma 4 E2B-it, Kaggle `google/gemma-4/transformers/gemma-4-e2b-it/1` | 1 | Apache-2.0 (model card, as above) | base model of the private LoRA kernel (`tools/train/kernel/train.py`) |
| Hugging Face `transformers`, `peft`, `accelerate` | latest at kernel run | Apache-2.0 | inside the private Kaggle kernel only |
| Hugging Face `trl` (GRPOTrainer), `datasets` | latest at kernel run | Apache-2.0 | stage 3 (learning by reward) inside the private Kaggle kernel only (`tools/train/kernel/grpo.py`), owner 2026-12-05 |
| Training mix (factory + DeepCAD turns) | made on the runner | ours + DeepCAD MIT | private Kaggle dataset `solidsketch-ai-train`; never committed (public repo) |

## Training skills, reference copies (owner 2026-12-05), `tools/train/skills/`
Not shipped and not loaded automatically; each folder keeps its licence file.

| Item | Licence | Use |
|---|---|---|
| google-gemma/gemma-skills `gemma-trainer` | Apache-2.0 | review of the training plan |
| huggingface/skills `trl-training` | Apache-2.0 | review of the training plan (GRPO) |
| Orchestra-Research/AI-Research-SKILLs `unsloth` | MIT | review of the training plan |
| burtenshaw/function-gemma-tuning `sft-tool-calling.py` | Apache-2.0 | review of the training plan |

## AI team in the chat (owner 2026-12-06, `docs/ai/IN-APP-AGENTS.md`)
No new dependency. The team uses only Android platform APIs (foreground `Service` of type `specialUse`,
`PowerManager` partial wake lock, `Notification`) and the app's own code. Saved skills are plain JSON written with
`org.json` (built into Android). Local JVM checks of the team code used a test-only org.json stand-in outside the
repo (never committed, never shipped).

## Stage 5 worker models (owner approved 2026-12-07, docs/ai/STAGE5.md section 4)
Under study; the winner ships in the app only after the owner sees the comparison table.

| Model | Version / source | Licence | Use |
|---|---|---|---|
| FunctionGemma 270M (`google/functiongemma-270m-it`; LiteRT-LM export `soniqo/FunctionGemma-270M-LiteRT-LM` for the untrained CPU baseline) | 270M it | Gemma Terms of Use + Gemma Prohibited Use Policy (not OSI open source: use restrictions passed on to users, licence notice required) | candidate worker model; fine-tuned on Kaggle (stage 5) |
| Gemma 3 1B (`google/gemma-3-1b-it`; LiteRT-LM `litert-community/Gemma3-1B-IT`) | 1B it | Gemma Terms of Use + Gemma Prohibited Use Policy (same terms) | candidate worker model; fine-tuned on Kaggle (stage 5) |
| LiteRT-LM Python (`litert-lm`) | 0.20.1 | Apache-2.0 | runner-only bench (`tools/train/stage5/worker_bench.py`), already used by the emulator model server |
| llama.cpp / ggml (`ggml-org/llama.cpp`, tag v1.1.1, commit 1579b025) | v1.1.1 | MIT | DEBUG builds only: `libss_llama.so` (app/src/main/cpp/ss_llama_jni.cpp), the stage 5 workers' small model with run-time LoRA role adapters; fetched by scripts/fetch_deps.sh (library parts only); its Python converters are used on the CI runner only |
| Qualcomm Genie (`libGenie.so` + its headers) from the QAIRT SDK 2.52.0.261104 (the zip ai-edge-litert-sdk-qualcomm 2.4.1 installs) | 2.52.0.261104 | **Qualcomm "AI Stack License" (SDK LICENSE.pdf)**: clause 1(iv) allows distributing it "solely in object code format and as incorporated in Your software application", never standalone; no reverse engineering (2a); keep Qualcomm's notices (2b); high-risk uses excluded; export terms. **OWNER must confirm before any public release** | DEBUG builds only: `app/src/debug/jniLibs/arm64-v8a/libGenie.so` + headers in `third_party/genie` from `scripts/fetch_genie.sh` (git-ignored, never committed); `libss_genie.so` (app/src/main/cpp/ss_genie_jni.cpp, our code) dlopens it for the team's NPU role adapters (owner 2026-12-07) |

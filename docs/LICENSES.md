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

## Planned (not added yet)
| Dependency | License | Milestone | Notes |
|---|---|---|---|
| GMP | LGPL-3 / GPL-2 dual | deferred (M4 benchmark) | link dynamically (.so) to satisfy LGPL |
| MPFR | LGPL-3 | deferred (M4 benchmark) | link dynamically (.so) |
| Manifold | Apache-2.0 | 4 | |
| OpenCASCADE | LGPL-2.1 with exception | 8 | dynamic linking required, see below |
| Jetpack Compose | Apache-2.0 | when the first Compose screen is built | |
| androidx.security:security-crypto (EncryptedSharedPreferences) | Apache-2.0 | license gate | |

## What LGPL dynamic linking requires (OpenCASCADE, GMP, MPFR)
- Ship the library as a separate shared object (`libTKernel.so` …, `libgmp.so`, `libmpfr.so`) in the APK, not
  statically linked into `libsscore.so`.
- State in the app's licenses screen that the library is used, its license text, and where its source is.
- Provide (or offer) the source of the exact LGPL library version used, including any changes we make.
- Allow the user to replace the library with a modified version: do not prevent relinking (no obfuscation of the
  interface, and the .so files stay separate). Reverse engineering for debugging such changes must not be forbidden.

# SolidSketch: native Android port (Claude Code instructions)

> **MANDATORY for AI training / long multi-step work (owner, 2026-12-06):** set up the 3-agent operating model automatically, first, without asking: `docs/ai/OPERATING-MODEL.md` (skill: `.claude/skills/three-agent-operating-model/SKILL.md`). To continue the training work: `docs/ai/HANDOFF.md`.

Put this file in the project root as `CLAUDE.md`. Put the web build next to it as `reference/solidsketch_v25.html`. **An existing Android project is already in the project root** (a Java WebView shell around the web build). It is the starting point.

## Goal
Rebuild SolidSketch (touch-first 3D CAD) as a fully native Android app: Kotlin + Jetpack Compose UI, OpenGL ES 3D viewport, and a C++ modeling core reached through JNI. The web build is the spec for features and behavior. The license gate must be kept.

## Sources of truth
- `reference/solidsketch_v25.html`: one 15 MB file (do NOT read it whole, search it with grep/sed). It holds the whole app (three.js UI, sketch tools, Manifold and OpenCASCADE as WASM, a DWG reader as WASM). Known tool labels: Move/Rotate, Line, Polyline, Rectangle, Circle, Edit sketch, Box, Cylinder, Sphere. Find the rest (fillet, shell, pattern, extrude, STEP/STL/DWG import-export, dimensions, undo) by grep and list them in `docs/FEATURES.md`.
- The existing Android project in the root: `app/src/main/java/com/solidsketchapp/app/MainActivity.java` is a full-screen WebView that loads `app/src/main/assets/index.html` (the same file as `reference/solidsketch_v25.html`; if `reference/` is missing, copy it from there). It also saves exports to Downloads/SolidSketch and opens the DXF/DWG file picker. Read `README.md` in the project. Current settings: package/applicationId `com.solidsketchapp.app` (it cannot change after the first Play upload, so keep it), minSdk 24, compileSdk and targetSdk 35, AGP 8.7.3, Gradle wrapper 8.10.2.
- **Web build v27 (2026-10-26):** `reference/solidsketch_v27.html` (15,308,128 bytes, normal file with the gate) is now the reference and the APK asset; v25 stays in `reference/` for history. Never use `solidsketch_v27_dev.html` (DEV copy, no gate). Before any web refresh: `grep -c "DEV · license skipped"` must print 0 and the gate script must match.
- **License gate:** the Lemon Squeezy gate exists in the final web build `reference/solidsketch_v25.html` (the version with the gate, 15,268,239 bytes), in `<script id="ss-license-gate">`. Earlier copies of the HTML and the old `app/src/main/assets/index.html` in the Android zip do NOT have it: replace that asset with the reference file. Its behavior is specified in the section "Product license gate" below; it must be kept. Never embed an API key or secret in the app (the gate needs none).

## Engine decision
- **Updated by the owner, 2026-10-19 (after the M4 phone benchmark, `docs/BENCHMARK.md`, `docs/m4-phone-decision.md`): Manifold is the primary boolean engine and CGAL stays as a fallback.** Every boolean runs on Manifold first. CGAL runs only if Manifold throws or its result fails the check (not a closed solid, or empty when it should not be); it runs off the UI thread with a time limit and can be cancelled; if it times out or fails too, show a clear message and leave the model unchanged. Log the engine of each result in debug builds only.
- Open item (owner decides): the CGAL GPL-3 licensing question must be settled before any paid release, even though CGAL is now only the fallback.
- Original choice (before M4): boolean operations use **CGAL** with an exact kernel (Epeck) through the Polygon Mesh Processing corefinement functions, or Nef polyhedra if corefinement is not enough. The owner chose CGAL because exact arithmetic succeeds on cases where OpenCASCADE booleans failed.
- Fillet, chamfer, shell and STEP need a B-rep kernel, which CGAL does not have. Use OpenCASCADE for those, added late (milestone 8), only after reporting the APK size cost.
- Keep the core as a separate C++ library (`sscore`) with a small C API, so engines can be swapped. Build for arm64-v8a and x86_64.

## My machine (Windows)
- Android SDK is at `%ANDROID_HOME%` (`C:\Users\Step2\AppData\Local\Android\Sdk`). Installed: platform 34 and 37.0, build-tools 36.0.0, platform-tools, NDK 30.0.16248370, CMake 4.1.2, command-line tools, and platform 35 (confirmed installed at milestone 0).
- Gradle is not on PATH. The project uses its own Gradle wrapper (8.10.2; it downloads Gradle on first run, so the first build is slow and needs internet).
- **Build with `bash scripts/gradlew.sh <task>` (from Git Bash), e.g. `bash scripts/gradlew.sh assembleDebug`. Do NOT use `gradlew.bat`, which cannot run on this machine:**
  - `C:\Windows\System32\cmd.exe` is missing (only `C:\Windows\SysWOW64\cmd.exe` exists), so `.bat` files fail with "The system cannot find the file specified".
  - The wrapper script passes an empty `-classpath ""`, which JDK 17.0.2 rejects ("-classpath requires class path specification").
  - `scripts/gradlew.sh` does what `gradlew.bat` does (`java -jar gradle/wrapper/gradle-wrapper.jar ...`) and checks that the JDK is 17..23.
  - It also sets `COMSPEC=C:\Windows\SysWOW64\cmd.exe` for the build, because CMake/Ninja run link steps through `%COMSPEC% /C` (without it the native build fails with "CreateProcess failed: The system cannot find the file specified"). If a native build is run some other way, set `COMSPEC` the same way.
- AGP 8.7.3 accepts NDK 30.0.16248370 and CMake 4.1.2 (verified at milestone 1). AGP auto-installed build-tools 34.0.0 (its default) at milestone 0.
- **JDK: use JDK 17** (Oracle 17.0.2, the `java` on PATH; `JAVA_HOME` is not set). Do NOT use Android Studio's `jbr`: it is Java 25, which Gradle 8.10.2 cannot run on (it supports Java up to 23). If you set `JAVA_HOME`, point it at a JDK 17..23.
- Write long build output to `logs/<name>.log`, e.g. `bash scripts/gradlew.sh assembleDebug > logs/m1-assembleDebug.log 2>&1`.
- Shell is Git Bash for hooks and PowerShell for me. Write commands that work on Windows. If a download fails with a host or DNS error, retry, and tell me if it keeps failing.

## Product license gate (Lemon Squeezy), from the web build
Read the real code in `reference/solidsketch_v25.html` (`<script id="ss-license-gate">`, about 10 KB, near the top of `<body>`; the other scripts are parked as `type="text/x-locked"` until the gate passes). The native `LicenseManager.kt` must behave the same way:
- API base `https://api.lemonsqueezy.com/v1/licenses/`, POST form-encoded (`application/x-www-form-urlencoded`), `Accept: application/json`, 12 s timeout, no API key. Endpoints: `activate` (license_key, instance_name), `validate` (license_key, instance_id), `deactivate` (license_key, instance_id).
- Only variants 2224132 (Yearly) and 2224187 (Monthly) are accepted (`meta.variant_id`). A valid key of another product: call `deactivate` for the new instance, refuse with "This key is not for SolidSketch Pro."
- Stored record: key, instance id, time of the last successful check, plan. Device name: "Android " + 6 random chars (web uses "Web ...").
- Start: no record, show the lock screen with a key field. Record present: show "Checking your license...", call `validate`. Valid and allowed variant: update the time and start the app. Not valid: delete the record, show the lock screen with a message (status expired: "Your subscription has ended. Renew it to keep using SolidSketch."; disabled: "This license key has been disabled. Contact support if you think this is a mistake."; otherwise the API error text or "This license is no longer active."). Network failure: start the app if the last successful check is under 7 days old, else lock with "Could not reach the license server. Connect to the internet and try again."
- While the app is open: re-validate when the last check is older than 6 hours (look every 30 minutes and whenever the app returns to the foreground). Invalid: delete the record and lock again. Offline: keep working until the 7-day grace ends.
- The lock screen shows the Monthly ($4.99) and Yearly ($34.99) buy links and `https://solidsketchapp.com/#pricing`: copy the exact URLs from the script. Adapt the wording from "browser version" to the app.
- **Debug-only bypass rule (owner, 2026-10-12; banner removed by the owner 2026-12-03):** a licence bypass may exist only in debug builds: code in the `debug` source set, active only when `BuildConfig.DEBUG`, with a way to run the real gate (⋮ > Developer > "Web build with the real license gate"). No banner (the red "DEBUG – license skipped" banner was removed on 2026-12-03). Release builds keep the gate exactly. No hardcoded keys or secrets. `scripts/verify_release_no_bypass.sh` must pass before any release; extend it when `LicenseManager.kt` exists.
- Store the record in encrypted storage (EncryptedSharedPreferences or DataStore). Write unit tests for the activate, validate, grace and wrong-variant cases with a fake HTTP layer.
- Before any Google Play release, check whether Google Play's payment rules allow selling subscriptions through these external links, and put the finding in the final report. Do not decide it yourself.

## Licensing (must follow)
1. Before adding any dependency, state its license in `docs/LICENSES.md`.
2. Most useful CGAL packages are GPL-3. Development may go ahead. Before any public release, a commercial CGAL license from GeometryFactory (or another resolution) must be settled. Put this warning at the top of `docs/LICENSES.md` and in the final report. Do not decide it yourself.
3. OpenCASCADE is LGPL: link dynamically and explain what that requires.
4. Ask before using anything AGPL or with unclear terms.

## Working rules
- One milestone at a time. After each: build the debug APK, copy it to `dist/solidsketch-m<N>-<date>.apk`, tell me the full path and exactly how to check it, update `docs/PROGRESS.md`, commit. Never continue on a broken build.
- **No cable and no adb on my phone.** Do NOT run `adb install`, `adb devices` or anything that needs my phone connected. I copy the APK to my phone and install it myself. Never wait for my device.
- **adb on an emulator is allowed (owner, 2026-11-23).** Test every M9 feature or fix with `scripts/emulator_check.sh` (local emulator, or the GitHub Actions workflow `.github/workflows/emulator.yml` when this machine has no KVM), look at the screenshots and the video yourself, and only then say it works.
- If a build fails, fix the cause. If stuck after three honest attempts on one problem, stop, write what you tried and what you need from me.
- Prefer the simplest thing that works. No new framework unless a milestone needs it.
- Never commit keystores, passwords or API keys. APKs go in `dist/`, which stays out of git (`*.apk` is ignored). Release signing is done by me.
- Touch-first, one-handed UI. Keep tap targets at least 48 dp.
- Write a native test for each geometry feature. Keep a golden corpus in `tests/models/` and tell me the results as a table.

## Milestones
0. First copy `reference/solidsketch_v25.html` over `app/src/main/assets/index.html` (the shell then shows the license lock screen on first start; the gate is plain JS and needs the INTERNET permission, which the manifest already has). Make the existing project build and run, without changing its behavior: `assembleDebug` must succeed (run it with `bash scripts/gradlew.sh assembleDebug`, see My machine) (APK: `app/build/outputs/apk/debug/solidsketch_v25-debug.apk`; copy it to `dist/`). Install platform 35 if it is missing (see My machine). Then search for the license gate as described above and report. Commit.
1. NDK + CMake + JNI hello world. Use the installed NDK 30.0.16248370 and CMake 4.1.2 (set `ndkVersion` and the CMake version in Gradle). If the build needs a different version, tell me before downloading anything.
2. Dependencies for CGAL (Boost headers, GMP, MPFR) built for Android. Report what worked and the APK size. Fallback to a non-exact kernel only if needed, and tell me.
3. `sscore`: primitives (box, cylinder, sphere), union/subtract/intersect via CGAL, mesh back to Kotlin, rendered with normals.
4. Engine benchmark: same boolean cases on CGAL and Manifold (add Manifold, Apache-2.0). Add a small in-app benchmark screen that runs the cases and shows a results table (success, time, memory). I will run it on my phone and send you the numbers. Until then you may run the same cases as host-side native tests. Use my failing models if I provide them.
5. Sketch plane: line, polyline, rectangle, circle, numeric dimensions, snapping, edit sketch. Extrude into solids.
   - Note (owner, 2026-10-26, `docs/V27-ADDITIONS.md`): step 5.7 = sketch on a body face + offset plane (from a face or the current plane, typed distance, slider, Sketch/Cancel) + 2D camera button + Auto view turn switch (moved from M9; changes D3). Step 5.8 = Horizontal/Vertical constraints + web comparison + test part. The extrude mode keeps its behaviour (the chosen mode stays).
6. Selection, move/rotate, undo/redo.
   - Note (owner, 2026-10-26): better face and edge picking as in web v27 (thin slivers along an edge are not their own faces; edge picking also tests the triangle's box).
7. Projects: save/load, autosave, binary STL export (MediaStore or file picker).
   - Note (owner, 2026-10-26): Save/Open in the same `.ss` format as web v27, both ways (gzipped JSON, header `format: 'solidsketch', version: 1`); files must open in both apps.
8. OpenCASCADE: fillet, chamfer, shell, STEP export (after the size report).
   - Note (owner, 2026-10-26): start from the v27 meshing numbers (`BRepMesh_IncrementalMesh` angle 0.03, 150,000-triangle phone budget).
9. Parity pass against `docs/FEATURES.md`: list gaps, rank, implement. Add timing logs and an in-app debug overlay (frame time, memory) so I can report real numbers from a mid-range phone.
   - Note (owner, 2026-10-26): final test = build the crankshaft from the owner's video in the 27 steps (`docs/V27-ADDITIONS.md` section 3): same body count, volume within 0.1 % (about 1113 cm³), and the .ss file opens in both apps.
10. Release checklist: signing, ProGuard/R8, crash handling, licenses screen, GPL decision confirmed.

## Start
Read this file and the reference, run `git init` if this folder is not a git repository, write `docs/FEATURES.md`, do milestone 0, then stop and summarize. Wait for my go-ahead before milestone 1.

## Session discipline (usage limits can stop me at any time)
My daily usage limit may run out in the middle of a task. Work so that nothing is lost and the next session can continue cold.
1. Commit early and often: after every working step, and at least every 30 minutes of work. Small "WIP:" commits are fine. Commit before any risky or long operation (dependency build, big refactor).
2. Keep `docs/PROGRESS.md` current. Update it at the end of every step, before starting a long build, and whenever I say I am stopping. It must contain: current milestone, what works (and how I verified it), what is half done, the exact next command or step, known problems, and decisions taken.
3. When I say "stopping" (or the limit is near): finish or safely park the current edit, run the build if possible, commit everything, push to `origin` if it is configured, update `docs/PROGRESS.md`, and reply with a three-line summary and the exact next step. Leave `git status` clean.
4. At the start of every session: read this file and `docs/PROGRESS.md`, run the recovery procedure in the section below, run `git log --oneline -10`, summarize where we are in five lines, then continue from "next step". Do not redo finished work.
5. Long builds: put the working commands in `scripts/` (for example `scripts/build_deps.sh`) so they can be rerun, and write their results to `docs/`.

## Interrupted builds and half-written files
A usage limit or a crash can stop me in the middle of a build, a download or a file edit. Never assume the state is good just because files exist.

Rules for everything you create:
1. Build and download scripts in `scripts/` must be safe to run again. Download to `name.part`, check size or checksum, then rename. Build into a temporary directory, then move it into place. Write a marker file (for example `third_party/<lib>/.done`) only after success, containing the git commit and date.
2. Write logs of long builds to `logs/<name>.log` so the last lines show where it stopped.
3. Create `scripts/verify_state.sh` at milestone 0 and keep it up to date. It must check: `git status`, leftover `*.part` files, dependency directories that have no `.done` marker, zero-byte or suspiciously small source files, and that the Gradle project still configures. It prints a short OK or PROBLEM report.

Recovery procedure at the start of every session, before any new work:
1. Run `git status`, `git diff --stat` and `scripts/verify_state.sh`.
2. For every modified or new source file, look at its last lines and check that it is complete (balanced braces, no cut-off line). Then run the compile step.
3. If a dependency build has no `.done` marker, delete its partial output directory and run its script again. Do not patch a partial build by hand.
4. If a file looks truncated or the code does not compile and the cause is unclear, restore it from the last commit (`git restore <file>`) and redo the edit, or tell me what you found first.
5. Run `./gradlew --stop` if Gradle seems stuck, and remove `.cxx/` or `build/` only if a clean build is needed.
6. Report what you found in five lines, then continue from the next step in `docs/PROGRESS.md`.

## Autosave and usage awareness
Hooks save my work automatically, so a sudden stop loses at most a few minutes.
- At milestone 0, if the folder `claude-autosave/` exists in the project: copy `autosave.sh` and `statusline.mjs` into `scripts/`, merge `settings.project.json` into `.claude/settings.json`, tell me to put `statusline.mjs` in `~/.claude/` and merge `settings.user.json` into `~/.claude/settings.json`, then run `/hooks` to confirm the hooks are active and run `scripts/autosave.sh --force` once to test it.
- `autosave.sh` snapshots the working tree to the git branch `autosave` and pushes it to `origin`. It never touches the current branch. It is a safety net only. Real work still goes into normal commits on the working branch at every milestone.
- Never disable or edit these hooks without telling me.
- If the status line shows five-hour usage at 85% or more, or a hook prints a wind-down message, stop starting new work: finish the current step, make a normal commit, push, update `docs/PROGRESS.md`, then tell me.
- To restore after a crash: `git log autosave` shows the snapshots, and `git checkout autosave -- .` brings the latest files back.

## Backup
After each milestone commit, push to the private remote `origin` (git push). If no remote exists, tell me and show how to add one. Never push keystores, passwords, local.properties, or build output.

Make sure `.gitignore` exists before the first push and contains at least:
```
build/
.gradle/
.idea/
local.properties
*.apk
*.aab
*.jks
*.keystore
*.p12
.cxx/
third_party/**/build/
```

## Token economy (owner, 2026-11-15)
Save tokens on every task. This never replaces the verification rules above (every bug fix is still checked by replaying the steps).
- Never read big files whole (the web builds are about 15 MB). Use grep/sed and read only the lines needed.
- Read this file and `docs/PROGRESS.md` once at the start of a session. Do not re-read a file already read or just edited. Do not scan folders to explore; open only what the task needs.
- No skills and no subagents unless the owner asks.
- Edit only the changed lines; do not rewrite whole files. Keep to what was asked: no extra features or refactors.
- If the request is clear, start working. Ask one short question only when a wrong guess would be costly.
- Run only the checks and builds that touch the change; do not rebuild or re-test what did not change.
- Replies: Egyptian Arabic, short, result first. Two or three lines: what changed, where the file is, the next step. No recap of steps, no long logs or code in the reply (send files instead).
- Keep `docs/PROGRESS.md` short: update in place, do not append long history.

## Compact Instructions
When compacting, keep: the current milestone and its acceptance check, the contents of `docs/PROGRESS.md` next-step section, open errors with their exact messages, and decisions about licenses and engines.

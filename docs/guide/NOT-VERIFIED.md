# User guide: what could not be pictured or verified

Guide: `docs/guide/SolidSketch_User_Guide.pdf` (A4), built by `python3 docs/guide/build_guide.py` from
`guide_text.py` and the emulator shots of plan `gm` (`docs/guide/shots/`, runs 46816708195 and 46819911993, Android 15
x86_64 emulator, Pixel 6 profile). Label check: every bold UI word is found in the app code (0 missing).

## NOT VERIFIED / not pictured
1. **Release app.** The native editor is debug-only today (`app/src/release/.../EditorLauncher.java` is a stub); the release
   APK is still the web build in a WebView. The guide documents the native editor, as asked.
2. **License page.** The native editor has no license screen (no `LicenseManager.kt` yet). The picture is the real gate of
   the reference build (`reference/solidsketch_v27.html`, `<script id="ss-license-gate">`) rendered at phone size; its text
   still says "The browser version is for Pro members". Not run against the Lemon Squeezy server.
3. **Box, Cylinder, Sphere** have no buttons in the native app (only in the web build); left out of the guide.
4. **No picture** (text only): gestures (orbit, pan, pinch, double tap), snapping, autosave, Delete, Export STL + OBJ and
   Export DXF drawing (they open Android's save picker), Open model (the picture shows a model just opened, not the picker).
5. **System file pickers** (Open, Save, Export, Import DXF) were not driven: the staging opens files directly.
6. **Loft / Sweep panel** appears only while Edit sketch is on or a body is selected (seen while staging); the guide's
   steps follow Make profile in Edit sketch. Not checked by hand on a phone.
7. **Material**: on a selected body the selection tint hides the colour, so the picture shows Gold on a second body.
8. **Tap circles** are drawn at the screen point the staging command computed (face centre, edge middle, body top);
   not a recorded finger.
9. Not checked on a real phone; emulator only.
10. **AI assistant.** The emulator has no NPU and no model. The "model missing" picture is real. The "Model ready (NPU)"
    panel is staged (state set by the debug command), and the request ran through the real AgentLoop and the real editor
    tools with the model's replies scripted (createBox 60 x 40 x 8, createCylinder 12 x 8, combine subtract), so the steps,
    result lines and the plate are real but Gemma itself did not answer. The first-start texts (Unpacking…, Loading the
    model on the NPU…) are from the code, not pictured. The Snapdragon 8 Elite requirement comes from the model file name
    (sm8750); not checked on other phones. The AI code is in the debug build only today (`AiTool.ENABLED = DEBUG`).
11. Model training is a developer feature and is left out of the guide.

## Staging (debug builds only)
- Debug command `gm` in `EditorActivity.kt` (debug source set), plan `gm` in `scripts/emulator_check.sh`, workflow
  `.github/workflows/guide-main.yml` (push on `documentation` only; `build.yml` now ignores this branch).
- In guide scenes only, a debug flag hides the ⋮ menu's "Debug overlay" (a developer tool). "Sky mode on" and "AI assistant" are shown.
- Partial reruns: scene ids in `scripts/guide_only` (empty = all scenes).

## Project chapter: the crankshaft in 27 steps (owner 2026-12-02)
12. **Pictures from the owner's video, not the Android app.** The recording is the web build v27; the guide uses the Android
    names (Top (horizontal), Front (elevation), Side (elevation), the 2D button) and says so once. Box, Cylinder and Sphere show
    in the web toolbar of the pictures; the Android app does not have them. The 27 steps were not replayed on the Android app here.
13. **Banner text.** Banners 02, 19, 21, 23 and 26 are cut off on the frames; their ends are taken from the drawing's own "Build
    steps" sheet (the same words). Step 21 uses frame b (frame c already shows step 22).
14. **Drawing sheets.** The front view is the owner's full render (`front_view_full.png`) on a landscape page; the video's
    copy was cut at the right edge. Every other sheet was checked: its card border shows on all four sides and no ink touches an
    edge, so nothing else is cut. Section B-B, View C and Key specifications are never whole in the given frames; they are
    cut from the video at the moment they are whole (found by the card edges), scaled 1.5 x from 720 p, so slightly softer.
    The "Drawing CS-4L60 · n / 11" badge (a video overlay) is painted out of the Parts list sheet. The 3D preview and Build
    steps sheets are left out (not asked; the steps are in the chapter).
15. **The check** (1 body, 350 long, Ø110, 1113 cm³, reopens) is the video's result card and docs/V27-ADDITIONS.md; not
    re-measured in the Android app in this task.

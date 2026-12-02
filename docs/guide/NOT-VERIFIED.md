# User guide: what could not be pictured or verified

Guide: `docs/guide/SolidSketch_User_Guide.pdf` (26 pages, A4), built by `python3 docs/guide/build_guide.py` from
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

## Staging (debug builds only)
- Debug command `gm` in `EditorActivity.kt` (debug source set), plan `gm` in `scripts/emulator_check.sh`, workflow
  `.github/workflows/guide-main.yml` (push on `documentation` only; `build.yml` now ignores this branch).
- In guide scenes only, a debug flag hides the ⋮ menu's developer items (Sky mode on, Debug overlay, AI assistant).
- Partial reruns: scene ids in `scripts/guide_only` (empty = all scenes).

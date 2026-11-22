# M8 parity check (step 8.6, 2026-11-22, branch `step-8.5-restart`)

Scope (docs/M8-PLAN.md, 8.6): the M8 features against the web build v27 (`reference/solidsketch_v27.html`) and `docs/FEATURES.md`:
Fillet / Chamfer, Shell, STEP export. Method: every chip, slider, note and message of the web panels found by grep
(`chip('…'`, `slider('…'`, `toast('…'`, `el('span', 'note', …)`) and looked up in the APK sources; then the full host, JVM and
release suites; then the APK size. The phone session at the end is for the owner (no device here).

## 1. Fillet / Chamfer (web filletTools, APK 8.2 on Manifold)
| Web | APK | Note |
|---|---|---|
| Tap an edge → Fillet panel directly; Fillet / Chamfer / Auto | ✅ | Auto: "curved stroke = fillet · straight = chamfer" (same note) |
| Circular / Conic, slider "Shape (rho)", handle on the dashed arc ("or drag the small handle on the arc") | ✅ | |
| Chamfer: Equal distance / Two distances (slider "Distance 2", second arrow) / Distance + angle (slider "Angle °") | ✅ | |
| Options ⌃ / ⚙ fold, Deselect all, Apply, Cancel | ✅ | |
| Value pill → keypad, arrow drag | ✅ | |
| "Set a size first: drag the arrow or type a value", "Adjoining edge not blended." | ✅ | same texts |
| filPrefs (type, chamfer mode, second distance, angle, rho, options) kept for the next fillet in the session | ✅ | web keeps them in memory only, as here |
| Auto stroke rule | ≠ | mine: a stroke whose curve deviation is under 12 % is a chamfer; the web's exact rule not compared |

## 2. Shell (web shell / shellAny, APK 8.4)
| Web | APK | Note |
|---|---|---|
| Face panel chip "Shell", slider "Wall thickness", Apply / Cancel, toast "Shelled <name>" | ✅ | |
| Convex body: exact (hull planes trimmed); other bodies: level set (shellAny) | ✅ | host: convex exact, L-shape within 2 %, holed block within 3 % |
| "Set a wall thickness first", "The wall is too thick for this body", "Pick a flat outer face to open" | ✅ | same texts |

## 3. STEP export (not in the web build v27; APK 8.5)
| Item | APK | Note |
|---|---|---|
| ⋮ "Export STEP…", visible bodies, AP214, mm, one solid per body | ✅ | web only announces STEP; its export texts are followed |
| True surfaces where the 8.1 recovery finds them; filling surfaces for free-form blends; triangles otherwise | ✅ | toast says how many triangles |
| STEP import | ❌ | postponed by the owner |

## 4. Other rows checked
- FEATURES.md row "Fillet / Chamfer (Auto, Conic, Round/Sharp/Smooth)": Round / Sharp are the web's **Sweep** chips, Smooth is **Loft**,
  Automatic is **Line Type**; none is a fillet option. The row is corrected (Sweep / Loft / Line Type stay milestone 9).
- "Exact result" toast and the "Exact engine (beta)" menu switch: not in the APK by the M8 engine decision (Manifold primary, OCCT for
  the B-rep steps); no gap for M8.

## 5. Tests (2026-11-22, all on this branch at the commit of this file)
| Suite | Result |
|---|---|
| sscore host `scripts/host_tests.sh` | 151 / 151 |
| OCCT corpus mesh → B-rep → mesh `scripts/host_tests_occt.sh` (8.1) | 10 / 10 (box … crankshaft.ss) |
| OCCT fillet cases `scripts/host_tests_occt.sh fillet` (8.2 OCCT path) | 6 / 6 (incl. the "does not fit" refusal) |
| STEP write + read-back `scripts/host_tests_step.sh` (8.5) | 7 / 7 (table in PROGRESS.md / FEATURES.md) |
| JVM `testDebugUnitTest` | 44 / 44 |
| Release check `scripts/verify_release_no_bypass.sh` | OK |

## 6. APK size (re-measured, packaged from scratch)
| APK | Bytes | Note |
|---|---|---|
| debug arm64 (`dist/solidsketch-m8.6-parity-2026-11-22.apk`) | 78,832,091 | same as 8.5; +11,944 vs 8.4i |
| release (both ABIs) | 124,098,670 | carries OCCT + sscore for arm64 and x86_64 (≈ 53 MB each) although the release app (web shell) does not use them: see gap 5 |

## 7. Gaps, most important first
1. **Crankshaft fillet / chamfer session on a phone not done.** The M8 acceptance (plan 8.6) is one phone session: the crankshaft's
   fillet and chamfer steps, a shelled housing, STEP of both. Host covers each feature; the session itself needs the owner (section 8).
2. **No phone timings.** Fillet live preview, Apply, Shell and STEP export are measured only on the PC (e.g. crankshaft STEP 13.9 s).
   A mid-range phone is about 3 to 5 times slower.
3. **STEP of a heavily faceted body is huge and slow.** The M12 bolt's threads: 37,943 triangles → 96 MB in 51 s on the PC (minutes
   on a phone). No size warning before the export. Proposal (owner decides): warn above ~5,000 faceted triangles and offer Cancel.
4. **No Cancel for a long Fillet / Shell / STEP on the phone.** They run on a worker (the view keeps working) but cannot be stopped.
5. **Release APK carries unused native libraries** (124 MB for a web-shell app). For milestone 10: leave sscore / OCCT out of the
   release variant (or split per ABI), after checking the release check still passes.
6. **Auto stroke rule** (fillet vs chamfer from the stroke's shape) is mine; compare with the web's on the phone.
7. Milestone 9 items seen here, not M8: History "Edit a step + Rebuild" for Shell / Fillet; STEP import.

## 8. Phone session (owner), with `dist/solidsketch-m8.6-parity-2026-11-22.apk`
1. Open `crankshaft.ss` (⋮ → Open model). Note the volume in the top bar (about 1,112,579 mm³).
2. Tap one crank-web edge → Fillet → type 2.5 → Apply. Then a chamfer: tap an edge → Chamfer → Equal distance → type 1 → Apply.
   Note the time of each Apply and whether the preview follows the drag smoothly.
3. Tap a flat outer face of a box (Box tool, 40 × 30 × 20) → Shell → Wall thickness 2 → Apply. Expected toast "Shelled …";
   volume 24,000 − 36 × 26 × 18 = 7,152 mm³ if the top face is open.
4. ⋮ → Export STEP… for the crankshaft and for the shelled box (hide the other body each time in Items, so only one is exported).
   Note the time and the toast (true surfaces or how many triangles).
5. Open both .step files in FreeCAD: one solid each, mm, box size as in the app (crankshaft about 350 × 100 × 110).
6. Send: the times (steps 2–4), the toasts, FreeCAD's sizes, and anything that froze or looked wrong.

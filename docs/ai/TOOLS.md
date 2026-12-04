# Gemma's tools (owner 2026-12-04)

Every operation the app has is one of Gemma's tools. Each tool has a test in `app/src/testDebug/java/com/solidsketchapp/app/ai/AiToolsTest.kt`: the line goes through the same parser as the model's answers, runs on the app's own geometry (host JNI, the same sscore as the APK) and is checked by volume or box. Its grammar line reads back as the same call. Run:

```bash
bash scripts/host_jni.sh
bash scripts/gradlew.sh testDebugUnitTest --tests '*AiToolsTest*'
```

Result 2026-12-04: 32 of 32 pass.

| Tool | App operation | Arguments | What it does | Test |
|---|---|---|---|---|
| `createBox` | Box | w, d, h (mm), x, y, z (optional, base centre) | a new box w wide (X), d deep (Y), h high (Z) | createBox |
| `createBlock` | Box (typed extents) | x0, x1, y0, y1, z0, z1 (mm) | a new box from x0 to x1, y0 to y1, z0 to z1 (the extents a drawing gives) | createBlock |
| `createCylinder` | Cylinder | d, h (mm), x, y, z (optional, base centre) | a new upright cylinder of diameter d and height h | createCylinder |
| `createSphere` | Sphere | d (mm), x, y, z (optional, centre) | a new sphere of diameter d | createSphere |
| `move` | Move | body, dx, dy, dz (mm) | moves a body | move |
| `rotate` | Rotate | body, axis (x/y/z), deg | turns a body about its own centre | rotate |
| `combine` | Union / Subtract / Intersect | op (union/subtract/intersect), target, with | target op with; the result keeps the target's name, the \"with\" body is used up | combine |
| `shell` | Shell | body, t (mm) | hollows a body to wall thickness t (closed) | shell |
| `delete` | Delete | body | removes a body | delete |
| `listBodies` | (body list) |  | the bodies with their sizes | listBodies |
| `calc` | (numbers only) | expr (+ - * / ^ ( ), sqrt sin cos tan in degrees, pi) | the number of a sum: use it for EVERY value you would compute; copy the drawing's numbers into it | calc |
| `createPrism` | Polygon sketch + Extrude | sides (4/6/8), af (across flats, mm), h, x, y, z (optional, base centre) | a regular prism (hexagon heads and nuts: sides 6); corners on X | createPrism |
| `chamfer` | Chamfer (round edge of a face) | body, c (mm), edges (top/bottom/both), deg (optional, 45) | cuts the round edge of a face: a cone starting c inside the body's outline (c 0 + deg 30: the 30° chamfer of a hexagon head or nut) | chamfer |
| `thread` | Thread | body, d, pitch, length (mm), from (top/bottom), hand (r) | cuts an outer thread M d x pitch, length from that end (60° V) | thread |
| `keyway` | Keyway | body, b, t1, length, z (start) | cuts a keyway b wide and t1 deep into the +X side of a shaft along Z, from z to z + length | keyway |
| `subtractKeep` | Subtract, keep the tool body | target, with | target minus with, and \"with\" stays (tapping a nut with its bolt) | subtractKeep |
| `revolve` | Revolve | profile [[r,z],...] (closed outline, r >= 0), deg (optional, 360), x, y (optional, axis) | a new body: the outline turned about the vertical axis (shafts, pulleys, turned parts) | revolve, revolveHalf |
| `loft` | Loft | sections [[z,d] or [z,x1,y1,x2,y2,...],...] (bottom to top), x, y (optional, centre of the circles), smooth (optional, false) | a new body through the sections in order (a circle of d, or a closed outline, at each height z) | loftCircles, loftOutlines |
| `sweep` | Sweep | d (a round section) or profile [[u,v],...] (round the path's start, square to its first leg), path [[x,y,z],...], round (optional, corner radius) | a new body: the section carried along the path (pipes, handles, springs) | sweep, sweepProfile |
| `fillet` | Fillet | body, r (mm), edges (top/bottom/all) | rounds those edges of the body with radius r | fillet |
| `mirror` | Mirror | body, plane (x/y/z), at (mm) | the body joined with its mirror image across the plane x = at (or y, z) | mirror |
| `linearPattern` | Linear pattern (copies + union) | body, n, dx, dy, dz (mm, the step) | the body and n - 1 copies, each one step further, joined | linearPattern |
| `circularPattern` | Circular pattern (copies + union) | body, n, x, y (axis), deg (optional, 360) | the body and n - 1 copies turned about the vertical axis through x, y, equally spaced round deg, joined | circularPattern |
| `hexNut` | Nut (Chapter 4) | d, pitch, s, m, hole, chamfer (deg), x, y, z (optional: z = bottom face) | a finished hexagon nut m high with a drilled hole and both chamfers (tap it: subtractKeep target nut with the bolt) | hexNut |

Not tools yet: the crank tools (Phase 6), and the UI-only operations (face move / twist / bend, Sky). Fillet, chamfer and shell work on the Manifold mesh, as the app's own Fillet panel does; OCCT (STEP) is not used by the AI.
Each tool's own conversation (a map task) gets only that tool and calc (`AiAgent.systemFor`). The map conversation gets the whole list.

# Clay: shaping a body by a control cage, a lattice on a part, drawings to shape on (2026-12-27)

Owner, Dec 27: a second way to make the spacecraft, shaped like clay from a ball or a box, with tools in the spirit of 3ds Max
and Blender. All code, names and icons are our own.
Core: `sscore/src/clay_geom.hpp`, `clay.cpp`, `ss_clay.h` (native tests 1900-1904). App: `ClayTool.kt` (session), `ClayRules.kt`,
`SnapRules.kt`, `Underlay.kt`, `SsClay.kt`, panels and hooks in `EditorActivity.kt`. Emulator plans: `clay`, `clay-views`.
Host fitter: `tools/clay/`: `ship.cpp` (shapes every part and writes the steps), `measure.cpp` (mm, part by part, against the
drawing set), `start.cpp` (box, ball or cylinder for the hull), `build.py` (the replay `recipe.txt`), `fromss.py` (the bodies the
app saved, for `measure`). Emulator plan `clay-ship` replays the whole ship.
`film.py`: the same build as a film (`film.txt`, plan `clay-film`) and its steps (`steps.json`): every step numbered and explained, Clay steps touched on the
panel itself (`ClayHand.kt`, replay line `byhand 1 pace`; picks by number and many points at once stay commands), `note` a line under the caption, `fly` the view over ms.
`cut.py`: the film from that run (captions drawn again right to left, a pace per step, title cards, parts) and a picture of every step; `steps_pdf.py`: the steps as a PDF; `close_ups.py` + `book.py`: the same steps large, two pictures of the cage a page; `by_hand.py`: step 6 a point at a time, each arrow with its distance and the section before and after; `numbered.py`: the other steps, points numbered before and after, with a table of X, Y and Z distances; `map_book.py` tells a step as a map: the whole shape with its part boxed, the part with numbered squares, then each square with its table (own PDF writer `pdfbook.py`; the drawing as lines in `set/lines.json`, from `sheet_lines.py`).
`film-facts.json`: their words and measured numbers.

| Tool | Where | What it does |
|---|---|---|
| Clay | body panel | a cage of points round the body; the smooth body follows it live. Points / Edges / Faces by tap or frame; gizmo to move, turn, slide; typed place and size; scale per axis; soft selection; both sides at once; loop, ring, grow |
| Extrude, Inset | Clay, Faces | out for an engine, in for a hollow; Inset leaves the rim |
| Bridge | Clay, Faces | two places with as many points round them joined: a hole through |
| Add ring | Clay, Edges | a new ring across an edge at a typed place |
| Connect | Clay, Edges | new rings across the picked edges and all beside them: how many, pinched, slid; the numbers show live, OK or Back |
| Bevel | Clay, Faces | out or in and smaller or larger in one step, live |
| Outline | Clay, Faces | the picked faces' border larger or smaller in place |
| Hide cage | Clay | the smooth body alone against the drawings |
| Round / Firm / Sharp | Clay, Edges | how sharp the smooth body stays there |
| Divide all | Clay | four times the points; a smoothed body stays exactly as it was |
| Relax | Clay | the lines even out along the surface, the shape stays |
| Snap to Plan / Front / Side | Clay | the picked points move until the smooth body itself passes through the drawing's nearest line |
| Lattice on a part | Lattice deform, or Lattice here in Clay | only the framed part follows the 3 x 3 x 3 box, softly at its border; nothing outside moves |
| Views | sketch panel, Clay | up to 8 drawings (picture or PDF page) on Plan, Front, Side: scale 1 : n, a known length by two taps, origin by a tap, see-through ink over the bodies seen square on |

Kept in the .ss file: a body's `clay` field (cage and smooth level; read only when the body still has that shape) and the
document's `underlays`. One undo step per Apply; inside a session Undo takes its own steps back first.

Replay lines (test commands `clay`, `part`, `views`): the word lists are beside each command in `EditorActivity.testCommand`
and in `ClayTool.command`.

Measuring what the app saved: `fromss.py <file.ss> <folder>`; `rims.py <drawing set> <folder>` (edges of every opening and seam on its outline; writes
holes.txt); the hull and canopy as they were before their openings go in `<folder>/plain/`; `measure <folder> <targets> more`. `tint` + `page.py`: the results page.

By touch: `touch.py` writes `touch.txt` (plan `clay-touch`): one station near the tail shaped by a finger. The start is replayed; from `touch on` the words in
`TouchReel.kt` only send touches at the window's root (frame, arrow pull, tap, two-finger zoom), and the dot shows only while a finger is down. `touch where` logs the points.
Drawing order: the drawings use their own GL program, so the overlay after them sets `flatProgram` again; without that no cage, point or gizmo showed
while a drawing was laid out (found by the touch clip; the clay-film run was recorded that way).

The new film: `map_film.py <points> <replay> <work> <step>` writes `map-film.txt` (plan `clay-map`) and the captions; `map_cut.py` cuts it. Its words: `clay glide ms p x y z ...` (as `put`, but the
points are seen going there), `zone x0 y0 z0 x1 y1 z1 words` / `zone off` (a box round the part), `ui-panel 0|1` (no panel while nothing is touched), `ui-views 0|1` (0: a drawing shows only square on),
`flat top|front|side` (square on, no perspective). After a glide a red spot and line show where each point was. Seen from far the cage's points shrink with its edges. They are typed moves, and the captions say so.

## The film by hand
Owner 2026-12-28: every point moved by touch, none by a recorded move. `tools/clay/map_touch.py <points> <replay> <work> 115` cuts the build into parts of about 115 minutes (`hand/<part>.txt`, `.json`), `... step 6` makes one step (`hand/s6.txt`). Plan `clay-hand-<part>` films one; the job `cut-film` captions it (`map_touch_cut.py`) and pushes it to the branch `clay-film-<run>`.
Words (`HandShaper.kt`): `touch shape <first number> <of> p x y z ...` turns the view square on, taps each point, pulls its X, Y and Z arrows to the pink ring and taps it again to let go; `touch loops|pick ...` taps faces (numbers) or edges (pairs of points), `loops` one edge of each loop before the Loop button. The log says `worst axis`, `LEFT [...]` for points not placed and `UNTOUCHED n` for picks made by number. A point hidden behind others is taken in a corner view that shows it alone, then the view turns with it in hand; the closest views go up to 300 dp/mm. Undo in Clay keeps point numbers only (200 built cages ran out of memory), and `Cage(data, like)` shares faces and edges while points move.
An arrow's step in Clay: 0.1 mm, 0.05 from 10 dp a mm on, 0.01 from 20 dp a mm on.

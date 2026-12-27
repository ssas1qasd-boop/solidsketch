"""The touch clip (docs/CLAY.md "By touch"): one station of the hull near the tail shaped by a finger. The start (the drawings, the ball
stretched to the hull's size, its middle line sharp) is the film's own steps 1-5; from "touch on" everything is a touch."""
import os
D = os.path.dirname(os.path.abspath(__file__))
film = open(os.path.join(D, "film.txt"), encoding="utf-8").read().split("\n")
out, stop = ["byhand 0"], next(i for i, l in enumerate(film) if l.startswith("say 6/"))
for l in film[:stop]:
    if l and l.split(" ")[0] not in ("say", "note", "byhand", "fly", "wait"): out.append(l)
STATION = "touch where 232 214 196 178 33 32 52 70 88 250 268 286 34 35 53 71 89"
X0, X1 = 236.9, 259.9
def frame(z0, z1): return f"touch frame {X0} 0 {z1} {X1} 0 {z0} 900"
# VIEW looks at the hull's middle (x 150) and keeps the distance, so the station is off the screen: two fingers slide it in, then zoom
SEE_FRONT = ["chip VIEW", "wait 450", "chip Front", "wait 700", "touch pinch 180 0 8 1 100 505", "wait 200", "touch pinch 248 0 8 2.15 215 505"]
SEE_TOP = ["chip VIEW", "wait 450", "chip Top", "wait 700", "touch pinch 180 0 5 1 100 380", "wait 200", "touch pinch 252 -55 5 2.15 215 520"]
OUT = "touch pinch 248 {} 8 0.465 330 505"
out += ["clay points", "clay none", "fly -80.9 -302.2 179.9 150 0 -30 45 900", "wait 1500", "fold 1", "wait 400", STATION, "touch on", "wait 2200",
  "mark front", *SEE_FRONT, "wait 600",
  "mark all", "chip Frame", frame(-24, 39), "wait 900",
  "mark width", "chip Size Y*", "keys 168", "fold 1", "wait 900",
  "mark middle", "chip Deselect", frame(4.7, 9.7), "wait 300", "chip Z *", "keys 1", "wait 900",
  "mark top", "chip Deselect", frame(9.8, 36), "wait 300", "touch pull z -6 1900", "wait 700",
  "mark shoulder", "chip Deselect", frame(4, 25.1), "wait 300", "touch pull z -4 1500", "wait 700",
  "mark bottom", "chip Deselect", frame(-20.5, -1), "wait 300", "touch pull z 4 1500", "wait 500",
  "chip Deselect", frame(-20.5, -8), "wait 300", "touch pull z 2.6 1300", "wait 700",
  "chip Deselect", STATION,
  "mark edge", OUT.format(0), *SEE_TOP, "wait 500", "touch frame 252 -87 5 263 -83.6 5 700", "wait 400", "touch pull y -4 1700", "wait 600",
  "mark snap", "chip Snap to Plan", "keys 2", "wait 1300", STATION,
  "mark snapfront", "chip Deselect", "touch tap 258.23 0 26.85", "wait 500", OUT.format(-55), *SEE_FRONT, "wait 300", "chip Snap to Front", "keys 2", "wait 1500", STATION,
  "mark one", "chip Deselect", "chip Frame", "wait 500", "touch point 286", "wait 900", "touch pull z -7 2000", "wait 900", STATION,
  "mark two", "chip Deselect", "wait 300", "touch point 33", "wait 300", "touch point 32", "wait 900", "touch pull z 7 2000", "wait 900", STATION,
  "mark views", "chip Deselect", "chip Frame", frame(-24, 39), "wait 300", OUT.format(0), "chip VIEW", "wait 450", "chip Isometric (default)", "wait 700", "touch pinch 248 -60 5 1.6 230 510", "wait 2200",
  "touch pinch 248 -60 5 0.33 330 560", "chip VIEW", "wait 450", "chip Top", "wait 2000", "chip VIEW", "wait 450", "chip Right (Side)", "wait 2000", "chip VIEW", "wait 450", "chip Isometric (default)", "wait 1500",
  "mark apply", "chip Frame", "chip Apply", "wait 2500", "touch off", "hide"]
open(os.path.join(D, "touch.txt"), "w", encoding="utf-8").write("\n".join(out) + "\n")
print(len(out), "lines")

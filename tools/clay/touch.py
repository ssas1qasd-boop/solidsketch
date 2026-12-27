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
SEE_FRONT = ["chip VIEW", "chip Front", "wait 700", "touch pinch 248 0 8 2.3 215 505"]
SEE_TOP = ["chip VIEW", "chip Top", "wait 700", "touch pinch 252 -55 5 2.3 215 520"]
OUT = "touch pinch 248 {} 8 0.435 330 505"  # VIEW turns round the body's middle and keeps the distance: out first
out += ["clay points", "clay none", "fold 1", "fly -421.746 -749.410 439.071 127.967 -29.785 -60.668 45 900", "wait 500", STATION, "touch on", "wait 1500",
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
  "mark views", "chip Deselect", "chip Frame", OUT.format(0), "chip VIEW", "chip Isometric (default)", "wait 1500", "chip VIEW", "chip Top", "wait 1500", "chip VIEW", "chip Right (Side)", "wait 1500", "chip VIEW", "chip Isometric (default)", "wait 1000",
  "mark apply", "chip Apply", "wait 2500", "touch off", "hide"]
open(os.path.join(D, "touch.txt"), "w", encoding="utf-8").write("\n".join(out) + "\n")
print(len(out), "lines")

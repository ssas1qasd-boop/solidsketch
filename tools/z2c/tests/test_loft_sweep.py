"""convert.py: loft and sweep as Gemma's loft / sweep calls (owner 2026-12-04: sweep was 0 and loft 65 of 16,000; Workplane.loft
calls the free loft(), which was not traced). Each case runs a small CadQuery program and checks the calls.
Run with the CadQuery venv: build/z2c/venv/bin/python -I tools/z2c/tests/test_loft_sweep.py"""
import math, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import convert

ok = 0


def run(code):
    return convert.convert({"uuid": "t", "split": "train", "ops": [], "code": "import cadquery as cq\n" + code})


def refused(code, why):
    try: run(code)
    except convert.Unsupported as e:
        assert why in str(e), e; return
    raise AssertionError("not refused: " + code)


# loft: a 20 x 10 rectangle at z 0 to a circle of d 8 at z 15 (two sections: straight)
r = run("result = cq.Workplane('XY').rect(20, 10).workplane(offset=15).circle(4).loft()")
c = r["calls"]; assert len(c) == 1 and c[0]["tool"] == "loft", c
s = c[0]["sections"]; assert s[0][0] == 0 and s[1] == [15, 8] and c[0]["x"] == 0 and c[0]["y"] == 0 and c[0]["smooth"] is False, c
assert sorted(zip(s[0][1::2], s[0][2::2])) == [(-10, -5), (-10, 5), (10, -5), (10, 5)], s[0]; ok += 1

# loft through three circles, not ruled: smooth; moved by (5, 0, 2)
r = run("result = cq.Workplane('XY').circle(5).workplane(offset=10).circle(3).workplane(offset=10).circle(6).loft().translate((5, 0, 2))")
c = r["calls"][0]; assert c["sections"] == [[2, 10], [12, 6], [22, 12]] and c["x"] == 5 and c["smooth"] is True, c; ok += 1

refused("result = cq.Workplane('YZ').rect(4, 4).workplane(offset=10).circle(2).loft()", "a loft not along Z"); ok += 1

# sweep: a circle of d 4 along a straight path up Z
r = run("path = cq.Workplane('XZ').lineTo(0, 10)\nresult = cq.Workplane('XY').circle(2).sweep(path)")
assert r["calls"] == [{"tool": "sweep", "d": 4, "path": [[0, 0, 0], [0, 0, 10]], "round": 0}], r["calls"]; ok += 1

# a bent pipe: lines with a fillet of 5 at the corner -> the corner points and round 5
r = run("path = cq.Wire.makePolygon([cq.Vector(0, 0, 0), cq.Vector(0, 0, 20), cq.Vector(20, 0, 20)]).fillet(5)\n"
        "result = cq.Workplane('XY').circle(2).sweep(cq.Workplane().add(path))")
assert r["calls"] == [{"tool": "sweep", "d": 4, "path": [[0, 0, 0], [0, 0, 20], [20, 0, 20]], "round": 5}], r["calls"]; ok += 1

# a tube (a ring section): two sweeps, the inner cut from the outer
r = run("path = cq.Workplane('XZ').lineTo(0, 10)\nresult = cq.Workplane('XY').circle(3).circle(2).sweep(path)")
assert [x["tool"] for x in r["calls"]] == ["sweep", "sweep", "combine"] and r["calls"][1]["d"] == 4, r["calls"]
assert r["calls"][2] == {"tool": "combine", "op": "subtract", "target": "Sweep 1", "with": "Sweep 2"}, r["calls"]; ok += 1

# a 4 x 2 rectangle section: (u, v) points in the app's frame at the path start (path up Z: u = -Y, v = +X)
r = run("path = cq.Workplane('XZ').lineTo(0, 10)\nresult = cq.Workplane('XY').rect(4, 2).sweep(path)")
c = r["calls"][0]; assert c["tool"] == "sweep" and "d" not in c, c
assert sorted(map(tuple, c["profile"])) == [(-1, -2), (-1, 2), (1, -2), (1, 2)], c["profile"]; ok += 1

# moved: the same sweep 5 along X
r = run("path = cq.Workplane('XZ').lineTo(0, 10)\nresult = cq.Workplane('XY').circle(2).sweep(path).translate((5, 0, 0))")
assert r["calls"][0]["path"] == [[5, 0, 0], [5, 0, 10]], r["calls"]; ok += 1

# a single arc of 90 deg, radius 20 (a block bent round): its two end tangents' corner and round 20 (exact, 3 points)
r = run("path = cq.Workplane('XY').radiusArc((20, 20), 20).wire()\nresult = cq.Workplane('XZ').rect(4, 2).sweep(path)")
c = r["calls"][0]; assert c["round"] == 20 and len(c["path"]) == 3, c
assert c["path"][0] == [0, 0, 0] and c["path"][2] == [20, 20, 0] and c["path"][1] == [0, 20, 0], c; ok += 1

# a half circle (180 deg) is split in two: 4 points, round 10
r = run("path = cq.Workplane('XY').radiusArc((20, 0), 10).wire()\nresult = cq.Workplane('XZ').circle(1).sweep(path)")
c = r["calls"][0]; assert c["round"] == 10 and len(c["path"]) == 4, c; ok += 1

refused("path = cq.Workplane('XZ').lineTo(0, 10)\nresult = cq.Workplane('XY').workplane(offset=3).circle(2).sweep(path)",
        "a sweep section away from the path start"); ok += 1
print(f"loft / sweep: {ok}/{ok}")

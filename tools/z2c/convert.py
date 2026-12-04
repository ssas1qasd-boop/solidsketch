#!/usr/bin/env python3
"""Zero-to-CAD -> our tool calls (docs/ai/ZERO-TO-CAD.md). Runs each CadQuery program with the real kernel and traces it at
the kernel level (Solid.makeBox / makeCylinder / makeSphere / extrudeLinear / revolve, Shape.fuse / cut / intersect,
fillet / shell, moves). Every solid is a node; the final solid's nodes are written out as our calls in world numbers,
named as the app's host names new bodies ("<Kind> <n>", one counter). A sample with an operation we cannot say exactly is
dropped with its reason. Out: <out>/<uuid>.json {uuid, split, ops, calls, truth {volume, bbox, bodies}} and
<out>/convert.md (counts and reasons).
Usage (CadQuery venv, scripts/fetch_zero2cad.sh): python -I tools/z2c/convert.py build/z2c/select.jsonl build/z2c/conv [limit]"""
import glob, json, math, multiprocessing as mp, os, sys, traceback
from collections import Counter

TOL = 1e-6


class Unsupported(Exception):
    pass


def r6(v):
    v = round(float(v), 3)   # the grammar takes 3 decimals
    return 0.0 if v == 0 else (int(v) if v == int(v) else v)


# ---- nodes: how a solid was made ----
class Node:
    """kind: prim (calls in world numbers, kind for the name) | bool (op, a, b) | fillet (child, r, edges) |
    shell (child, t) | xf (child, 4x4 row-major)."""
    def __init__(self, kind, **k): self.kind = kind; self.__dict__.update(k)


def install(cq):
    from cadquery.occ_impl import shapes as S
    reg = {}  # hash -> Node

    def key(s): return s.hashCode() if hasattr(s, "hashCode") else hash(s)

    def node(s):
        n = reg.get(key(s))
        if n is None and hasattr(s, "Solids"):
            # a wrapper round known solids (findSolid's compound, a cast): its solids' nodes
            sol = [x for x in s.Solids() if key(x) != key(s)]
            ns = [reg.get(key(x)) for x in sol]
            if sol and all(ns): n = ns[0] if len(ns) == 1 else Node("group", items=ns)
        if n is None: raise Unsupported(f"a solid made by an operation we do not trace ({type(s).__name__})")
        return n

    def put(s, n):
        reg[key(s)] = n
        try:   # a result compound holding one solid: that solid is the same body
            sol = s.Solids() if hasattr(s, "Solids") else []
            if len(sol) == 1: reg[key(sol[0])] = n
        except Exception: pass
        return s

    def vec(v): return [float(v.x), float(v.y), float(v.z)]

    def axis_of(d):
        d = vec(d); a = [abs(c) for c in d]; i = a.index(max(a))
        if abs(a[i] - 1) > 1e-9 or sum(a) - a[i] > 1e-9: return None, 0
        return "xyz"[i], (1 if d[i] > 0 else -1)

    o_box = S.Solid.makeBox.__func__
    def makeBox(cls, length, width, height, pnt=S.Vector(0, 0, 0), dir=S.Vector(0, 0, 1)):
        s = o_box(cls, length, width, height, pnt, dir)
        ax, sg = axis_of(dir)
        if ax != "z" or sg < 0: raise Unsupported("a box not along +Z")
        p = vec(pnt)
        return put(s, Node("prim", kindname="Box", calls=[{"tool": "createBlock", "x0": p[0], "x1": p[0] + length, "y0": p[1], "y1": p[1] + width, "z0": p[2], "z1": p[2] + height}]))
    S.Solid.makeBox = classmethod(makeBox)

    o_cyl = S.Solid.makeCylinder.__func__
    def makeCylinder(cls, radius, height, pnt=S.Vector(0, 0, 0), dir=S.Vector(0, 0, 1), angleDegrees=360):
        s = o_cyl(cls, radius, height, pnt, dir, angleDegrees)
        if abs(angleDegrees - 360) > 1e-9: raise Unsupported("a part cylinder")
        ax, sg = axis_of(dir); p = vec(pnt)
        if ax == "z":
            z = p[2] if sg > 0 else p[2] - height
            return put(s, Node("prim", kindname="Cylinder", calls=[{"tool": "createCylinder", "d": 2 * radius, "h": height, "x": p[0], "y": p[1], "z": z}]))
        if ax is None: raise Unsupported("a cylinder on a slanted axis")
        n = [0.0, 0.0, 0.0]; n["xyz".index(ax)] = 1.0
        u, v = plane_uv(n); o = [n[k] * p["xyz".index(ax)] for k in range(3)]
        cu, cv = dot(sub(p, o), u), dot(sub(p, o), v)
        a, b = (0, height) if sg > 0 else (-height, 0)
        return put(s, Node("prim", kindname="Extrude", calls=[{"tool": "sketchExtrude", "origin": o, "u": u, "v": v, "lines": [], "circles": [[cu, cv, radius]], "arcs": [], "from": a, "to": b, "op": "new"}]))
    S.Solid.makeCylinder = classmethod(makeCylinder)

    o_sph = S.Solid.makeSphere.__func__
    def makeSphere(cls, radius, pnt=S.Vector(0, 0, 0), dir=S.Vector(0, 0, 1), angleDegrees1=0, angleDegrees2=90, angleDegrees3=360):
        s = o_sph(cls, radius, pnt, dir, angleDegrees1, angleDegrees2, angleDegrees3)
        if (angleDegrees1, angleDegrees2, angleDegrees3) != (-90, 90, 360): raise Unsupported("a part sphere")
        p = vec(pnt)
        return put(s, Node("prim", kindname="Sphere", calls=[{"tool": "createSphere", "d": 2 * radius, "x": p[0], "y": p[1], "z": p[2]}]))
    S.Solid.makeSphere = classmethod(makeSphere)

    o_cone = S.Solid.makeCone.__func__
    def makeCone(cls, radius1, radius2, height, pnt=S.Vector(0, 0, 0), dir=S.Vector(0, 0, 1), angleDegrees=360):
        s = o_cone(cls, radius1, radius2, height, pnt, dir, angleDegrees)
        if abs(angleDegrees - 360) > 1e-9: raise Unsupported("a part cone")
        return put(s, Node("prim", kindname="Revolve", calls=[cone_call(radius1, radius2, height, vec(pnt), vec(dir))]))
    S.Solid.makeCone = classmethod(makeCone)

    o_ext = S.Solid.extrudeLinear.__func__
    def extrudeLinear(cls, *a, **k):
        s = o_ext(cls, *a, **k)
        if k.get("taper", 0) or (len(a) >= 3 and not isinstance(a[2], S.Vector) and a[-1] not in (0, None) and isinstance(a[-1], (int, float))):
            raise Unsupported("a tapered extrude")
        if isinstance(a[0], S.Face): face, vn = a[0], a[1]
        else: face, vn = S.Face.makeFromWires(a[0], list(a[1])), a[2]
        return put(s, Node("prim", kindname="Extrude", calls=[extrude_call(face, vn)]))
    S.Solid.extrudeLinear = classmethod(extrudeLinear)

    o_rev = S.Solid.revolve.__func__
    def revolve(cls, *a, **k):
        s = o_rev(cls, *a, **k)
        if isinstance(a[0], S.Face): face, ang, p0, p1 = a[0], a[1], a[2], a[3]
        else: face, ang, p0, p1 = S.Face.makeFromWires(a[0], list(a[1])), a[2], a[3], a[4]
        return put(s, Node("prim", kindname="Revolve", calls=[revolve_call(face, ang, vec(p0), vec(p1))]))
    S.Solid.revolve = classmethod(revolve)

    # loft: Workplane.loft calls the free loft() (cadquery.cq imports it); Solid.makeLoft is the older way in
    o_loft = S.loft
    def loft(s, cap=False, ruled=False, *a, **k):
        r = o_loft(s, cap, ruled, *a, **k)
        if not cap: raise Unsupported("a loft left open (no caps)")
        return put(r, Node("prim", kindname="Loft", calls=[loft_call(list(s), ruled)]))
    S.loft = loft; sys.modules["cadquery.cq"].loft = loft
    o_mloft = S.Solid.makeLoft.__func__
    def makeLoft(cls, listOfWire, ruled=False):
        r = o_mloft(cls, listOfWire, ruled)
        return put(r, Node("prim", kindname="Loft", calls=[loft_call(list(listOfWire), ruled)]))
    S.Solid.makeLoft = classmethod(makeLoft)

    # sweep: each wire on its own (CadQuery cuts the inner sweeps from the outer one: here a combine subtract)
    o_sweep = S.Solid.sweep.__func__
    def sweep(cls, *a, **k):
        if isinstance(a[0], S.Face): outer, inner, rest = a[0].outerWire(), a[0].innerWires(), list(a[1:])
        else: outer, inner, rest = a[0], list(a[1]), list(a[2:])
        names = ["path", "makeSolid", "isFrenet", "mode", "transitionMode"]; opt = dict(zip(names, rest)); opt.update(k)
        if not opt.get("makeSolid", True): raise Unsupported("a sweep that makes a shell")
        if opt.get("mode") is not None: raise Unsupported("a sweep with a fixed normal or a second path")
        path = cls._toWire(opt["path"]) if hasattr(cls, "_toWire") else opt["path"]
        def one(w):
            q = o_sweep(cls, w, [], *rest, **k)
            return put(q, Node("prim", kindname="Sweep", calls=[sweep_call(w, path)]))
        r = one(outer)
        return r.cut(*[one(w) for w in inner]) if inner else r
    S.Solid.sweep = classmethod(sweep)

    for name in ("extrudeLinearWithRotation", "makeTorus", "makeWedge", "sweep_multi"):
        if hasattr(S.Solid, name):
            orig = getattr(S.Solid, name).__func__
            def bad(cls, *a, _n=name, _o=orig, **k):
                raise Unsupported(f"{_n} (not converted yet)")
            setattr(S.Solid, name, classmethod(bad))

    def boolop(opname, ours, cls=S.Shape):
        o = cls.__dict__[opname]
        def f(self, *others, **k):
            r = o(self, *others, **k)
            def flat(n): return [z for it in n.items for z in flat(it)] if n.kind == "group" else [n]
            first = flat(node(self)); n = first[0]
            for z in first[1:]: n = Node("bool", op="union", a=n, b=z)   # a group's solids are one body
            for x in others:
                for z in flat(node(x)): n = Node("bool", op=ours, a=n, b=z)
            return put(r, n)
        setattr(cls, opname, f)
    for cls in (S.Shape, S.Compound):   # Compound has its own fuse / cut / intersect
        boolop("fuse", "union", cls); boolop("cut", "subtract", cls); boolop("intersect", "intersect", cls)

    o_fil = S.Mixin3D.fillet
    def fillet(self, radius, edgeList):
        r = o_fil(self, radius, edgeList)
        return put(r, Node("fillet", a=node(self), r=radius, edges=edge_class(self, edgeList)))
    S.Mixin3D.fillet = fillet

    o_ch = S.Mixin3D.chamfer
    def chamfer(self, length, length2, edgeList):
        r = o_ch(self, length, length2, edgeList)
        if length2 is not None and abs(length2 - length) > 1e-9: raise Unsupported("a chamfer with two lengths")
        return put(r, Node("chamfer", a=node(self), r=length, edges=edge_class(self, edgeList)))
    S.Mixin3D.chamfer = chamfer

    o_shell = S.Mixin3D.hollow   # CadQuery 2.8: Workplane.shell -> Solid.hollow(faces, thickness, ...)
    def shell(self, faceList, thickness, *a, **k):
        r = o_shell(self, faceList, thickness, *a, **k)
        if list(faceList or []): raise Unsupported("a shell with open faces (not converted yet)")
        if thickness > 0: raise Unsupported("a shell outwards")
        return put(r, Node("shell", a=node(self), t=-thickness))
    S.Mixin3D.hollow = shell

    # moves: the same solid placed elsewhere
    def mover(name):
        o = getattr(S.Shape, name)
        def f(self, *a, **k):
            r = o(self, *a, **k)
            if key(r) == key(self) or r is self: return r
            try: n = node(self)
            except Unsupported: return r
            m = matrix_between(self, r)
            return put(r, Node("xf", a=n, m=m))
        setattr(S.Shape, name, f)
    for name in ("moved", "located"):
        mover(name)
    from OCP.gp import gp_Trsf, gp_Vec, gp_Ax1, gp_Pnt, gp_Dir
    def keep(name):   # the same solid as a new OCC object
        o = getattr(S.Shape, name)
        def f(self, *a, **k):
            r = o(self, *a, **k)
            try: return put(r, node(self))
            except Unsupported: return r
        setattr(S.Shape, name, f)
    for name in ("clean", "fix"): keep(name)
    o_tr = S.Shape.translate
    def translate(self, vector):
        r = o_tr(self, vector)
        try: n = node(self)
        except Unsupported: return r
        v = S.Vector(vector); t = gp_Trsf(); t.SetTranslation(gp_Vec(v.x, v.y, v.z))
        return put(r, Node("xf", a=n, m=[[t.Value(i, j) for j in range(1, 5)] for i in range(1, 4)]))
    S.Shape.translate = translate
    o_rot = S.Shape.rotate
    def rotate(self, startVector, endVector, angleDegrees):
        r = o_rot(self, startVector, endVector, angleDegrees)
        try: n = node(self)
        except Unsupported: return r
        a = S.Vector(startVector); b = S.Vector(endVector); t = gp_Trsf()
        t.SetRotation(gp_Ax1(gp_Pnt(a.x, a.y, a.z), gp_Dir(b.x - a.x, b.y - a.y, b.z - a.z)), math.radians(angleDegrees))
        return put(r, Node("xf", a=n, m=[[t.Value(i, j) for j in range(1, 5)] for i in range(1, 4)]))
    S.Shape.rotate = rotate
    o_mir = S.Shape.mirror
    def mirror(self, mirrorPlane="XY", basePointVector=(0, 0, 0)):
        r = o_mir(self, mirrorPlane, basePointVector)
        try: n = node(self)
        except Unsupported: return r
        nv = {"XY": (0, 0, 1), "YX": (0, 0, 1), "XZ": (0, 1, 0), "ZX": (0, 1, 0), "YZ": (1, 0, 0), "ZY": (1, 0, 0)}.get(mirrorPlane) \
            if isinstance(mirrorPlane, str) else S.Vector(mirrorPlane).toTuple()
        ax, sg = axis_of(S.Vector(*nv)); b = S.Vector(basePointVector)
        if ax is None: raise Unsupported("a mirror across a slanted plane")
        return put(r, Node("mirrored", a=n, plane=ax, at=[b.x, b.y, b.z]["xyz".index(ax)]))
    S.Shape.mirror = mirror
    o_copy = S.Shape.copy
    def copy(self, *a, **k):
        r = o_copy(self, *a, **k)
        try: return put(r, node(self))   # the same solid, new OCC object
        except Unsupported: return r
    S.Shape.copy = copy
    o_tf = S.Shape.transformShape
    def transformShape(self, tMatrix):
        r = o_tf(self, tMatrix)
        try: n = node(self)
        except Unsupported: return r
        v = tMatrix.wrapped  # gp_GTrsf / gp_Trsf
        m = [[v.Value(i, j) for j in range(1, 5)] for i in range(1, 4)]
        return put(r, Node("xf", a=n, m=m))
    S.Shape.transformShape = transformShape
    o_cmp = S.Compound.makeCompound.__func__
    def makeCompound(cls, listOfShapes):
        items = list(listOfShapes); r = o_cmp(cls, items)
        try: return put(r, Node("group", items=[node(x) for x in items]))
        except Unsupported: return r
    S.Compound.makeCompound = classmethod(makeCompound)
    # in-place moves keep the hash changing: re-register
    for name in ("move", "locate"):
        o = getattr(S.Shape, name)
        def f(self, *a, _o=o, **k):
            try: n = node(self)
            except Unsupported: n = None
            before = self.wrapped.Location().Transformation() if n else None
            r = _o(self, *a, **k)
            if n: put(self, Node("xf", a=n, m=trsf_delta(before, self.wrapped.Location().Transformation())))
            return r
        setattr(S.Shape, name, f)
    # a cast (new Python object, same OCC shape) keeps its node
    o_cast = S.Shape.cast.__func__
    def cast(cls, obj, *a, **k):
        r = o_cast(cls, obj, *a, **k)
        return r
    S.Shape.cast = classmethod(cast)
    return reg, node


# ---- small vector maths ----
def sub(a, b): return [a[i] - b[i] for i in range(3)]
def dot(a, b): return sum(a[i] * b[i] for i in range(3))
def cross(a, b): return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
def unit(a):
    l = math.sqrt(dot(a, a)); return [c / l for c in a]


def plane_uv(n):
    """u, v with u x v = n: u is the world axis most square to n (X first)."""
    for ax in ([1, 0, 0], [0, 1, 0], [0, 0, 1]):
        if abs(dot(ax, n)) < 1 - 1e-9:
            u = unit(sub(ax, [n[k] * dot(ax, n) for k in range(3)])); return u, cross(n, u)


def simplify(pts, tol):
    """Douglas-Peucker: the fewest of pts whose polyline stays within tol of all of them (ends kept)."""
    if len(pts) < 3: return pts
    a, b = pts[0], pts[-1]; dx, dy = b[0] - a[0], b[1] - a[1]; L = math.hypot(dx, dy)
    def dist(p): return math.hypot(p[0] - a[0], p[1] - a[1]) if L < 1e-12 else abs(dx * (p[1] - a[1]) - dy * (p[0] - a[0])) / L
    i, dm = max(((i, dist(p)) for i, p in enumerate(pts[1:-1], 1)), key=lambda t: t[1])
    if dm <= tol: return [a, b]
    return simplify(pts[:i + 1], tol)[:-1] + simplify(pts[i:], tol)


def extrude_call(face, vn):
    from cadquery.occ_impl.shapes import Vector
    if face.geomType() != "PLANE": raise Unsupported("an extrude of a curved face")
    n = unit([float(c) for c in face.normalAt().toTuple()]); d = [float(vn.x), float(vn.y), float(vn.z)]
    L = math.sqrt(dot(d, d))
    if L < 1e-9 or abs(abs(dot(unit(d), n)) - 1) > 1e-9: raise Unsupported("an extrude not square to its sketch")
    u, v = plane_uv(n); p0 = [float(c) for c in face.Center().toTuple()]
    o = [n[k] * dot(p0, n) for k in range(3)]
    lines, circles, arcs = [], [], []
    for e in face.Edges():
        t = e.geomType()
        a3 = [float(c) for c in e.startPoint().toTuple()]; b3 = [float(c) for c in e.endPoint().toTuple()]
        a = (dot(sub(a3, o), u), dot(sub(a3, o), v)); b = (dot(sub(b3, o), u), dot(sub(b3, o), v))
        if t == "LINE": lines.append([a[0], a[1], b[0], b[1]])
        elif t == "CIRCLE":
            c3 = [float(c) for c in e.arcCenter().toTuple()]; c = (dot(sub(c3, o), u), dot(sub(c3, o), v)); r = e.radius()
            if e.IsClosed(): circles.append([c[0], c[1], r])
            else:
                m3 = [float(q) for q in e.positionAt(0.5).toTuple()]; m = (dot(sub(m3, o), u), dot(sub(m3, o), v))
                a0 = math.atan2(a[1] - c[1], a[0] - c[0]); am = math.atan2(m[1] - c[1], m[0] - c[0]); b0 = math.atan2(b[1] - c[1], b[0] - c[0])
                ccw = (am - a0) % (2 * math.pi) < (b0 - a0) % (2 * math.pi) or abs((b0 - a0) % (2 * math.pi)) < 1e-12
                sweep = math.degrees((b0 - a0) % (2 * math.pi)) if ccw else -math.degrees((a0 - b0) % (2 * math.pi))
                arcs.append([a[0], a[1], b[0], b[1], c[0], c[1], sweep])
        else:   # a spline or an ellipse: a polyline within 0.05 % of the sketch's size (Douglas-Peucker on 200 points)
            bb = face.BoundingBox(); tol = max(1e-3, 5e-4 * bb.DiagonalLength)
            pts = [(dot(sub(list(q.toTuple()), o), u), dot(sub(list(q.toTuple()), o), v)) for q in (e.positionAt(i / 200) for i in range(201))]
            keep = simplify(pts, tol)
            for i in range(len(keep) - 1): lines.append([keep[i][0], keep[i][1], keep[i + 1][0], keep[i + 1][1]])
    # an outline with one gap (CadQuery's spline() does not start at the pen): closed by a line. OCC's own face from it
    # is not always that, so the factory's volume check (CadQuery's volume ± 0.5 %) drops the ones that differ. More gaps: dropped.
    ends = Counter()
    for l in lines: ends[(round(l[0], 6), round(l[1], 6))] += 1; ends[(round(l[2], 6), round(l[3], 6))] += 1
    for a in arcs: ends[(round(a[0], 6), round(a[1], 6))] += 1; ends[(round(a[2], 6), round(a[3], 6))] += 1
    odd = [p for p, k in ends.items() if k % 2]
    if len(odd) == 2: lines.append([odd[0][0], odd[0][1], odd[1][0], odd[1][1]])
    elif odd: raise Unsupported("a sketch outline with several gaps")
    to = L if dot(d, n) > 0 else -L
    return {"tool": "sketchExtrude", "origin": o, "u": u, "v": v, "lines": lines, "circles": circles, "arcs": arcs,
            "from": min(0, to), "to": max(0, to), "op": "new"}


def edge_points(e):
    """An edge as points from its start to its end: a line as its two ends, a curve every 3 degrees or so (the volume is
    then within about 0.1 % of the true curve)."""
    if e.geomType() == "LINE": return [list(e.startPoint().toTuple()), list(e.endPoint().toTuple())]
    n = 48
    if e.geomType() == "CIRCLE":
        ang = e.Length() / max(e.radius(), 1e-12); n = max(4, int(math.ceil(math.degrees(ang) / 3)))
    return [list(e.positionAt(i / n).toTuple()) for i in range(n + 1)]


def chain(edges):
    """The wire's edges as one closed loop of points (each edge turned to follow the previous one)."""
    segs = [edge_points(e) for e in edges]; loop = segs.pop(0)
    while segs:
        end = loop[-1]
        for i, q in enumerate(segs):
            if math.dist(q[0], end) < 1e-6: loop += q[1:]; segs.pop(i); break
            if math.dist(q[-1], end) < 1e-6: loop += q[::-1][1:]; segs.pop(i); break
        else: raise Unsupported("a revolve profile that is not one chain of edges")
    if math.dist(loop[0], loop[-1]) < 1e-6: loop.pop()
    return loop


def loft_call(shapes, ruled):
    """Horizontal sections at rising z: a circle (one centre for all) as [z, d], anything else as [z, x1, y1, ...] in world
    x, y (TOOLS.md loft). Two sections are straight; more: smooth unless ruled."""
    from cadquery.occ_impl.shapes import Face, Vertex
    secs = []
    for sh in shapes:
        if isinstance(sh, Vertex): raise Unsupported("a loft to a point")
        if isinstance(sh, Face):
            if sh.innerWires(): raise Unsupported("a loft section with holes")
            sh = sh.outerWire()
        es = sh.Edges(); bb = sh.BoundingBox(); tol = 1e-6 * max(1.0, bb.DiagonalLength)
        if bb.zlen > tol: raise Unsupported("a loft not along Z")
        z = (bb.zmin + bb.zmax) / 2
        if len(es) == 1 and es[0].geomType() == "CIRCLE" and es[0].IsClosed():
            c = [float(q) for q in es[0].arcCenter().toTuple()]; secs.append((z, "c", c, 2 * es[0].radius(), es))
        else: secs.append((z, "p", None, None, es))
    secs.sort(key=lambda t: t[0])
    if any(secs[i][0] - secs[i - 1][0] < 1e-9 for i in range(1, len(secs))): raise Unsupported("a loft with two sections at one height")
    cen = next((t[2] for t in secs if t[1] == "c"), [0.0, 0.0, 0.0])
    out = []
    for z, kind, c, d, es in secs:
        if kind == "c" and math.hypot(c[0] - cen[0], c[1] - cen[1]) < 1e-9: out.append([z, d])
        else:
            loop = chain(es)
            if len(loop) < 3: raise Unsupported("a loft section with fewer than 3 points")
            out.append([z] + [v for q in loop for v in (q[0], q[1])])
    return {"tool": "loft", "sections": out, "x": cen[0], "y": cen[1], "smooth": (not ruled) and len(out) > 2}


def sweep_frame(p0, p1):
    """The app's frame at a sweep's start (AiParts.sweep): t along the first leg, u = ref x t, v = t x u."""
    t = unit(sub(p1, p0)); ref = [0, 0, 1] if abs(t[2]) < 0.9 else [1, 0, 0]
    u = unit(cross(ref, t)); return t, u, cross(t, u)


def simplify3(pts, tol):
    if len(pts) < 3: return pts
    a, b = pts[0], pts[-1]; ab = sub(b, a); L = math.sqrt(dot(ab, ab))
    def dist(p): return math.dist(p, a) if L < 1e-12 else math.sqrt(max(0.0, dot(sub(p, a), sub(p, a)) - (dot(sub(p, a), ab) / L) ** 2))
    i, dm = max(((i, dist(p)) for i, p in enumerate(pts[1:-1], 1)), key=lambda t: t[1])
    if dm <= tol: return [a, b]
    return simplify3(pts[:i + 1], tol)[:-1] + simplify3(pts[i:], tol)


def sweep_path(path, near):
    """The path as points from the end nearest the section, and a corner radius: lines -> their corners (round 0); lines
    joined by tangent arcs of one radius -> the lines' corners and that radius; anything else -> points along it."""
    es = list(path.Edges()); segs = []
    for e in es: segs.append([e, [float(q) for q in e.startPoint().toTuple()], [float(q) for q in e.endPoint().toTuple()]])
    ends = [p for _, a, b in segs for p in (a, b)]
    free = [p for p in ends if sum(math.dist(p, q) < 1e-6 for q in ends) == 1]
    if len(free) != 2: raise Unsupported("a sweep path that is closed or not one chain")
    start = min(free, key=lambda p: math.dist(p, near)); order = []; cur = start
    while segs:
        for i, (e, a, b) in enumerate(segs):
            if math.dist(a, cur) < 1e-6: order.append((e, a, b)); cur = b; segs.pop(i); break
            if math.dist(b, cur) < 1e-6: order.append((e, b, a)); cur = a; segs.pop(i); break
        else: raise Unsupported("a sweep path that is not one chain")
    kinds = [e.geomType() for e, _, _ in order]
    e0, a0, _ = order[0]; t0 = unit([float(c) for c in e0.tangentAt(0).toTuple()])
    if math.dist([float(c) for c in e0.startPoint().toTuple()], a0) > 1e-6: t0 = [-c for c in unit([float(c) for c in e0.tangentAt(1).toTuple()])]
    if all(k == "LINE" for k in kinds): return [order[0][1]] + [b for _, _, b in order], 0.0, t0
    # lines and arcs of one radius, every join tangent: the corners of the arcs' end tangents (an arc of 120 deg or more
    # in pieces) and that radius: the app rounds each corner with it, which gives the same arcs back (exact)
    radii = {round(e.radius(), 9) for e, _, _ in order if e.geomType() == "CIRCLE"}
    def tan_at(e, a, end):   # unit tangent along the path's direction at the edge's start (end=False) or end
        u = 1 if end else 0; t = unit([float(c) for c in e.tangentAt(u).toTuple()])
        fwd = math.dist([float(c) for c in e.startPoint().toTuple()], a) < 1e-6
        if not fwd: t = [-c for c in unit([float(c) for c in e.tangentAt(1 - u).toTuple()])]
        return t
    g1 = set(kinds) <= {"LINE", "CIRCLE"} and len(radii) == 1 and \
        all(dot(tan_at(order[i - 1][0], order[i - 1][1], True), tan_at(order[i][0], order[i][1], False)) > 1 - 1e-9 for i in range(1, len(order)))
    if g1:
        pts = [order[0][1]]; r = next(iter(radii))
        for e, a, b in order:
            if e.geomType() == "LINE": continue
            c = [float(q) for q in e.arcCenter().toTuple()]; ta = tan_at(e, a, False)
            ang = e.Length() / r; k = max(1, int(math.ceil(math.degrees(ang) / 119.0))); h = ang / k
            fwd = math.dist([float(q) for q in e.startPoint().toTuple()], a) < 1e-6
            for i in range(k):   # piece i: from angle i h to (i + 1) h along the path; its corner is on the middle radius
                pm = [float(q) for q in e.positionAt(((i + 0.5) / k) if fwd else (1 - (i + 0.5) / k)).toTuple()]
                dm = unit(sub(pm, c)); pts.append([c[j] + dm[j] * r / math.cos(h / 2) for j in range(3)])
        pts.append(order[-1][2])
        if any(math.dist(pts[i], pts[i - 1]) < 1e-6 for i in range(1, len(pts))): raise Unsupported("a sweep path with a zero leg")
        return pts, r, t0
    bb = path.BoundingBox(); step = max(bb.DiagonalLength / 400, 1e-3); pts = [start]
    for e, a, b in order:
        n = max(8, min(2000, int(math.ceil(e.Length() / step))))
        q = [[float(c) for c in e.positionAt(i / n).toTuple()] for i in range(n + 1)]
        if math.dist(q[0], a) > 1e-6: q = q[::-1]
        pts += q[1:]
    pts = simplify3(pts, max(1e-3, 5e-4 * bb.DiagonalLength))
    L = math.dist(pts[0], pts[1])
    if abs(dot(unit(sub(pts[1], pts[0])), t0) - 1) > 1e-9:   # a short first leg along the true start tangent: the app squares the section to it
        pts.insert(1, [pts[0][j] + 0.5 * L * t0[j] for j in range(3)])
    if len(pts) > 200: raise Unsupported("a sweep path too long to write (over 200 points)")
    return pts, 0.0, t0


def sweep_call(wire, path):
    from cadquery.occ_impl.shapes import Face
    face = Face.makeFromWires(wire); n = unit([float(c) for c in face.normalAt().toTuple()])
    cen = [float(c) for c in face.Center().toTuple()]
    pts, rr, t0 = sweep_path(path, cen); t, u, v = sweep_frame(pts[0], pts[1]); size = max(1.0, face.BoundingBox().DiagonalLength)
    if abs(abs(dot(n, t0)) - 1) > 1e-6: raise Unsupported("a sweep section not square to the path's start")
    if abs(dot(sub(cen, pts[0]), t)) > 1e-6 * size: raise Unsupported("a sweep section away from the path start")
    es = wire.Edges()
    if len(es) == 1 and es[0].geomType() == "CIRCLE" and es[0].IsClosed() and \
            math.dist([float(c) for c in es[0].arcCenter().toTuple()], pts[0]) < 1e-6 * size:
        return {"tool": "sweep", "d": 2 * es[0].radius(), "path": pts, "round": rr}
    loop = [(dot(sub(q, pts[0]), u), dot(sub(q, pts[0]), v)) for q in chain(es)]
    loop = [list(p) for p in simplify(loop + [loop[0]], max(1e-3, 5e-4 * size))[:-1]]
    if len(loop) < 3: raise Unsupported("a sweep section with fewer than 3 points")
    return {"tool": "sweep", "profile": loop, "path": pts, "round": rr}


def revolve_call(face, ang, p0, p1):
    ax = unit(sub(p1, p0))
    if abs(abs(ax[2]) - 1) > 1e-9: raise Unsupported("a revolve about an axis that is not vertical")
    if face.innerWires(): raise Unsupported("a revolve profile with holes")
    if abs(ang - 360) > 1e-9 and ax[2] < 0: raise Unsupported("a part revolve about -Z")
    pts = [(math.hypot(q[0] - p0[0], q[1] - p0[1]), q[2]) for q in chain(face.outerWire().Edges())]
    tol = max(1e-3, 5e-4 * face.BoundingBox().DiagonalLength)
    pts = [list(p) for p in simplify(pts + [pts[0]], tol)[:-1]]
    return {"tool": "revolve", "profile": pts, "deg": ang, "x": p0[0], "y": p0[1]}


def cone_call(r1, r2, h, p, d):
    ax = unit(d)
    if abs(abs(ax[2]) - 1) > 1e-9: raise Unsupported("a cone on an axis that is not vertical")
    z0, z1 = (p[2], p[2] + h) if ax[2] > 0 else (p[2] - h, p[2])
    ra, rb = (r1, r2) if ax[2] > 0 else (r2, r1)
    prof = [[0, z0]] + ([[ra, z0]] if ra > 1e-9 else []) + ([[rb, z1]] if rb > 1e-9 else []) + [[0, z1]]
    return {"tool": "revolve", "profile": prof, "deg": 360, "x": p[0], "y": p[1]}


def matrix_between(a, b):
    """The move from a to b (both the same solid): from their locations."""
    la = a.location().toTuple() if hasattr(a.location(), "toTuple") else None
    from cadquery.occ_impl.geom import Matrix, Location
    ta = Location(a.wrapped.Location()).wrapped.Transformation(); tb = Location(b.wrapped.Location()).wrapped.Transformation()
    t = ta.Inverted().Multiplied(tb) if False else tb.Multiplied(ta.Inverted())
    m = [[t.Value(i, j) for j in range(1, 5)] for i in range(1, 4)]
    if a.wrapped.TShape() != b.wrapped.TShape(): raise Unsupported("a move that copies the geometry (transformGeometry / mirror)")
    return m


def trsf_delta(ta, tb):
    """The move tb * ta^-1 (gp_Trsf) as 3 x 4 rows."""
    t = tb.Multiplied(ta.Inverted())
    return [[t.Value(i, j) for j in range(1, 5)] for i in range(1, 4)]


def edge_class(solid, edges):
    bb = solid.BoundingBox(); allE = solid.Edges()
    def hs(es): return {e.hashCode() for e in es}
    want = hs(edges); tol = 1e-6 * max(1.0, bb.zlen)
    top = [e for e in allE if all(abs(v.Z - bb.zmax) < tol for v in e.Vertices())]
    bot = [e for e in allE if all(abs(v.Z - bb.zmin) < tol for v in e.Vertices())]
    vert = [e for e in allE if e.geomType() == "LINE" and abs(abs(unit([float(c) for c in (e.endPoint() - e.startPoint()).toTuple()])[2]) - 1) < 1e-9]
    for name, es in (("all", allE), ("top", top), ("bottom", bot), ("vertical", vert)):
        if es and hs(es) == want: return name
    raise Unsupported("a fillet of chosen edges that are not all / top / bottom / vertical")


def xf_call(c, m):
    """Call c (world numbers) moved by m (3 x 4 rows). Translation for all; a quarter turn about Z for blocks; any turn for
    sketchExtrude (its plane turns)."""
    R = [row[:3] for row in m]; T = [row[3] for row in m]
    def P(p): return [sum(R[i][j] * p[j] for j in range(3)) + T[i] for i in range(3)]
    def V(p): return [sum(R[i][j] * p[j] for j in range(3)) for i in range(3)]
    ident = all(abs(R[i][j] - (1 if i == j else 0)) < 1e-9 for i in range(3) for j in range(3))
    t = c["tool"]; c = dict(c)
    if t == "loft":
        if abs(R[2][2] - 1) > 1e-9: raise Unsupported("a loft turned off Z")
        cx, cy, _ = P([c["x"], c["y"], 0])
        c["sections"] = [[s[0] + T[2], s[1]] if len(s) == 2 else
                         [s[0] + T[2]] + [w for k in range(1, len(s), 2) for w in P([s[k], s[k + 1], s[0]])[:2]] for s in c["sections"]]
        c["x"], c["y"] = cx, cy; return c
    if t == "sweep":
        path = [P(p) for p in c["path"]]
        if "profile" in c:   # the section's world points, moved, in the moved path's own frame
            _, u, v = sweep_frame(c["path"][0], c["path"][1]); _, u2, v2 = sweep_frame(path[0], path[1]); p0 = c["path"][0]
            wp = [P([p0[j] + u[j] * a + v[j] * b for j in range(3)]) for a, b in c["profile"]]
            c["profile"] = [[dot(sub(q, path[0]), u2), dot(sub(q, path[0]), v2)] for q in wp]
        c["path"] = path; return c
    if not ident and t == "createSphere":
        p = P([c["x"], c["y"], c["z"]]); c["x"], c["y"], c["z"] = p; return c
    if not ident and t == "createCylinder" and abs(R[2][2] - 1) >= 1e-9:   # a turned cylinder: a circle sketch on its base
        c = {"tool": "sketchExtrude", "origin": [c["x"], c["y"], c["z"]], "u": [1, 0, 0], "v": [0, 1, 0], "lines": [],
             "circles": [[0, 0, c["d"] / 2]], "arcs": [], "from": 0, "to": c["h"], "op": "new"}; t = "sketchExtrude"
    if not ident and t == "createBlock" and not (abs(R[2][2] - 1) < 1e-9 and all(abs(R[i][j]) < 1e-9 or abs(abs(R[i][j]) - 1) < 1e-9 for i in range(2) for j in range(2))):
        x0, x1, y0, y1 = c["x0"], c["x1"], c["y0"], c["y1"]   # a turned block: its outline on its bottom face
        c = {"tool": "sketchExtrude", "origin": [0, 0, c["z0"]], "u": [1, 0, 0], "v": [0, 1, 0],
             "lines": [[x0, y0, x1, y0], [x1, y0, x1, y1], [x1, y1, x0, y1], [x0, y1, x0, y0]], "circles": [], "arcs": [],
             "from": 0, "to": c["z1"] - c["z0"], "op": "new"}; t = "sketchExtrude"
    if t == "sketchExtrude":
        c["origin"] = P(c["origin"]); c["u"] = V(c["u"]); c["v"] = V(c["v"]); return c
    if not ident:
        zturn = abs(R[2][2] - 1) < 1e-9 and all(abs(R[i][j]) < 1e-9 or abs(abs(R[i][j]) - 1) < 1e-9 for i in range(2) for j in range(2))
        if t in ("createCylinder", "revolve") and abs(R[2][2] - 1) < 1e-9:
            p = P([c["x"], c["y"], c.get("z", 0)]); c["x"], c["y"] = p[0], p[1]
            if "z" in c: c["z"] = p[2]
            elif abs(T[2]) > 1e-9: c["profile"] = [[r, z + T[2]] for r, z in c["profile"]]
            return c
        if t == "createBlock" and zturn:
            a = P([c["x0"], c["y0"], c["z0"]]); b = P([c["x1"], c["y1"], c["z1"]])
            return {"tool": "createBlock", "x0": min(a[0], b[0]), "x1": max(a[0], b[0]), "y0": min(a[1], b[1]), "y1": max(a[1], b[1]), "z0": min(a[2], b[2]), "z1": max(a[2], b[2])}
        raise Unsupported(f"{t} turned")
    if t == "createBlock":
        for k, i in (("x0", 0), ("x1", 0), ("y0", 1), ("y1", 1), ("z0", 2), ("z1", 2)): c[k] += T[i]
    elif t in ("createCylinder", "createSphere"): c["x"] += T[0]; c["y"] += T[1]; c["z"] += T[2]
    elif t == "revolve":
        c["x"] += T[0]; c["y"] += T[1]; c["profile"] = [[r, z + T[2]] for r, z in c["profile"]]
    else: raise Unsupported(f"{t} moved")
    return c


KIND = {"createBlock": "Box", "createCylinder": "Cylinder", "createSphere": "Sphere", "sketchExtrude": "Extrude", "revolve": "Revolve",
        "loft": "Loft", "sweep": "Sweep"}


def emit(root):
    out = []; count = [0]

    def new_body(call):
        out.append(call); count[0] += 1; return f"{KIND[call['tool']]} {count[0]}"

    def build(n, m=None):
        """Emits n's calls (moved by m) and returns its body name."""
        if n.kind == "xf":
            mm = n.m if m is None else compose(m, n.m)
            return build(n.a, mm)
        if n.kind == "prim":
            c = n.calls[0] if m is None else xf_call(n.calls[0], m)
            return new_body(c)
        if n.kind == "bool" and n.op == "union" and n.b.kind == "mirrored" and n.b.a is n.a:
            if m is not None: raise Unsupported("a mirrored body moved")
            a = build(n.a, m); out.append({"tool": "mirror", "body": a, "plane": n.b.plane, "at": n.b.at}); return a
        if n.kind == "bool":
            a = build(n.a, m); b = build(n.b, m)
            out.append({"tool": "combine", "op": n.op, "target": a, "with": b}); return a
        if n.kind == "fillet":
            if m is not None and n.edges != "all" and abs(m[2][2] - 1) > 1e-9: raise Unsupported("a fillet turned")
            a = build(n.a, m); out.append({"tool": "fillet", "body": a, "r": n.r, "edges": n.edges}); return a
        if n.kind == "chamfer":
            if m is not None and n.edges != "all" and abs(m[2][2] - 1) > 1e-9: raise Unsupported("a chamfer turned")
            a = build(n.a, m); out.append({"tool": "chamferEdges", "body": a, "c": n.r, "edges": n.edges}); return a
        if n.kind == "mirrored": raise Unsupported("a mirror image on its own (not joined to its original)")
        if n.kind == "shell":
            a = build(n.a, m); out.append({"tool": "shell", "body": a, "t": n.t}); return a
        if n.kind == "group":
            a = build(n.items[0], m)
            for it in n.items[1:]:
                b = build(it, m); out.append({"tool": "combine", "op": "union", "target": a, "with": b})
            return a
        raise Unsupported(n.kind)
    build(root)
    return [round_call(c) for c in out]


def compose(m1, m2):
    """m1 after m2 (3 x 4 rows)."""
    R = [[sum(m1[i][k] * m2[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
    T = [sum(m1[i][k] * m2[k][3] for k in range(3)) + m1[i][3] for i in range(3)]
    return [R[i] + [T[i]] for i in range(3)]


def round_call(c):
    def rr(x):
        if isinstance(x, float): return r6(x)
        if isinstance(x, list): return [rr(y) for y in x]
        return x
    return {k: rr(v) for k, v in c.items()}


def convert(sample):
    import cadquery as cq
    reg, node = install(cq)
    g = {"__name__": "z2c"}
    exec(compile(sample["code"], "z2c", "exec"), g)
    res = g.get("result")
    if res is None: raise Unsupported("no result")
    shape = res.val() if hasattr(res, "val") else res
    solids = shape.Solids()
    if len(solids) != 1: raise Unsupported(f"{len(solids)} solids in the result")
    try: n = node(shape)
    except Unsupported: n = node(solids[0])
    calls = emit(n)
    bb = shape.BoundingBox()
    return {"uuid": sample["uuid"], "split": sample["split"], "ops": sample["ops"], "calls": calls,
            "truth": {"volume": shape.Volume(), "bbox": [bb.xmin, bb.ymin, bb.zmin, bb.xmax, bb.ymax, bb.zmax], "bodies": 1}}


def work(line):
    s = json.loads(line)
    run = os.environ.get("Z2C_RUN")   # the stall watchdog's view: which sample this worker is on
    if run: open(os.path.join(run, str(os.getpid())), "w").write(s["uuid"])
    try:
        return s["uuid"], s["split"], s["ops"], convert(s), None
    except Unsupported as e: return s["uuid"], s["split"], s["ops"], None, str(e)
    except Exception as e: return s["uuid"], s["split"], s["ops"], None, f"error: {type(e).__name__}: {str(e)[:80]}"


def main():
    """Safe to stop and run again: each sample's outcome is appended to <out>/done.jsonl, and samples already there are
    skipped. convert.md is the table over all of done.jsonl."""
    src, out = sys.argv[1], sys.argv[2]; limit = int(sys.argv[3]) if len(sys.argv) > 3 else 10 ** 9
    os.makedirs(out, exist_ok=True); log = os.path.join(out, "done.jsonl")
    done = set()
    if os.path.exists(log):
        for l in open(log, encoding="utf-8"):
            try: done.add(json.loads(l)["uuid"])
            except ValueError: pass   # a line cut off by a stop
    lines = [l for l in open(src, encoding="utf-8")][:limit]
    shard = os.environ.get("Z2C_SHARD")   # "i/n": CI converts in n parallel jobs, job i takes every n-th sample
    if shard:
        i, n = map(int, shard.split("/")); lines = lines[i::n]
    todo = [l for l in lines if json.loads(l)["uuid"] not in done]
    print(f"{len(lines)} samples, {len(lines) - len(todo)} done before, {len(todo)} to do", flush=True)
    # stall watchdog (CI 2026-12-04: two shards hung for hours on one sample inside the kernel): no result for
    # Z2C_STALL s -> the samples workers are still on are written as "timeout", the pool is killed, the rest goes on
    stall = float(os.environ.get("Z2C_STALL", "300")); run = os.path.join(out, "running"); os.environ["Z2C_RUN"] = run
    meta = {json.loads(l)["uuid"]: json.loads(l) for l in todo}; k = 0
    while todo:
        for f in glob.glob(os.path.join(run, "*")): os.remove(f)
        os.makedirs(run, exist_ok=True); fin = set(); stuck = set(); stalled = False
        pool = mp.Pool(max(1, os.cpu_count() - 1), maxtasksperchild=50)
        with open(log, "a", encoding="utf-8") as w:
            it = pool.imap_unordered(work, todo, chunksize=1)
            while True:
                try: uid, split, ops, res, err = it.next(timeout=stall)
                except StopIteration: break
                except mp.TimeoutError:
                    stalled = True
                    stuck = {open(f).read() for f in glob.glob(os.path.join(run, "*"))} - fin
                    for u in stuck:
                        w.write(json.dumps({"uuid": u, "split": meta[u]["split"], "ops": meta[u]["ops"], "ok": False, "why": "timeout"}) + "\n")
                    w.flush(); print(f"stalled {stall:.0f} s on {sorted(stuck)}: written as timeout, going on", flush=True)
                    break
                fin.add(uid)
                if res: json.dump(res, open(os.path.join(out, uid + ".json"), "w"))
                w.write(json.dumps({"uuid": uid, "split": split, "ops": ops, "ok": bool(res), "why": err}) + "\n"); w.flush()
                k += 1
                if k % 500 == 0: print(f"{k} of {len(meta)}", flush=True)
        pool.terminate(); pool.join()
        if not stalled or not (fin or stuck): break   # done, or a stall with no progress (a lost task): rerun later
        todo = [l for l in todo if json.loads(l)["uuid"] not in fin | stuck]
    why = Counter(); ok = Counter(); seen = Counter(); n = 0; good = 0
    for l in open(log, encoding="utf-8"):
        try: r = json.loads(l)
        except ValueError: continue
        n += 1; good += r["ok"]
        for o in r["ops"]: seen[o] += 1; ok[o] += r["ok"]
        if not r["ok"]: why[r["why"]] += 1
    with open(os.path.join(out, "convert.md"), "w") as w:
        w.write(f"{n} read, {good} converted\n\n| Operation | Read | Converted |\n|---|---|---|\n")
        for o in seen: w.write(f"| {o} | {seen[o]} | {ok[o]} |\n")
        w.write("\n| Dropped because | Samples |\n|---|---|\n")
        for k2, v in why.most_common(40): w.write(f"| {k2} | {v} |\n")
    print(open(os.path.join(out, "convert.md")).read())


if __name__ == "__main__":
    main()

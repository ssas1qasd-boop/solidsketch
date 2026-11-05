// Faces and edges of a body (milestone 6, step 6.2). Not part of the C API (see sscore.h, "faces and edges").
#pragma once

#include "geometry.hpp"

#include <vector>

struct ss_mesh;

namespace ss {

// A CAD edge: where two faces meet, as one chain of points (web: edgeChains). pts: x, y, z per point; a closed chain
// does not repeat its first point.
struct Chain {
    int sa = 0, sb = 0;  // the two faces, sa < sb
    bool closed = false;
    double length = 0;
    std::vector<double> pts;
};

// One face, a smooth surface (web: surfaceInfo). area: of its real triangles (slivers have no say), full_area: of all
// of them (web: xtFaceArea, what the status line shows).
struct Surface {
    double area = 0, full_area = 0;
    double c[3] = {0, 0, 0}, n[3] = {0, 0, 0};
    bool planar = true;
};

// A round face (web: surfCylinder): the wall of a cylinder or a hole.
struct Cylinder {
    double r = 0;
    double c[3] = {0, 0, 0}, a[3] = {0, 0, 1};  // centre (half way along the wall) and axis
    double h0 = 0, h1 = 0;                      // the wall's ends along a, from c
    bool hole = false;                          // its facets face the axis
    bool full = false;                          // it goes all the way round
};

// Everything about a mesh's faces and edges, worked out once (meshes never change).
struct Topo {
    std::vector<double> P;      // welded vertex positions, x, y, z each
    std::vector<int> I;         // three welded vertex numbers per triangle, in ss_mesh_render_data's order
    std::vector<int> surf;      // face number of each triangle
    std::vector<Surface> surfs;
    std::vector<float> lines;   // edges to draw (web: md.edges): 6 floats per segment
    std::vector<Chain> chains;  // edges to pick
    double lo[3] = {0, 0, 0}, hi[3] = {0, 0, 0};
    double diag = 1;
    double area = 0;            // the body's surface area (web: xtBodyArea)
    // display normals, 9 per triangle (one per corner), in render order (web: rebuildShading, step 6.6e): a corner's
    // normal is the angle-weighted mean of its own face's triangles round that point, never across faces, so a face
    // that meets another at a shallow angle (a lifted hole's shoulder and the side wall) keeps its own shading
    std::vector<float> shade;
};

// run (may be null): per triangle in face order, the piece of construction it came from (step 6.6d, web original ids):
// faces never cross runs; the triangles of a run > 0 are one face per connected piece.
Topo build_topo(const Mesh &m, const std::vector<int> *run = nullptr);
// The faces and edges of an ss_mesh, worked out once on first use (any thread); null for null.
const Topo *topo_of(const ss_mesh *m);
// The round face's cylinder, or false (web: surfCylinder).
bool surface_cylinder(const Topo &t, int face, Cylinder *out);

} // namespace ss

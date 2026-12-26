// Manifold as a second boolean engine (milestone 4 benchmark), behind the same ss_mesh type as CGAL.
// Manifold works in double precision; our meshes hold exact points, so they are rounded to double on the way in
// (primitives are built from doubles, so nothing is lost for them) and the result's doubles are copied exactly.
#include "geometry.hpp"
#include "manifold_bridge.hpp"

#include <manifold/manifold.h>

#include <CGAL/Polygon_mesh_processing/orient_polygon_soup.h>
#include <CGAL/Polygon_mesh_processing/orientation.h>
#include <CGAL/Polygon_mesh_processing/polygon_soup_to_polygon_mesh.h>
#include <CGAL/Polygon_mesh_processing/triangulate_faces.h>
#include <CGAL/boost/graph/helpers.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <chrono>
#include <cstdint>
#include <map>
#include <stdexcept>
#include <string>
#include <vector>

namespace PMP = CGAL::Polygon_mesh_processing;

namespace ss {

namespace { constexpr std::uint64_t kCellId = 1u << 30; }  // above Manifold's own face numbers (triangle indices)

manifold::Manifold to_manifold(const Mesh &m0) {
    const Mesh *m = &m0;
    Mesh tri;
    if (!CGAL::is_triangle_mesh(m0)) {  // Nef fallback results can have polygons
        tri = m0;
        PMP::triangulate_faces(tri);
        m = &tri;
    }
    manifold::MeshGL64 g;
    g.numProp = 3;
    g.vertProperties.reserve(3 * m->number_of_vertices());
    g.triVerts.reserve(3 * m->number_of_faces());
    std::vector<std::uint64_t> id(m->num_vertices());  // Surface_mesh index -> compact index
    std::uint64_t n = 0;
    for (auto v : m->vertices()) {
        id[v] = n++;
        const Point &p = m->point(v);
        g.vertProperties.insert(g.vertProperties.end(),
                                {CGAL::to_double(p.x()), CGAL::to_double(p.y()), CGAL::to_double(p.z())});
    }
    for (auto f : m->faces())
        for (auto v : CGAL::vertices_around_face(m->halfedge(f), *m)) g.triVerts.push_back(id[v]);
    // the drawn four-sided cells of a curved face keep their number through the operation (Studio view's wires); a
    // flat face stays unmarked, so Manifold joins its triangles as before
    const std::vector<int> cell = curved_cells(*m);
    if (!cell.empty()) {
        g.faceID.reserve(cell.size());
        for (int c : cell) g.faceID.push_back(c < 0 ? ~std::uint64_t(0) : kCellId + static_cast<std::uint64_t>(c));
    }
    manifold::Manifold r(g);
    if (r.Status() != manifold::Manifold::Error::NoError)
        throw std::runtime_error("Manifold: input rejected (error " + std::to_string(static_cast<int>(r.Status())) + ")");
    return r;
}

Mesh from_manifold(const manifold::Manifold &r) { return from_manifold(r, nullptr); }

Mesh from_manifold(const manifold::Manifold &r, std::vector<std::uint32_t> *orig) {
    const manifold::MeshGL64 g = r.GetMeshGL64();
    const std::size_t nv = g.NumVert(), nt = g.NumTri();
    if (orig) {  // the original id of each triangle (its run), in the order the faces are added below
        orig->assign(nt, 0);
        for (std::size_t k = 0; k + 1 < g.runIndex.size() && k < g.runOriginalID.size(); ++k)
            for (std::size_t i = g.runIndex[k] / 3; i < g.runIndex[k + 1] / 3 && i < nt; ++i) (*orig)[i] = g.runOriginalID[k];
    }
    Mesh out;
    std::vector<Mesh::Vertex_index> v(nv);
    for (std::size_t i = 0; i < nv; ++i) {
        const double *p = &g.vertProperties[i * g.numProp];
        v[i] = out.add_vertex(Point(p[0], p[1], p[2]));
    }
    bool ok = true;
    for (std::size_t t = 0; t < nt && ok; ++t)
        ok = out.add_face(v[g.triVerts[3 * t]], v[g.triVerts[3 * t + 1]], v[g.triVerts[3 * t + 2]]) != Mesh::null_face();
    if (ok) {
        if (g.faceID.size() == nt && std::any_of(g.faceID.begin(), g.faceID.end(), [](std::uint64_t f) { return f >= kCellId; })) {
            auto cell = out.add_property_map<Mesh::Face_index, int>(kCellMap, -1).first;
            std::map<std::pair<std::size_t, std::uint64_t>, int> seen;
            std::size_t run = 0;
            for (std::size_t t = 0; t < nt; ++t) {
                while (run + 2 < g.runIndex.size() && 3 * t >= g.runIndex[run + 1]) ++run;
                cell[Mesh::Face_index(static_cast<Mesh::size_type>(t))] =
                    seen.emplace(std::make_pair(run, g.faceID[t]), static_cast<int>(seen.size())).first->second;
            }
        }
        return out;
    }
    // Manifold's result can touch itself at a vertex (e.g. two cubes meeting at a corner); a halfedge mesh needs
    // that vertex split, which the polygon-soup path does.
    std::vector<Point> points;
    std::vector<std::array<std::size_t, 3>> tris(nt);
    points.reserve(nv);
    for (std::size_t i = 0; i < nv; ++i) {
        const double *p = &g.vertProperties[i * g.numProp];
        points.emplace_back(p[0], p[1], p[2]);
    }
    for (std::size_t t = 0; t < nt; ++t)
        tris[t] = {static_cast<std::size_t>(g.triVerts[3 * t]), static_cast<std::size_t>(g.triVerts[3 * t + 1]),
                   static_cast<std::size_t>(g.triVerts[3 * t + 2])};
    PMP::orient_polygon_soup(points, tris);
    Mesh soup;
    PMP::polygon_soup_to_polygon_mesh(points, tris, soup);
    if (CGAL::is_closed(soup) && !PMP::is_outward_oriented(soup)) PMP::reverse_face_orientations(soup);
    return soup;
}

Mesh extrude_loops(const std::vector<std::vector<double>> &loops, const double o[3], const double u[3],
                   const double v[3], const double n[3], double from, double to) {
    if (!(to > from)) throw std::runtime_error("The extrusion has no height");
    manifold::Polygons polys;
    for (const auto &l : loops) {
        manifold::SimplePolygon sp;
        for (std::size_t i = 0; i + 1 < l.size(); i += 2) sp.push_back({l[i], l[i + 1]});
        if (sp.size() >= 3) polys.push_back(sp);
    }
    if (polys.empty()) throw std::runtime_error("The region has no outline");
    const manifold::mat3x4 t({u[0], u[1], u[2]}, {v[0], v[1], v[2]}, {n[0], n[1], n[2]},
                             {o[0] + n[0] * from, o[1] + n[1] * from, o[2] + n[2] * from});
    const manifold::Manifold m = manifold::Manifold::Extrude(polys, to - from).Transform(t);
    if (m.Status() != manifold::Manifold::Error::NoError || m.IsEmpty())
        throw std::runtime_error("The region could not be extruded");
    return from_manifold(m);
}

Mesh manifold_boolean(const Mesh &a, const Mesh &b, Op op) {
    const manifold::Manifold ma = to_manifold(a), mb = to_manifold(b);
    const manifold::OpType t = op == Op::Union      ? manifold::OpType::Add
                               : op == Op::Subtract ? manifold::OpType::Subtract
                                                    : manifold::OpType::Intersect;
    const auto t0 = std::chrono::steady_clock::now();
    const manifold::Manifold r = ma.Boolean(mb, t);
    const manifold::Manifold::Error status = r.Status();  // Manifold is lazy: this runs the boolean
    g_kernel_ms += std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    ++g_boolean_count;
    if (status != manifold::Manifold::Error::NoError)
        throw std::runtime_error("Manifold: boolean failed (error " + std::to_string(static_cast<int>(status)) + ")");
    return from_manifold(r);
}

bool manifold_overlap_reach(const Mesh &body, const Mesh &prism, const double o[3], const double n[3], double *reach) {
    const manifold::Manifold mp = to_manifold(prism);
    const manifold::Manifold ix = to_manifold(body) ^ mp;
    if (ix.Status() != manifold::Manifold::Error::NoError)
        throw std::runtime_error("Manifold: boolean failed (error " + std::to_string(static_cast<int>(ix.Status())) + ")");
    if (!(ix.Volume() > 1e-6 * std::max(1e-12, mp.Volume()))) return false;  // apart, or only touching
    const manifold::MeshGL64 g = ix.GetMeshGL64();
    double best = INFINITY;
    for (std::size_t i = 0; i < g.NumVert(); ++i) {
        const double *p = &g.vertProperties[i * g.numProp];
        best = std::min(best, (p[0] - o[0]) * n[0] + (p[1] - o[1]) * n[1] + (p[2] - o[2]) * n[2]);
    }
    *reach = best;
    return true;
}

} // namespace ss

// The ss_mesh handle behind the C API, shared by api.cpp and face.cpp. Not part of the C API.
#pragma once

#include "geometry.hpp"
#include "surfaces.hpp"

#include <atomic>
#include <memory>
#include <mutex>

namespace ss {
struct LiftState;
struct TwistState;
}

// A mesh with a reference count (step 6.1, undo): ss_mesh_retain adds a holder, ss_mesh_free drops one, and the mesh is
// deleted when the last holder lets go. A new mesh has one holder.
struct ss_mesh {
    ss::Mesh mesh;
    std::atomic<int> refs{1};
    // its faces and edges (step 6.2), worked out once on first use (surfaces.cpp): the mesh never changes
    mutable std::once_flag topo_once;
    mutable std::unique_ptr<ss::Topo> topo;
    // step 6.6b: a hole lifted along its axis (web shoulderOrigin): moved again, its rings are rebuilt from this
    std::shared_ptr<const ss::LiftState> lift;
    // step 6.6d: per triangle (face order), the piece of construction it came from (web: Manifold original ids): 0 the
    // body, 1 a lifted hole's wall (one face by construction); empty: none
    std::vector<int> run;
    // owner 6.6g: a face turned about its own normal (a twist, as 3ds Max): the untwisted body, the turned face, the
    // axis and the total angle, so the same face turned again or pulled is twisted again from the untwisted body
    std::shared_ptr<const ss::TwistState> twist;
};

extern "C" ss_mesh *ss_mesh_decode_ids(const double *vp, int nv, const int *tv, int nt, const int *id);  // encode.cpp
extern "C" ss_mesh *ss_mesh_decode_cells(const double *vp, int nv, const int *tv, int nt, int cells);  // encode.cpp

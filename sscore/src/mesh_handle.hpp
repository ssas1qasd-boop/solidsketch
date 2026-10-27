// The ss_mesh handle behind the C API, shared by api.cpp and face.cpp. Not part of the C API.
#pragma once

#include "geometry.hpp"

#include <atomic>

// A mesh with a reference count (step 6.1, undo): ss_mesh_retain adds a holder, ss_mesh_free drops one, and the mesh is
// deleted when the last holder lets go. A new mesh has one holder.
struct ss_mesh {
    ss::Mesh mesh;
    std::atomic<int> refs{1};
};

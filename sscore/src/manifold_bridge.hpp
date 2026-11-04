// Between our exact meshes and Manifold (double precision); used by the boolean engine and the face moves (step 6.6).
// Not part of the C API.
#pragma once

#include "geometry.hpp"

#include <manifold/manifold.h>

#include <cstdint>
#include <vector>

namespace ss {

// The mesh's points rounded to double. Throws std::runtime_error if Manifold rejects it.
manifold::Manifold to_manifold(const Mesh &m);
// Manifold's doubles copied exactly (a vertex the result touches itself at is split).
Mesh from_manifold(const manifold::Manifold &r);
// The same, and each triangle's Manifold original id (its run) in face order (step 6.6d).
Mesh from_manifold(const manifold::Manifold &r, std::vector<std::uint32_t> *orig);

} // namespace ss

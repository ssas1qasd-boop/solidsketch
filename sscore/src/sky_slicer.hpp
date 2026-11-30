// M10 K4 (agent B): the slicer behind the Sky section effects (Round, Shell, Hole, Emboss). Not part of the C API:
// skycore_eval (sky.cpp) calls it for the SKY_OP_ROUND .. SKY_OP_EMBOSS ops of a stack.
#pragma once

#include "sscore_sky.h"

#include <string>
#include <vector>

namespace sky {

inline bool is_slicer(int type) { return type >= SKY_OP_ROUND && type <= SKY_OP_EMBOSS; }

/* One slicer op (or a run of Emboss ops: n > 1, all SKY_OP_EMBOSS) on the mesh P / I (world mm, P x y z, I triangles) in
   its frame (frame[13], as sscore_sky_frame_dir gives from the base). par: per triangle, the base triangle it lies on;
   rewritten for the result: kept where the triangle is part of a base triangle, the nearest base triangle where the
   surface was rebuilt (Round), -1 for faces that exist only in the result (Shell's inner walls and floor, Hole walls,
   Emboss ribbons: MAPPING section 4, decision 1). near = false: the rebuilt faces get -1 too (live frames).
   A zero amount leaves everything as it is. false + err on failure. */
bool slicer_apply(const double frame[SKY_FRAME], const sky_op *ops, int n, std::vector<double> &P, std::vector<int> &I,
                  std::vector<int> &par, bool near, std::string &err);

}  // namespace sky

// What a body remembers about a hole lifted along its axis (step 6.6b, web shoulderOrigin), and carrying it through a
// whole-body move (web carryRigid). Not part of the C API.
#pragma once

#include <memory>

namespace ss {

struct LiftState;
// st carried by the column-major 4x4 M (a move or a turn); null for anything else or no st.
std::shared_ptr<const LiftState> carry_lift(const std::shared_ptr<const LiftState> &st, const double M[16]);
// owner 6.6g: a twisted body's memory carried the same way
struct TwistState;
std::shared_ptr<const TwistState> carry_twist(const std::shared_ptr<const TwistState> &st, const double M[16]);

} // namespace ss

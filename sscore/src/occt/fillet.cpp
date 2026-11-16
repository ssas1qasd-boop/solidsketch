// Step 8.2: Fillet. The body's B-rep is recovered from its mesh (brep.cpp), the chosen edges are rounded by OCCT, the result
// is meshed back into a body (the budget and the closed-solid check are those of ss_brep_to_mesh).
#include "ss_brep.h"
#include "brep_internal.hpp"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <vector>

#include <BRepAdaptor_Curve.hxx>
#include <BRep_Tool.hxx>
#include <BRepCheck_Analyzer.hxx>
#include <BRepFilletAPI_MakeFillet.hxx>
#include <BRepGProp.hxx>
#include <ChFi3d_FilletShape.hxx>
#include <GProp_GProps.hxx>
#include <Message_ProgressIndicator.hxx>
#include <Message_ProgressRange.hxx>
#include <ShapeFix_Shape.hxx>
#include <Standard_Failure.hxx>
#include <TopExp.hxx>
#include <TopExp_Explorer.hxx>
#include <TopTools_IndexedMapOfShape.hxx>
#include <TopoDS.hxx>
#include <TopoDS_Edge.hxx>
#include <gp_Pnt.hxx>

namespace {

using Clock = std::chrono::steady_clock;

// stops an OCCT operation at a deadline or when the app asks (a polled flag)
class StopWatch : public Message_ProgressIndicator {
public:
    StopWatch(Clock::time_point deadline, const ss_cancel *cancel) : deadline_(deadline), cancel_(cancel) {}
    void Show(const Message_ProgressScope &, const bool) override {}
    bool UserBreak() override { return ss_cancel_requested(cancel_) || Clock::now() > deadline_; }
    bool timedOut() const { return Clock::now() > deadline_; }
private:
    Clock::time_point deadline_;
    const ss_cancel *cancel_;
};

struct V { double x, y, z; };

double distToSegment(const V &p, const V &a, const V &b) {
    const double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
    const double l2 = dx * dx + dy * dy + dz * dz;
    double t = l2 > 0 ? ((p.x - a.x) * dx + (p.y - a.y) * dy + (p.z - a.z) * dz) / l2 : 0;
    t = std::max(0.0, std::min(1.0, t));
    const double ex = a.x + t * dx - p.x, ey = a.y + t * dy - p.y, ez = a.z + t * dz - p.z;
    return std::sqrt(ex * ex + ey * ey + ez * ez);
}

void say(char *err, int cap, const char *text) {
    if (err && cap > 0) std::snprintf(err, cap, "%s", text);
}

} // namespace

extern "C" ss_mesh *ss_mesh_fillet(const ss_mesh *m, const double *chain_pts, const int *counts, int n_chains, double radius,
                                   int time_limit_ms, ss_cancel *cancel, int *rounded, char *err, int err_cap) {
    if (rounded) *rounded = 0;
    if (!m || !chain_pts || !counts || n_chains <= 0 || !(radius > 0)) { say(err, err_cap, "Nothing to round"); return nullptr; }
    const auto t0 = Clock::now();
    const auto deadline = t0 + std::chrono::milliseconds(time_limit_ms > 0 ? time_limit_ms : 20000);
    ss_brep_report rep;
    ss_brep *b = ss_brep_from_mesh(m, &rep);
    if (!b) { say(err, err_cap, rep.err[0] ? rep.err : "The exact engine could not read this body"); return nullptr; }
    struct Guard { ss_brep *b; ~Guard() { ss_brep_free(b); } } guard{b};
    if (rep.faceted_faces > 0 && rep.faceted_tris > 5000) {
        say(err, err_cap, "This body has too many curved faces the exact engine cannot edit");
        return nullptr;
    }
    try {
        // the chains as segments
        std::vector<V> pts;
        std::vector<std::pair<size_t, size_t>> segs;  // index ranges [a, b) of one chain
        size_t at = 0;
        for (int c = 0; c < n_chains; ++c) {
            const size_t start = pts.size();
            for (int i = 0; i < counts[c]; ++i, ++at) pts.push_back({chain_pts[3 * at], chain_pts[3 * at + 1], chain_pts[3 * at + 2]});
            segs.push_back({start, pts.size()});
        }
        auto near = [&](const gp_Pnt &q) {
            const V p{q.X(), q.Y(), q.Z()};
            double best = 1e30;
            for (const auto &r : segs)
                for (size_t i = r.first; i + 1 < r.second; ++i) best = std::min(best, distToSegment(p, pts[i], pts[i + 1]));
            return best;
        };
        const double tol = std::max(0.1, 1e-4 * b->diag);
        TopTools_IndexedMapOfShape edges;
        TopExp::MapShapes(b->solid, TopAbs_EDGE, edges);
        StopWatch watch(deadline, cancel);
        BRepFilletAPI_MakeFillet mk(b->solid, ChFi3d_Rational);
        int count = 0;
        for (int i = 1; i <= edges.Extent(); ++i) {
            const TopoDS_Edge e = TopoDS::Edge(edges(i));
            if (BRep_Tool::Degenerated(e)) continue;
            BRepAdaptor_Curve cv(e);
            const double f = cv.FirstParameter(), l = cv.LastParameter();
            if (near(cv.Value(f)) > tol || near(cv.Value(0.5 * (f + l))) > tol || near(cv.Value(l)) > tol ||
                near(cv.Value(0.25 * (f + l) + 0.25 * f)) > tol || near(cv.Value(0.75 * l + 0.25 * f)) > tol)
                continue;
            mk.Add(radius, e);
            ++count;
        }
        if (rounded) *rounded = count;
        if (count == 0) { say(err, err_cap, "No edge of the exact body matches the selection"); return nullptr; }
        mk.Build(watch.Start());
        if (watch.timedOut()) { say(err, err_cap, "The fillet took too long and was stopped"); return nullptr; }
        if (ss_cancel_requested(cancel)) { say(err, err_cap, "Cancelled"); return nullptr; }
        if (!mk.IsDone()) {
            say(err, err_cap, "The fillet does not fit: try a smaller radius, or round the adjoining edges too");
            return nullptr;
        }
        TopoDS_Shape result = mk.Shape();
        if (!BRepCheck_Analyzer(result).IsValid()) {
            ShapeFix_Shape fix(result);
            fix.Perform();
            result = fix.Shape();
        }
        if (!BRepCheck_Analyzer(result).IsValid()) { say(err, err_cap, "The fillet does not fit: the result would not be a valid body"); return nullptr; }
        GProp_GProps vp0, vp1;
        BRepGProp::VolumeProperties(b->solid, vp0);
        BRepGProp::VolumeProperties(result, vp1);
        const double v0 = std::fabs(vp0.Mass()), v1 = std::fabs(vp1.Mass());
        if (!(v1 > 0) || v1 > v0 * 1.0001) { say(err, err_cap, "The fillet does not fit: try a smaller radius"); return nullptr; }
        ss_brep out;
        out.solid = result;
        out.diag = b->diag;
        char merr[200] = "";
        ss_mesh *mesh = ss_brep_to_mesh(&out, 150000, nullptr, nullptr, merr, sizeof merr);
        if (!mesh) { say(err, err_cap, merr[0] ? merr : "The rounded body could not be meshed"); return nullptr; }
        return mesh;
    } catch (const Standard_Failure &e) {
        char buf[200];
        std::snprintf(buf, sizeof buf, "The fillet does not fit: %s", e.GetMessageString() ? e.GetMessageString() : "radius too large for this edge");
        say(err, err_cap, buf);
        return nullptr;
    }
}

// Private to the OCCT bridge (brep.cpp, fillet.cpp): what an ss_brep holds.
#pragma once
#include <TopoDS_Shape.hxx>

struct ss_brep {
    TopoDS_Shape solid;
    double diag = 1;
};

// M8 gap 4: Cancel for the long OCCT work (STEP export). The calling thread sets the token for the time of one call
// (CancelScope); the B-rep recovery and the STEP writer poll it and stop with "Cancelled".
#include "sscore.h"
#include <Message_ProgressIndicator.hxx>
#include <Message_ProgressScope.hxx>
extern thread_local const ss_cancel *ss_brep_cancel_token;
inline bool ss_brep_cancelled() { return ss_cancel_requested(ss_brep_cancel_token) != 0; }
struct SsCancelScope {
    const ss_cancel *prev;
    explicit SsCancelScope(const ss_cancel *c) : prev(ss_brep_cancel_token) { ss_brep_cancel_token = c; }
    ~SsCancelScope() { ss_brep_cancel_token = prev; }
};
class SsCancelWatch : public Message_ProgressIndicator {
public:
    void Show(const Message_ProgressScope &, const bool) override {}
    bool UserBreak() override { return ss_brep_cancelled(); }
};

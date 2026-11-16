// Private to the OCCT bridge (brep.cpp, fillet.cpp): what an ss_brep holds.
#pragma once
#include <TopoDS_Shape.hxx>

struct ss_brep {
    TopoDS_Shape solid;
    double diag = 1;
};

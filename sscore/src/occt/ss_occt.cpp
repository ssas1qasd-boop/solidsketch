// Step 8.0 hello: proves the OCCT shared libraries load and work on the phone (version, a solid and its volume,
// the STEP writer from TKDESTEP). No modelling code yet.
#include "ss_occt.h"

#include <cmath>
#include <cstdio>

#include <BRepGProp.hxx>
#include <BRepPrimAPI_MakeBox.hxx>
#include <GProp_GProps.hxx>
#include <Standard_Failure.hxx>
#include <Standard_Version.hxx>
#include <STEPControl_Writer.hxx>
#include <STEPControl_StepModelType.hxx>
#include <TopoDS_Shape.hxx>

extern "C" int ss_occt_available(void) { return 1; }

extern "C" int ss_occt_selftest(char *buf, int cap) {
    try {
        BRepPrimAPI_MakeBox mk(10.0, 20.0, 30.0);
        TopoDS_Shape box = mk.Shape();
        GProp_GProps props;
        BRepGProp::VolumeProperties(box, props);
        const double v = props.Mass();
        STEPControl_Writer w;
        const bool stepOk = w.Transfer(box, STEPControl_AsIs) == IFSelect_RetDone;
        const bool ok = std::fabs(v - 6000.0) < 1e-6 && stepOk;
        std::snprintf(buf, cap, "OCCT %s · box 10x20x30 volume %.0f · STEP writer %s", OCC_VERSION_COMPLETE, v,
                      stepOk ? "ok" : "FAILED");
        return ok ? 0 : 1;
    } catch (const Standard_Failure &e) {
        std::snprintf(buf, cap, "OCCT exception: %s", e.GetMessageString());
        return 2;
    }
}

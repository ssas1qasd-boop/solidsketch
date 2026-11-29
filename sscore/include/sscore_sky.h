// Sky mode (M10, docs/sky/MAPPING.md): the C API of the Sky engines in sscore (axis and frame, refinement, deformers,
// slicer, contact). K0: only the version, so the JNI chain is proven.
#ifndef SSCORE_SKY_H
#define SSCORE_SKY_H
#ifdef __cplusplus
extern "C" {
#endif

/** "skycore <version> (<milestone>)". */
const char *sscore_sky_version(void);

#ifdef __cplusplus
}
#endif
#endif

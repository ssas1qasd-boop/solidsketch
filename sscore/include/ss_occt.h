// OpenCASCADE bridge (milestone 8). C API; only built when the OCCT shared libraries are present
// (scripts/build_occt.sh, third_party/occt-android/<abi>). OCCT is LGPL-2.1 + exception: linked dynamically only.
#ifndef SS_OCCT_H
#define SS_OCCT_H
#ifdef __cplusplus
extern "C" {
#endif
/* 1 when this build links OCCT, else 0. */
int ss_occt_available(void);
/* Writes "OCCT 7.9.3 · box 10x20x30 volume 6000 · STEP writer ok" (or the failure reason) into buf; returns 0 on success. */
int ss_occt_selftest(char *buf, int cap);
#ifdef __cplusplus
}
#endif
#endif

/* sscore C API. Everything the app calls goes through these functions. */
#ifndef SSCORE_H
#define SSCORE_H

#ifdef __cplusplus
extern "C" {
#endif

/* Version of the core, e.g. "0.1.0". Static string, do not free. */
const char *sscore_version(void);

/* Writes a one-line build description (version, ABI, compiler, C++ standard) into buf.
   Returns the length of the full text (like snprintf), so a result >= size means it was cut. */
int sscore_build_info(char *buf, int size);

/* Self-test that exercises the C++ runtime (containers, algorithms, exceptions).
   Returns 0 on success, or a nonzero code naming the check that failed. */
int sscore_selftest(void);

/* Exact boolean self-test (CGAL Epeck corefinement): unions of two cubes, checked for a closed result and the exact
   expected volume. Writes a one-line report into buf. Returns 0 on success, else an error code. Can take a while:
   do not call it on the UI thread. */
int sscore_boolean_selftest(char *buf, int size);

#ifdef __cplusplus
}
#endif

#endif /* SSCORE_H */

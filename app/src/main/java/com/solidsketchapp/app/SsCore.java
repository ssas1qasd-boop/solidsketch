package com.solidsketchapp.app;

/** Java side of the native modeling core (libsscore_jni.so, built from sscore/ and app/src/main/cpp/). */
final class SsCore {
    private static Throwable loadError;

    static {
        try { System.loadLibrary("sscore_jni"); }
        catch (Throwable t) { loadError = t; }
    }

    private SsCore() {}

    /** null if the library loaded, otherwise why it did not. */
    static Throwable loadError() { return loadError; }

    /** One line: version, ABI, compiler, C++ standard. */
    static native String buildInfo();
    /** Milestone 8.0: the OpenCASCADE self-test line, or null when this build has no OCCT. */
    static native String occtInfo();

    /** 0 if the C++ runtime self-test passed, else the number of the failed check. */
    static native int selfTest();

    /** Geometry tests (primitives + exact CGAL booleans), one case at a time. */
    static native int testCount();
    static native String testName(int index);
    /** Runs case index; returns one line starting with "OK" or "FAIL". Can be slow: never on the UI thread. */
    static native String runTest(int index);
}

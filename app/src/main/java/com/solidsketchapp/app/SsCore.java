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

    /** 0 if the C++ runtime self-test passed, else the number of the failed check. */
    static native int selfTest();

    /** Geometry test suite (primitives + exact CGAL booleans): one line per case, then a summary. Call it off the UI thread. */
    static native String runTests();
}

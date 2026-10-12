package com.solidsketchapp.app;

import android.webkit.WebView;

/**
 * Release builds: there is no license bypass. The debug version of this class (app/src/debug) can skip the gate;
 * this one never does. Do not add anything here. Checked by scripts/verify_release_no_bypass.sh.
 */
final class LicenseBypass {
    static final boolean AVAILABLE = false;

    private LicenseBypass() {}

    static boolean install(WebView web) { return false; }

    static void disableAndReload(WebView web) { web.reload(); }
}

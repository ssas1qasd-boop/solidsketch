package com.solidsketchapp.app;

import android.app.Activity;
import android.widget.LinearLayout;

/**
 * Release builds: there is no benchmark screen. The debug version of this class (app/src/debug) adds the button.
 * Checked by scripts/verify_release_no_bypass.sh.
 */
final class BenchmarkLauncher {
    private BenchmarkLauncher() {}

    static void addButton(Activity activity, LinearLayout row) {}
}

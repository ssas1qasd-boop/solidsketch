package com.solidsketchapp.app;

import android.app.Activity;
import android.widget.LinearLayout;

/**
 * Release builds: there is no native editor yet; the release app stays the web build with its license gate.
 * The debug version of this class (app/src/debug) adds the button. Checked by scripts/verify_release_no_bypass.sh.
 */
final class EditorLauncher {
    private EditorLauncher() {}

    static void addButton(Activity activity, LinearLayout row) {}

    /** Release: the web build with its license gate, always (no redirect). */
    static boolean redirect(Activity activity) { return false; }

    static boolean realGate(Activity activity) { return true; }
}

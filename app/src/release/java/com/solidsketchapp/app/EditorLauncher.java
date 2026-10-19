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
}

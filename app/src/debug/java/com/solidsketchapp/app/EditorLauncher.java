package com.solidsketchapp.app;

import android.app.Activity;
import android.content.Intent;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * Debug builds: adds the "Editor" button (milestone 5 native editor, owner decision D2) next to "3D viewer".
 * Release builds compile app/src/release/.../EditorLauncher.java instead, which adds nothing.
 */
final class EditorLauncher {
    private EditorLauncher() {}

    /** Owner 2026-12-03: debug builds open straight into the editor. ⋮ > Developer in the editor can still open this web
     *  build ([WEB]) and run it with the real license gate ([REAL_GATE]); then nothing is redirected. */
    static final String WEB = "ss.dev.web";
    static final String REAL_GATE = "ss.dev.realGate";

    /** Debug: starts the editor and returns true (the caller finishes), unless the web build was asked for. */
    static boolean redirect(Activity activity) {
        if (activity.getIntent() != null && activity.getIntent().getBooleanExtra(WEB, false)) return false;
        activity.startActivity(new Intent(activity, EditorActivity.class));
        activity.finish();
        return true;
    }

    /** Debug: the real license gate was asked for (⋮ > Developer > Web build with the real license gate). */
    static boolean realGate(Activity activity) {
        return activity.getIntent() != null && activity.getIntent().getBooleanExtra(REAL_GATE, false);
    }

    static void addButton(Activity activity, LinearLayout row) {
        float dp = activity.getResources().getDisplayMetrics().density;
        Button b = new Button(activity);
        b.setText("Editor");
        b.setAllCaps(false);
        b.setMinHeight((int) (48 * dp));
        b.setMinimumHeight((int) (48 * dp));
        b.setOnClickListener(v -> activity.startActivity(new Intent(activity, EditorActivity.class)));
        row.addView(b);
    }
}

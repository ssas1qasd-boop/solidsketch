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

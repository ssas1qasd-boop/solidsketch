package com.solidsketchapp.app;

import android.app.Activity;
import android.content.Intent;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * Debug builds: adds the "Benchmark" button (milestone 4 engine benchmark) next to "3D viewer".
 * Release builds compile app/src/release/.../BenchmarkLauncher.java instead, which adds nothing.
 */
final class BenchmarkLauncher {
    private BenchmarkLauncher() {}

    static void addButton(Activity activity, LinearLayout row) {
        float dp = activity.getResources().getDisplayMetrics().density;
        Button b = new Button(activity);
        b.setText("Benchmark");
        b.setAllCaps(false);
        b.setMinHeight((int) (48 * dp));
        b.setMinimumHeight((int) (48 * dp));
        b.setOnClickListener(v -> activity.startActivity(new Intent(activity, BenchmarkActivity.class)));
        row.addView(b);
    }
}

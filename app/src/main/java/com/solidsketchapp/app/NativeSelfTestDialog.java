package com.solidsketchapp.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Debug builds only (MainActivity calls it when BuildConfig.DEBUG): the native self-test dialog.
 * It opens at once and fills in as tests finish. Each geometry test runs on its own thread with a timeout, so a slow
 * or stuck test shows TIMEOUT and never blocks the dialog. The names of tests in progress are saved before they
 * start, so if the process dies (native crash, killed), the next start says which test was running, together with
 * Android's own record of how the previous run ended (API 30+).
 */
final class NativeSelfTestDialog {
    private static final long TIMEOUT_MS = 20_000;
    private static final String PREFS = "debug_native_selftest";
    private static final String KEY_RUNNING = "tests_in_progress";

    private final Activity activity;
    private final Runnable testLicenseGate;  // null if the license bypass is not active
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder header = new StringBuilder();
    private final StringBuilder lines = new StringBuilder();
    private final Set<String> inProgress = new LinkedHashSet<>();
    private volatile String progress = "";
    private volatile String current = null;
    private volatile long currentStart;
    private volatile boolean finished;
    private AlertDialog dialog;

    private NativeSelfTestDialog(Activity activity, Runnable testLicenseGate) {
        this.activity = activity;
        this.testLicenseGate = testLicenseGate;
    }

    static void show(Activity activity, Runnable testLicenseGate) {
        new NativeSelfTestDialog(activity, testLicenseGate).start();
    }

    private SharedPreferences prefs() { return activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private void start() {
        previousRun();
        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle("Native core self-test (debug build)")
                .setMessage(text())
                .setPositiveButton("OK", null)
                .setNeutralButton("3D viewer", (d, w) -> activity.startActivity(new Intent(activity, ViewerActivity.class)));
        if (testLicenseGate != null) b.setNegativeButton("Test license gate", (d, w) -> testLicenseGate.run());
        dialog = b.show();
        TextView msg = dialog.findViewById(android.R.id.message);
        if (msg != null) msg.setTextIsSelectable(true);
        Thread t = new Thread(this::runAll, "sscore-selftest");
        t.setDaemon(true);
        t.start();
        tick();
    }

    /** What happened to the previous run: our own marker, and Android's exit record. */
    private void previousRun() {
        String running = prefs().getString(KEY_RUNNING, null);
        if (running != null && !running.isEmpty())
            header.append("PREVIOUS RUN STOPPED during test: ").append(running).append('\n');
        prefs().edit().remove(KEY_RUNNING).commit();
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                ActivityManager am = (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
                List<ApplicationExitInfo> exits = am.getHistoricalProcessExitReasons(null, 0, 1);
                if (!exits.isEmpty()) {
                    ApplicationExitInfo e = exits.get(0);
                    header.append("Previous exit: ").append(reason(e.getReason()))
                          .append(", status ").append(e.getStatus())
                          .append(", ").append(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(e.getTimestamp())));
                    if (e.getDescription() != null) header.append(", ").append(e.getDescription());
                    header.append('\n');
                }
            } catch (Throwable ignored) { /* best effort */ }
        }
    }

    private void runAll() {
        Throwable err = SsCore.loadError();
        if (err != null) {
            add("Native library: FAILED to load: " + err);
            done("");
            return;
        }
        add("Native library: loaded");
        try {
            add("Build: " + SsCore.buildInfo());
            int rc = SsCore.selfTest();
            add("C++ runtime self-test: " + (rc == 0 ? "OK" : "FAILED (code " + rc + ")"));
            String occt = SsCore.occtInfo();
            add("OpenCASCADE: " + (occt == null ? "not in this build" : occt));
            add("Geometry tests (app path: Manifold first, CGAL fallback), timeout " + TIMEOUT_MS / 1000 + " s each:");
            final int n = SsCore.testCount();
            ExecutorService pool = Executors.newCachedThreadPool(r -> {
                Thread th = new Thread(r, "sscore-test");
                th.setDaemon(true);  // a stuck test must not keep the process alive
                return th;
            });
            int ok = 0, failed = 0, timedOut = 0;
            final long t0 = SystemClock.elapsedRealtime();
            for (int i = 0; i < n; i++) {
                final int index = i;
                final String name = SsCore.testName(i);
                if (name == null || name.isEmpty()) continue;  // a gap between the Sky number ranges
                progress = "running " + (i + 1) + "/" + n;
                current = name;
                currentStart = SystemClock.elapsedRealtime();
                markRunning(name, true);
                Future<String> f = pool.submit(() -> {
                    try { return SsCore.runTest(index); } finally { markRunning(name, false); }
                });
                String line;
                try {
                    line = f.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
                    if (line.startsWith("OK")) ok++; else failed++;
                } catch (TimeoutException e) {
                    line = "TIMEOUT " + name + "  still running after " + TIMEOUT_MS / 1000 + " s";
                    timedOut++;
                } catch (ExecutionException e) {
                    line = "FAIL " + name + "  " + e.getCause();
                    failed++;
                }
                add(line);
            }
            current = null;
            done(String.format(Locale.US, "Done: %d passed, %d failed, %d timed out, %.1f s",
                    ok, failed, timedOut, (SystemClock.elapsedRealtime() - t0) / 1000.0));
        } catch (Throwable t) {
            current = null;
            add("Native self-test crashed: " + t);
            done("");
        }
    }

    private synchronized void markRunning(String name, boolean running) {
        if (running) inProgress.add(name); else inProgress.remove(name);
        prefs().edit().putString(KEY_RUNNING, String.join(", ", inProgress)).commit();  // commit: must survive a crash
    }

    private void add(String line) {
        synchronized (lines) { lines.append(line).append('\n'); }
        ui.post(this::refresh);
    }

    private void done(String summary) {
        progress = summary;
        finished = true;
        ui.post(this::refresh);
    }

    private String text() {
        String live = current == null ? "" : String.format(Locale.US, "  running: %s (%d s)",
                current, (SystemClock.elapsedRealtime() - currentStart) / 1000);
        synchronized (lines) { return header + lines.toString() + progress + live; }
    }

    private void refresh() {
        if (dialog != null && dialog.isShowing() && !activity.isFinishing()) dialog.setMessage(text());
    }

    /** Once a second while a test runs, so a slow test is visible as it happens. */
    private void tick() {
        ui.postDelayed(() -> {
            if (dialog == null || !dialog.isShowing() || activity.isDestroyed()) return;
            refresh();
            if (!finished) tick();
        }, 1000);
    }

    private static String reason(int r) {
        switch (r) {
            case ApplicationExitInfo.REASON_CRASH: return "CRASH (Java)";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH_NATIVE";
            case ApplicationExitInfo.REASON_ANR: return "ANR";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "EXCESSIVE_RESOURCE_USAGE";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "EXIT_SELF";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "USER_REQUESTED";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "USER_STOPPED";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "INITIALIZATION_FAILURE";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "PERMISSION_CHANGE";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "DEPENDENCY_DIED";
            case ApplicationExitInfo.REASON_OTHER: return "OTHER";
            default: return "reason " + r;
        }
    }
}

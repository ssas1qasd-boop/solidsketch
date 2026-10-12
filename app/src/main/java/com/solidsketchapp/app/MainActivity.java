package com.solidsketchapp.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.graphics.Color;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewClientCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * SolidSketch for Android: the whole app is assets/index.html (the same file as the web version),
 * shown full screen in a WebView. Files are served from https://appassets.androidplatform.net so the
 * page runs as a normal secure web page (WebAssembly, localStorage and blobs all work).
 */
public class MainActivity extends Activity {
    private static final String HOME = "https://appassets.androidplatform.net/assets/index.html";
    private static final int PICK_FILE = 1;

    private WebView web;
    private TextView bypassBanner;  // debug builds only, while the license gate is skipped
    private ValueCallback<Uri[]> pendingChooser;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(web, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        setContentView(root);
        // Debug builds only: skip the license gate (see app/src/debug/.../LicenseBypass.java). Release: LicenseBypass is a
        // stub that always returns false, so the gate runs exactly as in the web build.
        if (BuildConfig.DEBUG && LicenseBypass.install(web)) {
            float dp = getResources().getDisplayMetrics().density;
            bypassBanner = new TextView(this);
            bypassBanner.setText("DEBUG – license skipped");
            bypassBanner.setTextColor(Color.WHITE);
            bypassBanner.setTextSize(11);
            bypassBanner.setBackgroundColor(Color.rgb(200, 30, 30));
            bypassBanner.setPadding((int) (8 * dp), (int) (2 * dp), (int) (8 * dp), (int) (2 * dp));
            root.addView(bypassBanner, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));
        }
        if (BuildConfig.DEBUG) showNativeCoreStatus();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // localStorage: settings and saved models
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);           // everything comes through the asset loader instead
        s.setAllowContentAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(false);       // pinch belongs to the 3D view, not to the page
        s.setSupportZoom(false);
        s.setTextZoom(100);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClientCompat() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                // links to the website, mail, Play Store: open outside the app
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { /* nothing to open it */ }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                // Exports are made as blob: links with a download name. A WebView cannot follow those,
                // so the link's file is handed to Java, which saves it in Downloads.
                view.evaluateJavascript(
                    "(function(){if(window.__ssDl)return;window.__ssDl=1;" +
                    "function save(a){var h=a.href||'';if(h.indexOf('blob:')!==0&&h.indexOf('data:')!==0)return false;" +
                    "fetch(h).then(function(r){return r.blob()}).then(function(b){var fr=new FileReader();" +
                    "fr.onload=function(){var d=String(fr.result);SolidSketchAndroid.saveFile(a.download||'solidsketch-file',b.type||'application/octet-stream',d.substring(d.indexOf(',')+1));};" +
                    "fr.readAsDataURL(b)});return true;}" +
                    "var c=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){if(this.hasAttribute('download')&&save(this))return;return c.apply(this,arguments)};" +
                    "document.addEventListener('click',function(e){var a=e.target&&e.target.closest&&e.target.closest('a[download]');if(a&&save(a))e.preventDefault()},true);" +
                    "})();", null);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            // the DXF/DWG import button (<input type=file>)
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pendingChooser != null) pendingChooser.onReceiveValue(null);
                pendingChooser = callback;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");   // DXF/DWG have no reliable MIME type on Android; the page checks the extension
                try { startActivityForResult(i, PICK_FILE); }
                catch (Exception e) { pendingChooser = null; return false; }
                return true;
            }
        });

        web.addJavascriptInterface(new Bridge(), "SolidSketchAndroid");
        if (state != null) web.restoreState(state); else web.loadUrl(HOME);
    }

    /** Called from the page with an exported file (base64). Saved to Downloads/SolidSketch. */
    private class Bridge {
        @JavascriptInterface
        public void saveFile(String name, String mime, String base64) {
            final String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            try {
                byte[] data = Base64.decode(base64, Base64.DEFAULT);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                    v.put(MediaStore.Downloads.MIME_TYPE, mime);
                    v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SolidSketch");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) throw new Exception("no storage");
                    try (OutputStream os = getContentResolver().openOutputStream(uri)) { os.write(data); }
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SolidSketch");
                    if (!dir.exists()) dir.mkdirs();
                    try (FileOutputStream os = new FileOutputStream(new File(dir, safe))) { os.write(data); }
                }
                toast("Saved to Downloads/SolidSketch/" + safe);
            } catch (Exception e) {
                toast("Couldn't save " + safe);
            }
        }
    }

    private void toast(final String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    // debug builds only: proves the native core (C++ via JNI) loads and runs on this phone.
    // The tests run off the UI thread; the results appear in a dialog, one per line (text can be selected and copied).
    private void showNativeCoreStatus() {
        new Thread(() -> {
            StringBuilder r = new StringBuilder();
            Throwable err = SsCore.loadError();
            if (err != null) {
                r.append("Native library: FAILED to load\n").append(err);
            } else {
                r.append("Native library: loaded\n");
                try {
                    r.append("Build: ").append(SsCore.buildInfo()).append('\n');
                    int rc = SsCore.selfTest();
                    r.append("C++ runtime self-test: ").append(rc == 0 ? "OK" : "FAILED (code " + rc + ")").append('\n');
                    r.append("\nGeometry tests (CGAL exact):\n").append(SsCore.runTests());
                } catch (Throwable t) {
                    r.append("Native self-test crashed: ").append(t);
                }
            }
            final String text = r.toString();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                AlertDialog.Builder b = new AlertDialog.Builder(this)
                        .setTitle("Native core self-test (debug build)")
                        .setMessage(text)
                        .setPositiveButton("OK", null)
                        .setNeutralButton("3D viewer", (dlg, which) -> startActivity(new Intent(this, ViewerActivity.class)));
                if (bypassBanner != null && bypassBanner.getVisibility() == View.VISIBLE) {
                    // run the real gate (real key, real server) until the app is restarted
                    b.setNegativeButton("Test license gate", (dlg, which) -> {
                        bypassBanner.setVisibility(View.GONE);
                        LicenseBypass.disableAndReload(web);
                    });
                }
                AlertDialog d = b.show();
                TextView msg = d.findViewById(android.R.id.message);
                if (msg != null) msg.setTextIsSelectable(true);
            });
        }, "sscore-selftest").start();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == PICK_FILE && pendingChooser != null) {
            Uri u = (res == RESULT_OK && data != null) ? data.getData() : null;
            pendingChooser.onReceiveValue(u != null ? new Uri[]{u} : null);
            pendingChooser = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() { super.onPause(); web.onPause(); }

    @Override
    protected void onResume() { super.onResume(); web.onResume(); }

    @Override
    protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}

package com.solidsketchapp.app;

import android.webkit.WebView;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.util.Collections;

/**
 * DEBUG BUILDS ONLY (this file is in app/src/debug; release builds compile app/src/release/.../LicenseBypass.java,
 * a stub that never bypasses anything). scripts/verify_release_no_bypass.sh proves the release APK has none of this.
 *
 * Skips the web build's license gate so the app can be tested without a key, without changing index.html:
 * a script injected before the page's own scripts makes the gate see a placeholder licence record and answers its
 * "validate" call locally. No key, secret or network call is involved, and nothing is written: a real stored
 * licence (from "Test license gate") is left untouched.
 */
final class LicenseBypass {
    static final boolean AVAILABLE = true;

    private static final String ORIGIN = "https://appassets.androidplatform.net";
    private static final String SCRIPT =
        "(function(){if(window.__ssDebugLicenseBypass)return;window.__ssDebugLicenseBypass=1;" +
        "var K='ss_license_v1',S=Storage.prototype,g=S.getItem,s=S.setItem,r=S.removeItem;" +
        // the gate reads this record; writes and deletes of the record are ignored so real storage is untouched
        "var rec=JSON.stringify({key:'DEBUG-BYPASS-NOT-A-KEY',instance:'debug',at:Date.now(),plan:'Debug'});" +
        "S.getItem=function(k){return (this===localStorage&&k===K)?rec:g.apply(this,arguments)};" +
        "S.setItem=function(k){if(this===localStorage&&k===K)return;return s.apply(this,arguments)};" +
        "S.removeItem=function(k){if(this===localStorage&&k===K)return;return r.apply(this,arguments)};" +
        // license API calls never leave the phone: validate answers 'valid, Yearly variant'
        "var API='https://api.lemonsqueezy.com/v1/licenses/',f=window.fetch;" +
        "window.fetch=function(u){if(typeof u==='string'&&u.indexOf(API)===0){" +
        "var d={valid:true,activated:true,meta:{variant_id:2224132},license_key:{status:'active'},instance:{id:'debug'}};" +
        "return Promise.resolve({json:function(){return Promise.resolve(d)}})}" +
        "return f.apply(this,arguments)};" +
        "console.log('DEBUG \\u2013 license skipped');})();";

    private static ScriptHandler handler;

    private LicenseBypass() {}

    /** Call before the first loadUrl. Returns true if the gate will be skipped. */
    static boolean install(WebView web) {
        if (!BuildConfig.DEBUG) return false;  // belt and braces: this class is only compiled into debug builds
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false;
        handler = WebViewCompat.addDocumentStartJavaScript(web, SCRIPT, Collections.singleton(ORIGIN));
        return true;
    }

    /** Turns the bypass off and reloads, so the real gate runs (until the app is restarted). */
    static void disableAndReload(WebView web) {
        if (handler != null) {
            handler.remove();
            handler = null;
        }
        web.reload();
    }
}

package com.solidsketchapp.z64probe;

import android.app.Activity;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.os.Bundle;
import android.util.Log;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;

/** Zip64 APK probe (owner 2026-12-06 14:35): reads the last model part of a >4 GiB APK (offset past 4 GiB) and logs its
 *  offset, length and SHA-256 under the tag Z64PROBE. Test app only, never shipped. */
public class Main extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        new Thread(new Runnable() { public void run() {
            String r;
            try { r = probe(); } catch (Throwable t) { r = "ERROR " + t; }
            Log.i("Z64PROBE", r);
            finish();
        } }).start();
    }

    private String probe() throws Exception {
        AssetManager am = getAssets();
        String[] names = am.list("model"); Arrays.sort(names);
        String last = names[names.length - 1];
        long off = -1, len = -1;
        try { AssetFileDescriptor fd = am.openFd("model/" + last); off = fd.getStartOffset(); len = fd.getLength(); fd.close(); }
        catch (Throwable t) { Log.i("Z64PROBE", "openFd failed: " + t); }
        MessageDigest md = MessageDigest.getInstance("SHA-256"); long tot = 0;
        InputStream in = am.open("model/" + last, AssetManager.ACCESS_STREAMING);
        byte[] buf = new byte[1 << 20]; int n;
        while ((n = in.read(buf)) > 0) { md.update(buf, 0, n); tot += n; }
        in.close();
        StringBuilder h = new StringBuilder(); for (byte x : md.digest()) h.append(String.format("%02x", x));
        return "OK parts=" + names.length + " last=" + last + " offset=" + off + " length=" + len + " read=" + tot + " sha256=" + h
            + " apk=" + getPackageCodePath();
    }
}

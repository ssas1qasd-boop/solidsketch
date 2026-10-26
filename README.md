# SolidSketch for Android (web build v27)

The Android app is a thin native shell around `app/src/main/assets/index.html`, which is
`reference/solidsketch_v27.html` exactly as it is on the web (v25 is kept in `reference/` for history). To ship a new version, replace that file and rebuild.

## What the shell does (app/src/main/java/com/solidsketchapp/app/MainActivity.java)
- Full-screen WebView, screen kept on, pinch goes to the 3D view (page zoom off).
- Serves the HTML from `https://appassets.androidplatform.net/assets/` (androidx.webkit asset loader),
  so WebAssembly (Manifold, OpenCascade), localStorage and blobs behave like a normal secure web page.
- Export (STL/OBJ zip, drawing zip): saved to **Downloads/SolidSketch/**.
- Import DXF/DWG: opens the Android file picker.
- Back button = browser back, otherwise closes the app. External links open in the browser.

## Build
Requirements: JDK 17+, Android SDK (platform 35). Then:

    ./gradlew assembleDebug          # app/build/outputs/apk/debug/solidsketch_v27-debug.apk
    ./gradlew assembleRelease        # signed release (needs keystore.properties, below)
    ./gradlew bundleRelease          # .aab for Google Play

Or open the folder in Android Studio and press Run. On GitHub, the included workflow builds the APK
on every push (Actions tab → Build APK → artifact).

## Release signing (Google Play)
Create a key once and keep it safe (losing it means you can't update the app):

    keytool -genkey -v -keystore solidsketch-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias solidsketch

Then create `keystore.properties` next to this README (it is git-ignored):

    storeFile=../solidsketch-release.jks
    storePassword=...
    keyAlias=solidsketch
    keyPassword=...

## Version numbers
`app/build.gradle` → `versionCode` (must go up for every Play upload) and `versionName`.
Package name: `com.solidsketchapp.app` (cannot change after the first Play upload).

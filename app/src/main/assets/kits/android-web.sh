#!/bin/bash
# Turns a web page or an HTML game into an Android project ready for android-build.sh:
#   android-web.sh <folder with index.html> <new project> "<App name>" <package, e.g. com.me.game> [portrait|landscape|any]
set -e
WEB=$(cd "${1:?folder with index.html}" && pwd); P="${2:?project folder}"; NAME="${3:?app name}"; PKG="${4:?package}"; SIDE="${5:-any}"
[ -f "$WEB/index.html" ] || { echo "No index.html in $WEB"; exit 1; }
echo "$PKG" | grep -qE '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$' || { echo "The package must look like com.me.game"; exit 1; }
case "$SIDE" in portrait) O=sensorPortrait;; landscape) O=sensorLandscape;; *) O=fullUser;; esac
SAFE=$(printf %s "$NAME" | sed "s/&/\&amp;/g; s/</\&lt;/g; s/\\\\/\\\\\\\\/g; s/'/\\\\'/g; s/\"/\\\\\"/g")
mkdir -p "$P/src/${PKG//.//}" "$P/res/values" "$P/res/drawable" "$P/assets"
rm -rf "$P/assets/www"; cp -r "$WEB" "$P/assets/www"
if [ ! -f "$P/AndroidManifest.xml" ]; then cat > "$P/AndroidManifest.xml" <<X
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$PKG" android:versionCode="1" android:versionName="1.0">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.VIBRATE" />
    <application android:label="@string/app_name" android:icon="@drawable/icon" android:hardwareAccelerated="true" android:theme="@android:style/Theme.Material.NoActionBar">
        <activity android:name=".MainActivity" android:exported="true" android:screenOrientation="$O"
            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboard|keyboardHidden|uiMode|density">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
X
fi
printf '<?xml version="1.0" encoding="utf-8"?>\n<resources><string name="app_name">%s</string></resources>\n' "$SAFE" > "$P/res/values/strings.xml"
[ -f "$P/res/drawable/icon.xml" ] || [ -f "$P/res/drawable/icon.png" ] || cat > "$P/res/drawable/icon.xml" <<'X'
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#141413" android:pathData="M0,0h108v108h-108z" />
    <path android:fillColor="#F0EEE6" android:pathData="M42,34l32,20l-32,20z" />
</vector>
X
J="$P/src/${PKG//.//}/MainActivity.java"
[ -f "$J" ] || { echo "package $PKG;"; cat <<'X'

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Shows the page in assets/www full screen. It is served as https://app.local, so modules, fetch and storage work. */
public class MainActivity extends Activity {
    private static final String HOST = "app.local";
    private static final Map<String, String> TYPES = new HashMap<>();
    static {
        String[] t = {"html", "text/html", "js", "text/javascript", "mjs", "text/javascript", "css", "text/css", "json", "application/json",
            "png", "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg", "webp", "image/webp", "gif", "image/gif", "svg", "image/svg+xml",
            "mp3", "audio/mpeg", "ogg", "audio/ogg", "wav", "audio/wav", "m4a", "audio/mp4", "mp4", "video/mp4", "webm", "video/webm",
            "woff2", "font/woff2", "woff", "font/woff", "ttf", "font/ttf", "wasm", "application/wasm", "txt", "text/plain"};
        for (int i = 0; i < t.length; i += 2) TYPES.put(t[i], t[i + 1]);
    }
    private WebView web;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath() == null || u.getPath().endsWith("/") ? (u.getPath() == null ? "/" : u.getPath()) + "index.html" : u.getPath();
                String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase();
                String type = TYPES.containsKey(ext) ? TYPES.get(ext) : "application/octet-stream";
                try {
                    return new WebResourceResponse(type, type.startsWith("text/") || ext.equals("json") || ext.equals("svg") ? "utf-8" : null, getAssets().open("www" + path));
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (HOST.equals(r.getUrl().getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception e) { /* nothing opens it */ }
                return true;
            }
        });
        setContentView(web);
        if (state != null) web.restoreState(state); else web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onPause() { super.onPause(); web.onPause(); web.pauseTimers(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); web.resumeTimers(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
X
} > "$J"
echo "Project: $P. Build it: android-build.sh $P"

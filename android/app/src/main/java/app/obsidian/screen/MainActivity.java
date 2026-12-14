package app.obsidian.screen;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/** Full-screen home screen that shows the Obsidian page. */
public class MainActivity extends Activity {

    static final String HOME_URL = "https://abdull2h90.github.io/obsidian/";
    private static final String HOME_HOST = "abdull2h90.github.io";
    private static final int REQ_LOCATION = 1;
    private static final int REQ_FILE = 2;
    static final int REQ_PERM = 9;
    private static final int REQ_WEBPERM = 10;

    private FrameLayout root;
    private WebView web;
    private WebView side;
    private View fullView;
    private WebChromeClient.CustomViewCallback fullCb;
    private SysBridge sys;
    private ValueCallback<Uri[]> fileCallback;
    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;
    private PermissionRequest webPerm;
    boolean keepAlive = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        setup(web);
        web.addJavascriptInterface(new MediaBridge(this), "ObsMedia");
        sys = new SysBridge(this, web);
        web.addJavascriptInterface(sys, "ObsSys");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return openOutside(request.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return openOutside(Uri.parse(url));
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                String u = req.getUrl().toString();
                if (!u.startsWith(HOME_URL + "_local/")) return null;
                return local(Uri.decode(req.getUrl().getLastPathSegment()), req.getRequestHeaders());
            }
        });

        web.setWebChromeClient(new Chrome() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                if (hasLocation()) {
                    callback.invoke(origin, true, true);
                } else {
                    geoOrigin = origin;
                    geoCallback = callback;
                    askLocation();
                }
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                String t = "audio/*";
                try {
                    String[] acc = params.getAcceptTypes();
                    if (acc != null && acc.length > 0 && acc[0] != null && !acc[0].isEmpty()) t = acc[0];
                } catch (Exception ignored) { }
                pick.setType(t);
                try {
                    startActivityForResult(Intent.createChooser(pick, "اختر ملف"), REQ_FILE);
                    return true;
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
            }

            /** Microphone / camera for the page (voice commands, a camera view). */
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    List<String> need = new ArrayList<>();
                    for (String r : request.getResources()) {
                        if (r.equals(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) need.add(Manifest.permission.RECORD_AUDIO);
                        if (r.equals(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) need.add(Manifest.permission.CAMERA);
                    }
                    List<String> missing = new ArrayList<>();
                    if (Build.VERSION.SDK_INT >= 23) for (String p : need) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
                    if (missing.isEmpty()) { request.grant(request.getResources()); return; }
                    webPerm = request;
                    requestPermissions(missing.toArray(new String[0]), REQ_WEBPERM);
                });
            }
        });

        if (!hasLocation() || (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("askedPhone", false))) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedPhone", true).apply();
            askLocation();
        }
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(HOME_URL);
    }

    private void setup(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
    }

    /** Shared by both windows: lets videos go full screen. */
    private class Chrome extends WebChromeClient {
        @Override
        public void onShowCustomView(View view, CustomViewCallback cb) {
            if (fullView != null) { cb.onCustomViewHidden(); return; }
            fullView = view;
            fullCb = cb;
            root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            hideBars();
        }

        @Override
        public void onHideCustomView() {
            if (fullView == null) return;
            root.removeView(fullView);
            fullView = null;
            if (fullCb != null) fullCb.onCustomViewHidden();
            fullCb = null;
        }
    }

    // ---------- side window: any web page (YouTube, a site) beside the screen, inside the app ----------

    /** Open url in a window placed by fractions of the screen (0–1). Works even where split screen isn't allowed. */
    void sideOpen(String url, float l, float t, float w, float h) {
        runOnUiThread(() -> {
            if (side == null) {
                side = new WebView(this);
                side.setBackgroundColor(Color.BLACK);
                setup(side);
                side.getSettings().setUserAgentString(side.getSettings().getUserAgentString().replace("; wv", ""));
                side.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                        String s = request.getUrl().getScheme();
                        if (s != null && s.startsWith("http")) return false;
                        try {
                            Intent i = new Intent(Intent.ACTION_VIEW, request.getUrl());
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(i);
                        } catch (Exception ignored) { }
                        return true;
                    }
                });
                side.setWebChromeClient(new Chrome());
                root.addView(side);
            }
            sidePlace(l, t, w, h);
            side.setVisibility(View.VISIBLE);
            if (url != null && !url.isEmpty()) side.loadUrl(url);
        });
    }

    void sidePlace(float l, float t, float w, float h) {
        runOnUiThread(() -> {
            if (side == null) return;
            int W = root.getWidth(), H = root.getHeight();
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(W * w), Math.round(H * h));
            lp.leftMargin = Math.round(W * l);
            lp.topMargin = Math.round(H * t);
            side.setLayoutParams(lp);
        });
    }

    void sideClose() {
        runOnUiThread(() -> {
            if (side == null) return;
            side.loadUrl("about:blank");
            root.removeView(side);
            side.destroy();
            side = null;
        });
    }

    void sideHide(boolean hide) {
        runOnUiThread(() -> { if (side != null) { side.setVisibility(hide ? View.GONE : View.VISIBLE); if (hide) side.onPause(); else side.onResume(); } });
    }

    void sideBack() {
        runOnUiThread(() -> { if (side != null && side.canGoBack()) side.goBack(); });
    }

    void sideJs(String js) {
        runOnUiThread(() -> { if (side != null) side.evaluateJavascript(js, null); });
    }

    /** Files saved by the page (downloads, tracks) served at HOME_URL/_local/NAME, with byte ranges for maps and audio. */
    private WebResourceResponse local(String name, java.util.Map<String, String> headers) {
        java.util.Map<String, String> h = new java.util.HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Accept-Ranges", "bytes");
        h.put("Cache-Control", "no-cache");
        try {
            java.io.File f = SysBridge.pageFile(this, name == null ? "" : name);
            if (!f.exists() || f.isDirectory()) return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new java.io.ByteArrayInputStream(new byte[0]));
            String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(android.webkit.MimeTypeMap.getFileExtensionFromUrl(f.getName()));
            if (mime == null) mime = "application/octet-stream";
            long len = f.length();
            String range = null;
            if (headers != null) for (java.util.Map.Entry<String, String> e : headers.entrySet()) if (e.getKey().equalsIgnoreCase("Range")) range = e.getValue();
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
            if (range != null && range.startsWith("bytes=")) {
                String[] p = range.substring(6).split("-", 2);
                long start, end;
                if (p[0].isEmpty()) { start = Math.max(0, len - Long.parseLong(p[1].trim())); end = len - 1; }
                else { start = Long.parseLong(p[0].trim()); end = p.length > 1 && !p[1].trim().isEmpty() ? Math.min(len - 1, Long.parseLong(p[1].trim())) : len - 1; }
                if (start > end || start >= len) { raf.close(); h.put("Content-Range", "bytes */" + len); return new WebResourceResponse(mime, null, 416, "Range Not Satisfiable", h, new java.io.ByteArrayInputStream(new byte[0])); }
                long n = end - start + 1;
                byte[] buf = new byte[(int) Math.min(n, 64L * 1024 * 1024)];
                raf.seek(start);
                raf.readFully(buf);
                raf.close();
                h.put("Content-Range", "bytes " + start + "-" + (start + buf.length - 1) + "/" + len);
                h.put("Content-Length", String.valueOf(buf.length));
                return new WebResourceResponse(mime, null, 206, "Partial Content", h, new java.io.ByteArrayInputStream(buf));
            }
            raf.close();
            h.put("Content-Length", String.valueOf(len));
            return new WebResourceResponse(mime, null, 200, "OK", h, new java.io.FileInputStream(f));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "utf-8", 500, "Error", h, new java.io.ByteArrayInputStream(new byte[0]));
        }
    }

    /** Links to other sites (Google Maps, Anghami, Spotify, YouTube) open in their own apps. */
    private boolean openOutside(Uri uri) {
        if (uri == null) return false;
        String host = uri.getHost();
        if (host != null && host.equalsIgnoreCase(HOME_HOST)) return false;
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        if (scheme.startsWith("http") && host != null && (host.contains("tile.openstreetmap") || host.contains("cdnjs") || host.contains("fonts."))) return false;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException ignored) {
        }
        return true;
    }

    private boolean hasLocation() {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void askLocation() {
        if (Build.VERSION.SDK_INT >= 23) {
            List<String> p = new ArrayList<>();
            p.add(Manifest.permission.ACCESS_FINE_LOCATION);
            p.add(Manifest.permission.ACCESS_COARSE_LOCATION);
            p.add(Manifest.permission.READ_PHONE_STATE);
            if (Build.VERSION.SDK_INT >= 26) p.add(Manifest.permission.ANSWER_PHONE_CALLS);
            requestPermissions(p.toArray(new String[0]), REQ_LOCATION);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_LOCATION) {
            boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            if (geoCallback != null) {
                geoCallback.invoke(geoOrigin, ok, true);
                geoCallback = null;
            }
            if (ok) web.reload();
        } else if (code == REQ_WEBPERM && webPerm != null) {
            boolean ok = true;
            for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) ok = false;
            if (ok) webPerm.grant(webPerm.getResources()); else webPerm.deny();
            webPerm = null;
        } else if (code == REQ_PERM) {
            StringBuilder b = new StringBuilder("{");
            for (int i = 0; i < perms.length; i++) {
                if (i > 0) b.append(',');
                b.append(org.json.JSONObject.quote(perms[i])).append(':').append(results.length > i && results[i] == PackageManager.PERMISSION_GRANTED);
            }
            sys.send("obsPerm", b.append('}').toString());
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == SysBridge.REQ_VOICE) { sys.voiceResult(result, data); return; }
        if (code == REQ_FILE && fileCallback != null) {
            Uri[] picked = null;
            if (result == RESULT_OK && data != null && data.getData() != null) picked = new Uri[]{data.getData()};
            fileCallback.onReceiveValue(picked);
            fileCallback = null;
        }
    }

    /** Steering-wheel and hardware keys are told to the page as window.obsKey({code,name}); they still work as usual. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && sys != null) {
            sys.send("obsKey", "{\"code\":" + e.getKeyCode() + ",\"name\":\"" + KeyEvent.keyCodeToString(e.getKeyCode()) + "\"}");
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
        if (sys != null) sys.send("obsFocus", hasFocus ? "1" : "0");
    }

    @SuppressWarnings("deprecation")
    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    public void onMultiWindowModeChanged(boolean inSplit) {
        super.onMultiWindowModeChanged(inSplit);
        if (sys != null) sys.send("obsSplit", inSplit ? "1" : "0");
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        if (sys != null) sys.send("obsShown", "1");
    }

    /** In split screen, or when the page asked to keep running (trip, tracks), it keeps going in the background. */
    @Override
    protected void onPause() {
        boolean split = Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode();
        if (!keepAlive && !split) web.onPause();
        if (sys != null) sys.send("obsShown", "0");
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (sys != null) sys.destroy();
        super.onDestroy();
    }

    /** As a home screen, Back never leaves the page; it closes a full-screen video or goes back in the side window first. */
    @Override
    public void onBackPressed() {
        if (fullView != null) { new Chrome().onHideCustomView(); return; }
        if (side != null && side.getVisibility() == View.VISIBLE && side.canGoBack()) { side.goBack(); return; }
        if (sys != null) sys.send("obsBack", "1");
        if (web.canGoBack()) web.goBack();
    }
}

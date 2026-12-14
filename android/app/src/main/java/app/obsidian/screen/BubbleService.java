package app.obsidian.screen;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import java.io.File;
import java.io.FileWriter;

/**
 * Keeps working while other apps are on screen:
 *  - a small floating window over other apps that shows a page of ours (speed, next prayer, next turn...)
 *  - recording the GPS track to a file (desert mode, trip log) even when the screen shows another app.
 */
public class BubbleService extends Service implements LocationListener {
    static final String CH = "obs_bg";
    private WindowManager wm;
    private WebView bubble;
    private WindowManager.LayoutParams lp;
    private boolean tracking = false;
    private String trackName = "track.csv";
    private long lastWrite = 0;

    static void start(Context c, Intent i) {
        i.setClass(c, BubbleService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "Obsidian", NotificationManager.IMPORTANCE_MIN);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setContentTitle("Obsidian").setContentText("شغّال").setSmallIcon(android.R.drawable.ic_menu_compass).setContentIntent(pi).setOngoing(true);
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, b.build(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(1, b.build());
        } catch (Exception e) {
            try { startForeground(1, b.build()); } catch (Exception ignored) { }
        }
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null) {
            String what = i.getStringExtra("what");
            if ("bubble".equals(what)) showBubble(i.getStringExtra("url"), i.getIntExtra("x", 20), i.getIntExtra("y", 20), i.getIntExtra("w", 220), i.getIntExtra("h", 120));
            else if ("bubbleOff".equals(what)) hideBubble();
            else if ("track".equals(what)) startTrack(i.getStringExtra("name"));
            else if ("trackOff".equals(what)) stopTrack();
        }
        if (bubble == null && !tracking) stopSelf();
        return START_STICKY;
    }

    static boolean canOverlay(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void showBubble(String url, int x, int y, int w, int h) {
        if (!canOverlay(this)) return;
        float d = getResources().getDisplayMetrics().density;
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (bubble == null) {
            bubble = new WebView(this);
            bubble.setBackgroundColor(Color.TRANSPARENT);
            WebSettings s = bubble.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setGeolocationEnabled(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            bubble.addJavascriptInterface(new Api(), "ObsBubble");
            int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
            lp = new WindowManager.LayoutParams((int) (w * d), (int) (h * d), type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = (int) (x * d);
            lp.y = (int) (y * d);
            try { wm.addView(bubble, lp); } catch (Exception e) { bubble = null; return; }
        } else {
            place(x, y, w, h);
        }
        bubble.loadUrl(url == null || url.isEmpty() ? MainActivity.HOME_URL + "#bubble" : url);
    }

    private void place(int x, int y, int w, int h) {
        if (bubble == null || lp == null) return;
        float d = getResources().getDisplayMetrics().density;
        if (w > 0) lp.width = (int) (w * d);
        if (h > 0) lp.height = (int) (h * d);
        lp.x = (int) (x * d);
        lp.y = (int) (y * d);
        try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) { }
    }

    private void hideBubble() {
        if (bubble != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) { }
            bubble.destroy();
            bubble = null;
        }
    }

    /** What the floating page can do. */
    private class Api {
        @JavascriptInterface
        public void move(int x, int y, int w, int h) { bubble.post(() -> place(x, y, w, h)); }

        @JavascriptInterface
        public void open() {
            Intent i = new Intent(BubbleService.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        }

        @JavascriptInterface
        public void close() {
            bubble.post(() -> { hideBubble(); if (!tracking) stopSelf(); });
        }
    }

    @SuppressLint("MissingPermission")
    private void startTrack(String name) {
        if (name != null && !name.isEmpty()) trackName = name.replaceAll("[^A-Za-z0-9_.-]", "_");
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000, 5, this);
            tracking = true;
        } catch (Exception ignored) { }
    }

    private void stopTrack() {
        try { ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this); } catch (Exception ignored) { }
        tracking = false;
    }

    @Override
    public void onLocationChanged(Location l) {
        long now = System.currentTimeMillis();
        if (now - lastWrite < 1500) return;
        lastWrite = now;
        File dir = new File(getFilesDir(), "page");
        dir.mkdirs();
        try (FileWriter w = new FileWriter(new File(dir, trackName), true)) {
            w.write(now + "," + l.getLatitude() + "," + l.getLongitude() + "," + (l.hasAltitude() ? l.getAltitude() : "") + "," + (l.hasSpeed() ? l.getSpeed() : "") + "," + (l.hasBearing() ? l.getBearing() : "") + "\n");
        } catch (Exception ignored) { }
    }

    @Override public void onStatusChanged(String p, int s, Bundle e) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    @Override
    public void onDestroy() {
        hideBubble();
        stopTrack();
        super.onDestroy();
    }
}

package app.obsidian.screen;

import android.app.Activity;
import android.app.ActivityOptions;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * General tools for the page, so new features can be added from the page alone
 * without installing the app again: apps and split screen, any intent, sensors,
 * voice, speech, brightness, volume, files and Bluetooth.
 */
public class SysBridge implements SensorEventListener {
    static final int REQ_VOICE = 7;
    private final Activity act;
    private final WebView web;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SensorManager sm;
    private final float[] rot = new float[9];
    private final float[] ori = new float[3];
    private float[] grav, mag;
    private float azimuth = -1, pressure = 0, light = -1;

    public SysBridge(Activity a, WebView w) { act = a; web = w; }

    /** Bridge version and what it can do, so the page knows which features to show. */
    @JavascriptInterface
    public String caps() {
        return "{\"v\":4,\"backup\":1,\"local\":1,\"download\":1,\"serial\":1,\"duck\":1,\"net\":1,\"side\":1,\"float\":1,\"track\":1,\"events\":1,\"keys\":1,\"notify\":1,\"media\":1,\"perm\":1,\"apps\":1,\"split\":1,\"intent\":1,\"sensors\":1,\"voice\":1,\"tts\":1,\"bright\":1,\"volume\":1,\"files\":1,\"bt\":1}";
    }

    // ---------- apps ----------

    /** Launchable apps: [{p:package, n:name, c:category}] */
    @JavascriptInterface
    public String launchers() {
        JSONArray a = new JSONArray();
        try {
            PackageManager pm = act.getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (ResolveInfo r : list) {
                String p = r.activityInfo.packageName;
                if (p.equals(act.getPackageName()) || !seen.add(p)) continue;
                JSONObject o = new JSONObject();
                o.put("p", p);
                o.put("n", String.valueOf(r.loadLabel(pm)));
                int cat = -1;
                if (Build.VERSION.SDK_INT >= 26) cat = r.activityInfo.applicationInfo.category;
                o.put("c", cat);
                a.put(o);
            }
        } catch (Exception ignored) { }
        return a.toString();
    }

    /** App icon as a data: URL (PNG). */
    @JavascriptInterface
    public String icon(String pkg, int size) {
        try {
            Drawable d = act.getPackageManager().getApplicationIcon(pkg);
            int s = size > 0 && size < 512 ? size : 96;
            Bitmap b;
            if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) {
                b = Bitmap.createScaledBitmap(((BitmapDrawable) d).getBitmap(), s, s, true);
            } else {
                b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, s, s);
                d.draw(c);
            }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
            return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    /** Open an app. mode: "full" or "split" (beside this screen, if the screen allows it). */
    @JavascriptInterface
    public boolean launch(String pkg, String mode) {
        try {
            Intent i = act.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if ("split".equals(mode) && Build.VERSION.SDK_INT >= 24) {
                i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            }
            act.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Is this screen currently shown beside another app? */
    @JavascriptInterface
    public boolean inSplit() {
        return Build.VERSION.SDK_INT >= 24 && act.isInMultiWindowMode();
    }

    @JavascriptInterface
    public void appInfo(String pkg) {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception ignored) { }
    }

    /**
     * Start any intent from JSON: {action, data, type, pkg, cls, flags, extras:{}, split:true, service:true, broadcast:true}
     * Covers navigation ("google.navigation:q=..."), dialling, sharing, opening settings pages and more.
     */
    @JavascriptInterface
    public boolean intent(String json) {
        try {
            JSONObject j = new JSONObject(json);
            Intent i = new Intent();
            if (j.has("action")) i.setAction(j.getString("action"));
            Uri data = j.has("data") ? Uri.parse(j.getString("data")) : null;
            String type = j.optString("type", null);
            if (data != null && type != null) i.setDataAndType(data, type);
            else if (data != null) i.setData(data);
            else if (type != null) i.setType(type);
            if (j.has("pkg") && j.has("cls")) i.setComponent(new ComponentName(j.getString("pkg"), j.getString("cls")));
            else if (j.has("pkg")) i.setPackage(j.getString("pkg"));
            if (j.has("category")) i.addCategory(j.getString("category"));
            JSONObject ex = j.optJSONObject("extras");
            if (ex != null) {
                Iterator<String> it = ex.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    Object v = ex.get(k);
                    if (v instanceof Integer) i.putExtra(k, (Integer) v);
                    else if (v instanceof Long) i.putExtra(k, (Long) v);
                    else if (v instanceof Double) i.putExtra(k, (Double) v);
                    else if (v instanceof Boolean) i.putExtra(k, (Boolean) v);
                    else i.putExtra(k, String.valueOf(v));
                }
            }
            if (j.optBoolean("broadcast")) { act.sendBroadcast(i); return true; }
            if (j.optBoolean("service")) return act.startService(i) != null;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | j.optInt("flags", 0));
            if (j.optBoolean("split") && Build.VERSION.SDK_INT >= 24) {
                i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            }
            act.startActivity(i);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- sensors ----------

    @JavascriptInterface
    public void sensorsOn() {
        act.runOnUiThread(() -> {
            try {
                if (sm == null) sm = (SensorManager) act.getSystemService(Context.SENSOR_SERVICE);
                int r = SensorManager.SENSOR_DELAY_UI;
                Sensor s;
                if ((s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)) != null) sm.registerListener(this, s, r);
                if ((s = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)) != null) sm.registerListener(this, s, r);
                if ((s = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)) != null) sm.registerListener(this, s, r);
                if ((s = sm.getDefaultSensor(Sensor.TYPE_LIGHT)) != null) sm.registerListener(this, s, r);
            } catch (Exception ignored) { }
        });
    }

    @JavascriptInterface
    public void sensorsOff() {
        act.runOnUiThread(() -> { try { if (sm != null) sm.unregisterListener(this); } catch (Exception ignored) { } });
    }

    /** {az: compass heading or -1, hpa: air pressure or 0, alt: altitude from pressure or null, lux: light or -1} */
    @JavascriptInterface
    public String sensors() {
        try {
            JSONObject o = new JSONObject();
            o.put("az", azimuth);
            o.put("hpa", pressure);
            if (pressure > 0) o.put("alt", SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, pressure));
            o.put("lux", light);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        switch (e.sensor.getType()) {
            case Sensor.TYPE_ACCELEROMETER: grav = e.values.clone(); break;
            case Sensor.TYPE_MAGNETIC_FIELD: mag = e.values.clone(); break;
            case Sensor.TYPE_PRESSURE: pressure = e.values[0]; return;
            case Sensor.TYPE_LIGHT: light = e.values[0]; return;
            default: return;
        }
        if (grav != null && mag != null && SensorManager.getRotationMatrix(rot, null, grav, mag)) {
            SensorManager.getOrientation(rot, ori);
            azimuth = (float) ((Math.toDegrees(ori[0]) + 360) % 360);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int a) { }

    // ---------- voice & speech ----------

    /** Listen once; the result arrives in window.obsVoice(text) ("" if nothing). */
    @JavascriptInterface
    public boolean listen(String lang) {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang == null || lang.isEmpty() ? "ar-SA" : lang);
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "تكلّم");
            act.runOnUiThread(() -> {
                try { act.startActivityForResult(i, REQ_VOICE); } catch (Exception e) { send("obsVoice", ""); }
            });
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    void voiceResult(int result, Intent data) {
        String t = "";
        if (result == Activity.RESULT_OK && data != null) {
            java.util.ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) t = r.get(0);
        }
        send("obsVoice", t);
    }

    /** Speak text aloud (Arabic by default). */
    @JavascriptInterface
    public void say(String text, String lang) {
        act.runOnUiThread(() -> {
            try {
                if (tts == null) {
                    tts = new TextToSpeech(act, st -> {
                        ttsReady = st == TextToSpeech.SUCCESS;
                        if (ttsReady) speak(text, lang);
                    });
                } else if (ttsReady) speak(text, lang);
            } catch (Exception ignored) { }
        });
    }

    private void speak(String text, String lang) {
        try {
            tts.setLanguage(Locale.forLanguageTag(lang == null || lang.isEmpty() ? "ar-SA" : lang));
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "obs");
        } catch (Exception ignored) { }
    }

    // ---------- screen & sound ----------

    /** Screen brightness for this app, 0.02–1; -1 returns to the screen's own setting. */
    @JavascriptInterface
    public void bright(float v) {
        act.runOnUiThread(() -> {
            try {
                WindowManager.LayoutParams lp = act.getWindow().getAttributes();
                lp.screenBrightness = v < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : Math.max(0.02f, Math.min(1f, v));
                act.getWindow().setAttributes(lp);
            } catch (Exception ignored) { }
        });
    }

    /** Music volume {now, max}. */
    @JavascriptInterface
    public String volume() {
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            return "{\"now\":" + am.getStreamVolume(AudioManager.STREAM_MUSIC) + ",\"max\":" + am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) + "}";
        } catch (Exception e) {
            return "{}";
        }
    }

    @JavascriptInterface
    public void setVolume(int v) {
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(0, Math.min(v, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))), AudioManager.FLAG_SHOW_UI);
        } catch (Exception ignored) { }
    }

    // ---------- files (tracks, logs) kept inside the app ----------

    static File pageFile(Context c, String name) {
        String n = name.replaceAll("[^A-Za-z0-9_.-]", "_");
        File dir = new File(c.getFilesDir(), "page");
        dir.mkdirs();
        return new File(dir, n);
    }

    private File file(String name) { return pageFile(act, name); }

    /**
     * Download a big file into the app (offline map of the region, Quran recitations, adhan).
     * Progress arrives in window.obsDl({name, done, total, ok, end}); the page then reads it at
     * https://abdull2h90.github.io/obsidian/_local/NAME — works with no internet.
     */
    @JavascriptInterface
    public void download(String url, String name) {
        new Thread(() -> {
            File tmp = pageFile(act, name + ".part"), out = pageFile(act, name);
            long done = 0, total = -1;
            boolean ok = false;
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                total = c.getContentLengthLong();
                long lastSent = 0;
                try (java.io.InputStream in = c.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) > 0) {
                        o.write(b, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastSent > 700) { lastSent = now; send("obsDl", "{\"name\":" + JSONObject.quote(name) + ",\"done\":" + done + ",\"total\":" + total + "}"); }
                    }
                }
                ok = (total < 0 || done == total) && tmp.renameTo(out);
            } catch (Exception ignored) { }
            if (!ok) tmp.delete();
            send("obsDl", "{\"name\":" + JSONObject.quote(name) + ",\"done\":" + done + ",\"total\":" + total + ",\"ok\":" + ok + ",\"end\":true}");
        }).start();
    }

    /** Size in bytes of a saved file, or -1. */
    @JavascriptInterface
    public long size(String name) { File f = file(name); return f.exists() ? f.length() : -1; }

    /** Free space left for downloads, in MB. */
    @JavascriptInterface
    public long freeMb() { return act.getFilesDir().getUsableSpace() / (1024 * 1024); }

    @JavascriptInterface
    public boolean save(String name, String text) {
        try (FileOutputStream o = new FileOutputStream(file(name))) {
            o.write(text.getBytes("UTF-8"));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @JavascriptInterface
    public String load(String name) {
        File f = file(name);
        if (!f.exists()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    @JavascriptInterface
    public String files() {
        JSONArray a = new JSONArray();
        File[] l = new File(act.getFilesDir(), "page").listFiles();
        if (l != null) for (File f : l) a.put(f.getName());
        return a.toString();
    }

    @JavascriptInterface
    public boolean remove(String name) { return file(name).delete(); }

    // ---------- Bluetooth: which phone is connected ----------

    /** Names of Bluetooth devices connected for audio or calls; the result arrives in window.obsBt([...]). */
    @JavascriptInterface
    public void btConnected() {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null || !ad.isEnabled()) { send("obsBt", "[]"); return; }
            final int[] profiles = {BluetoothProfile.A2DP, BluetoothProfile.HEADSET};
            final JSONArray out = new JSONArray();
            final int[] left = {profiles.length};
            for (int p : profiles) {
                boolean ok = ad.getProfileProxy(act, new BluetoothProfile.ServiceListener() {
                    @Override
                    public void onServiceConnected(int profile, BluetoothProfile proxy) {
                        try {
                            for (BluetoothDevice d : proxy.getConnectedDevices()) {
                                String n = d.getName();
                                boolean dup = false;
                                for (int k = 0; k < out.length(); k++) if (out.optString(k).equals(n)) dup = true;
                                if (n != null && !dup) out.put(n);
                            }
                        } catch (Exception ignored) { }
                        try { ad.closeProfileProxy(profile, proxy); } catch (Exception ignored) { }
                        if (--left[0] == 0) send("obsBt", out.toString());
                    }

                    @Override
                    public void onServiceDisconnected(int profile) { }
                }, p);
                if (!ok && --left[0] == 0) send("obsBt", out.toString());
            }
        } catch (Exception e) {
            send("obsBt", "[]");
        }
    }


    // ---------- side window inside the app (any site beside the screen) ----------

    private MainActivity main() { return act instanceof MainActivity ? (MainActivity) act : null; }

    /** Open a web page (YouTube, a site) in a window over part of the screen; l,t,w,h are fractions 0–1. */
    @JavascriptInterface
    public void sideOpen(String url, float l, float t, float w, float h) { if (main() != null) main().sideOpen(url, l, t, w, h); }

    @JavascriptInterface
    public void sidePlace(float l, float t, float w, float h) { if (main() != null) main().sidePlace(l, t, w, h); }

    @JavascriptInterface
    public void sideHide(boolean hide) { if (main() != null) main().sideHide(hide); }

    @JavascriptInterface
    public void sideClose() { if (main() != null) main().sideClose(); }

    @JavascriptInterface
    public void sideBack() { if (main() != null) main().sideBack(); }

    /** Run a small script in the side page (pause / play a video when the car moves). */
    @JavascriptInterface
    public void sideJs(String js) { if (main() != null) main().sideJs(js); }

    /** Keep the page running while another app is on screen (trip, timers). */
    @JavascriptInterface
    public void keepAlive(boolean on) { if (main() != null) main().keepAlive = on; }

    // ---------- floating window over other apps & background GPS track ----------

    @JavascriptInterface
    public boolean canFloat() { return BubbleService.canOverlay(act); }

    /** Ask Android for "show over other apps" (opens its settings page). */
    @JavascriptInterface
    public void askFloat() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception ignored) { }
    }

    /** Floating window (sizes in dp) showing url, or our page with #bubble when url is empty. */
    @JavascriptInterface
    public boolean floatOn(String url, int x, int y, int w, int h) {
        if (!canFloat()) return false;
        Intent i = new Intent().putExtra("what", "bubble").putExtra("url", url).putExtra("x", x).putExtra("y", y).putExtra("w", w).putExtra("h", h);
        try { BubbleService.start(act, i); return true; } catch (Exception e) { return false; }
    }

    @JavascriptInterface
    public void floatOff() {
        try { BubbleService.start(act, new Intent().putExtra("what", "bubbleOff")); } catch (Exception ignored) { }
    }

    /** Record the GPS track to a file even while other apps are shown; read it with load(name). */
    @JavascriptInterface
    public boolean trackOn(String name) {
        try { BubbleService.start(act, new Intent().putExtra("what", "track").putExtra("name", name)); return true; } catch (Exception e) { return false; }
    }

    @JavascriptInterface
    public void trackOff() {
        try { BubbleService.start(act, new Intent().putExtra("what", "trackOff")); } catch (Exception ignored) { }
    }

    // ---------- permissions, events, notifications, clipboard ----------

    /** Ask for Android permissions, e.g. "android.permission.RECORD_AUDIO"; the answer arrives in window.obsPerm({...}). */
    @JavascriptInterface
    public void askPerm(String names) {
        if (Build.VERSION.SDK_INT < 23) return;
        act.runOnUiThread(() -> { try { act.requestPermissions(names.split(","), MainActivity.REQ_PERM); } catch (Exception ignored) { } });
    }

    @JavascriptInterface
    public boolean hasPerm(String name) {
        return Build.VERSION.SDK_INT < 23 || act.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED;
    }

    private final java.util.HashMap<String, android.content.BroadcastReceiver> rx = new java.util.HashMap<>();

    /**
     * Listen for a system broadcast (screen off, power, the head unit's own events such as ignition or reverse gear);
     * each one arrives in window.obsEvent({action, extras}).
     */
    @JavascriptInterface
    public boolean on(String action) {
        if (rx.containsKey(action)) return true;
        android.content.BroadcastReceiver r = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("action", i.getAction());
                    JSONObject ex = new JSONObject();
                    Bundle b = i.getExtras();
                    if (b != null) for (String k : b.keySet()) { Object v = b.get(k); ex.put(k, v == null ? JSONObject.NULL : String.valueOf(v)); }
                    o.put("extras", ex);
                    if (i.getDataString() != null) o.put("data", i.getDataString());
                    send("obsEvent", o.toString());
                } catch (Exception ignored) { }
            }
        };
        try {
            android.content.IntentFilter f = new android.content.IntentFilter(action);
            if (Build.VERSION.SDK_INT >= 33) act.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            else act.registerReceiver(r, f);
            rx.put(action, r);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @JavascriptInterface
    public void off(String action) {
        android.content.BroadcastReceiver r = rx.remove(action);
        if (r != null) try { act.unregisterReceiver(r); } catch (Exception ignored) { }
    }

    /** Show an Android notification (seen even while another app fills the screen). */
    @JavascriptInterface
    public void notify(int id, String title, String text) {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) act.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new android.app.NotificationChannel("obs_msg", "تنبيهات", android.app.NotificationManager.IMPORTANCE_HIGH));
            Intent open = new Intent(act, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(act, id, open, android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
            android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new android.app.Notification.Builder(act, "obs_msg") : new android.app.Notification.Builder(act);
            b.setContentTitle(title).setContentText(text).setSmallIcon(android.R.drawable.ic_dialog_info).setContentIntent(pi).setAutoCancel(true);
            nm.notify(id, b.build());
        } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public void unnotify(int id) {
        try { ((android.app.NotificationManager) act.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(id); } catch (Exception ignored) { }
    }

    @JavascriptInterface
    public void copy(String text) {
        act.runOnUiThread(() -> {
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("obsidian", text));
            } catch (Exception ignored) { }
        });
    }

    /** Keep the screen on (true) or let the head unit decide (false). */
    @JavascriptInterface
    public void screenOn(boolean on) {
        act.runOnUiThread(() -> {
            if (on) act.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    // ---------- our own player on the steering-wheel buttons (Quran, adhkar) ----------

    private android.media.session.MediaSession ms;

    /** While on, the steering-wheel / media buttons come to the page as window.obsKey({media:"play|pause|next|prev|stop"}). */
    @JavascriptInterface
    public void mediaOn(String title, boolean playing) {
        act.runOnUiThread(() -> {
            try {
                if (ms == null) {
                    ms = new android.media.session.MediaSession(act, "obsidian");
                    ms.setCallback(new android.media.session.MediaSession.Callback() {
                        @Override public void onPlay() { send("obsKey", "{\"media\":\"play\"}"); }
                        @Override public void onPause() { send("obsKey", "{\"media\":\"pause\"}"); }
                        @Override public void onSkipToNext() { send("obsKey", "{\"media\":\"next\"}"); }
                        @Override public void onSkipToPrevious() { send("obsKey", "{\"media\":\"prev\"}"); }
                        @Override public void onStop() { send("obsKey", "{\"media\":\"stop\"}"); }
                    });
                }
                ms.setMetadata(new android.media.MediaMetadata.Builder().putString(android.media.MediaMetadata.METADATA_KEY_TITLE, title).build());
                ms.setPlaybackState(new android.media.session.PlaybackState.Builder()
                        .setActions(android.media.session.PlaybackState.ACTION_PLAY | android.media.session.PlaybackState.ACTION_PAUSE
                                | android.media.session.PlaybackState.ACTION_PLAY_PAUSE | android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT
                                | android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS | android.media.session.PlaybackState.ACTION_STOP)
                        .setState(playing ? android.media.session.PlaybackState.STATE_PLAYING : android.media.session.PlaybackState.STATE_PAUSED, 0, 1f).build());
                ms.setActive(true);
            } catch (Exception ignored) { }
        });
    }

    @JavascriptInterface
    public void mediaOff() {
        act.runOnUiThread(() -> { try { if (ms != null) { ms.setActive(false); ms.release(); ms = null; } } catch (Exception ignored) { } });
    }


    // ---------- Bluetooth serial: OBD readers (ELM327) and other Bluetooth gadgets ----------

    private android.bluetooth.BluetoothSocket sock;

    /** Paired Bluetooth devices [{n:name, a:address}]. */
    @JavascriptInterface
    public String btPaired() {
        JSONArray a = new JSONArray();
        try {
            for (BluetoothDevice d : BluetoothAdapter.getDefaultAdapter().getBondedDevices()) {
                JSONObject o = new JSONObject();
                o.put("n", d.getName());
                o.put("a", d.getAddress());
                a.put(o);
            }
        } catch (Exception ignored) { }
        return a.toString();
    }

    /** Connect to a paired device; text it sends arrives in window.obsSerial(text), state in window.obsSerialState(state). */
    @JavascriptInterface
    public void serialOpen(String address) {
        serialClose();
        new Thread(() -> {
            try {
                BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
                try { ad.cancelDiscovery(); } catch (Exception ignored) { }
                BluetoothDevice d = ad.getRemoteDevice(address);
                android.bluetooth.BluetoothSocket s = d.createRfcommSocketToServiceRecord(java.util.UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"));
                s.connect();
                sock = s;
                send("obsSerialState", "open");
                java.io.InputStream in = s.getInputStream();
                byte[] b = new byte[1024];
                int n;
                while ((n = in.read(b)) > 0) send("obsSerial", new String(b, 0, n, "ISO-8859-1"));
            } catch (Exception e) {
                send("obsSerialState", "error");
            }
            send("obsSerialState", "closed");
        }).start();
    }

    @JavascriptInterface
    public boolean serialWrite(String text) {
        try { sock.getOutputStream().write(text.getBytes("ISO-8859-1")); return true; } catch (Exception e) { return false; }
    }

    @JavascriptInterface
    public void serialClose() {
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
        sock = null;
    }

    // ---------- sound: lower the music while the page speaks (adhan, directions, reminders) ----------

    private AudioManager.OnAudioFocusChangeListener focus;

    @SuppressWarnings("deprecation")
    @JavascriptInterface
    public void duck(boolean on) {
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            if (focus == null) focus = f -> { };
            if (on) am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            else am.abandonAudioFocus(focus);
        } catch (Exception ignored) { }
    }

    /** Pause other music fully (true) for something important, or give it back (false). */
    @SuppressWarnings("deprecation")
    @JavascriptInterface
    public void hush(boolean on) {
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            if (focus == null) focus = f -> { };
            if (on) am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
            else am.abandonAudioFocus(focus);
        } catch (Exception ignored) { }
    }

    // ---------- network ----------

    /** {online, wifi, name} — name is the Wi-Fi network (the phone's hotspot) when Android allows it. */
    @SuppressWarnings("deprecation")
    @JavascriptInterface
    public String net() {
        try {
            JSONObject o = new JSONObject();
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) act.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
            o.put("online", ni != null && ni.isConnected());
            o.put("wifi", ni != null && ni.getType() == android.net.ConnectivityManager.TYPE_WIFI);
            try {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) act.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                String n = wm.getConnectionInfo().getSSID();
                if (n != null) o.put("name", n.replace("\"", ""));
            } catch (Exception ignored) { }
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    /** Open one of Android's settings pages, e.g. "android.settings.WIFI_SETTINGS", "android.settings.BLUETOOTH_SETTINGS". */
    @JavascriptInterface
    public void settings(String action) {
        try {
            Intent i = new Intent(action == null || action.isEmpty() ? android.provider.Settings.ACTION_SETTINGS : action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception ignored) { }
    }


    // ---------- automatic backup kept in Download, so it survives uninstalling the app ----------

    /** Write the settings to Download/Obsidian-backup.json (no permission needed on Android 10+). */
    @JavascriptInterface
    public boolean backup(String json) {
        try {
            byte[] data = json.getBytes("UTF-8");
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentResolver cr = act.getContentResolver();
                android.content.SharedPreferences sp = act.getSharedPreferences("obs", Context.MODE_PRIVATE);
                String old = sp.getString("bkUri", null);
                if (old != null) {
                    try (java.io.OutputStream o = cr.openOutputStream(Uri.parse(old), "wt")) {
                        if (o != null) { o.write(data); return true; }
                    } catch (Exception ignored) { }
                }
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "Obsidian-backup.json");
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json");
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/");
                Uri u = cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return false;
                try (java.io.OutputStream o = cr.openOutputStream(u, "wt")) { o.write(data); }
                sp.edit().putString("bkUri", u.toString()).apply();
                return true;
            } else {
                File d = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
                d.mkdirs();
                try (FileOutputStream o = new FileOutputStream(new File(d, "Obsidian-backup.json"))) { o.write(data); }
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- helpers ----------

    /** Call window[fn](arg) on the page; arg is passed as a JSON value or a string. */
    void send(String fn, String arg) {
        final String a = arg == null ? "null" : (arg.startsWith("[") || arg.startsWith("{") ? arg : JSONObject.quote(arg));
        act.runOnUiThread(() -> {
            try { web.evaluateJavascript("window." + fn + "&&window." + fn + "(" + a + ")", null); } catch (Exception ignored) { }
        });
    }

    void destroy() {
        serialClose();
        for (String a : new java.util.ArrayList<>(rx.keySet())) off(a);
        mediaOff();
        try { if (sm != null) sm.unregisterListener(this); } catch (Exception ignored) { }
        try { if (tts != null) tts.shutdown(); } catch (Exception ignored) { }
    }
}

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
        return "{\"v\":1,\"apps\":1,\"split\":1,\"intent\":1,\"sensors\":1,\"voice\":1,\"tts\":1,\"bright\":1,\"volume\":1,\"files\":1,\"bt\":1}";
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

    private File file(String name) {
        String n = name.replaceAll("[^A-Za-z0-9_.-]", "_");
        File dir = new File(act.getFilesDir(), "page");
        dir.mkdirs();
        return new File(dir, n);
    }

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

    // ---------- helpers ----------

    /** Call window[fn](arg) on the page; arg is passed as a JSON value or a string. */
    void send(String fn, String arg) {
        final String a = arg == null ? "null" : (arg.startsWith("[") || arg.startsWith("{") ? arg : JSONObject.quote(arg));
        act.runOnUiThread(() -> {
            try { web.evaluateJavascript("window." + fn + "&&window." + fn + "(" + a + ")", null); } catch (Exception ignored) { }
        });
    }

    void destroy() {
        try { if (sm != null) sm.unregisterListener(this); } catch (Exception ignored) { }
        try { if (tts != null) tts.shutdown(); } catch (Exception ignored) { }
    }
}

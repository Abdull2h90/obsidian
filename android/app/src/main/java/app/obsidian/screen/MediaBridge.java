package app.obsidian.screen;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.os.Build;
import android.service.notification.StatusBarNotification;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import org.json.JSONArray;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Lets the page see what SoundCloud / Spotify / any player is playing and control it. */
public class MediaBridge {
    private final Activity act;
    private String artKey = "";
    private String artData = "";

    public MediaBridge(Activity a) { act = a; }

    @JavascriptInterface
    public boolean hasAccess() {
        String s = Settings.Secure.getString(act.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(act.getPackageName());
    }

    @JavascriptInterface
    public void openAccess() {
        try {
            Intent i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            try {
                Intent i = new Intent(Settings.ACTION_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(i);
            } catch (Exception ignored) { }
        }
    }

    /** The session that is playing right now, or null. */
    private MediaController playing() {
        if (!hasAccess()) return null;
        try {
            MediaSessionManager m = (MediaSessionManager) act.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> list = m.getActiveSessions(new ComponentName(act, MediaListener.class));
            if (list == null) return null;
            for (MediaController c : list) {
                PlaybackState p = c.getPlaybackState();
                if (p != null && p.getState() == PlaybackState.STATE_PLAYING) return c;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private MediaController current() {
        if (!hasAccess()) return null;
        try {
            MediaSessionManager m = (MediaSessionManager) act.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> list = m.getActiveSessions(new ComponentName(act, MediaListener.class));
            if (list == null || list.isEmpty()) return null;
            for (MediaController c : list) {
                PlaybackState p = c.getPlaybackState();
                if (p != null && p.getState() == PlaybackState.STATE_PLAYING) return c;
            }
            return list.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    private long position(PlaybackState p) {
        if (p == null) return 0;
        long pos = p.getPosition();
        if (p.getState() == PlaybackState.STATE_PLAYING && p.getLastPositionUpdateTime() > 0) {
            pos += (long) ((SystemClock.elapsedRealtime() - p.getLastPositionUpdateTime()) * p.getPlaybackSpeed());
        }
        return Math.max(0, pos);
    }

    @JavascriptInterface
    public String state() {
        JSONObject o = new JSONObject();
        try {
            o.put("access", hasAccess());
            MediaController c = current();
            if (c == null) return o.toString();
            PlaybackState p = c.getPlaybackState();
            MediaMetadata md = c.getMetadata();
            String pkg = c.getPackageName();
            o.put("pkg", pkg);
            try {
                PackageManager pm = act.getPackageManager();
                o.put("app", pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString());
            } catch (Exception e) { o.put("app", pkg); }
            o.put("playing", p != null && p.getState() == PlaybackState.STATE_PLAYING);
            o.put("pos", position(p));
            if (md != null) {
                String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                if (t == null) t = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (a == null) a = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                if (a == null) a = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
                o.put("title", t == null ? "" : t);
                o.put("artist", a == null ? "" : a);
                o.put("dur", md.getLong(MediaMetadata.METADATA_KEY_DURATION));
                String key = pkg + "|" + t + "|" + a;
                if (!key.equals(artKey)) {
                    artKey = key;
                    artData = encodeArt(md);
                }
                o.put("art", artData.isEmpty() ? "" : String.valueOf(artKey.hashCode()));
            }
        } catch (Exception ignored) { }
        return o.toString();
    }

    @JavascriptInterface
    public String art() { return artData; }

    private String encodeArt(MediaMetadata md) {
        try {
            Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (b == null) return "";
            int w = b.getWidth(), h = b.getHeight();
            float s = 360f / Math.max(w, h);
            if (s < 1f) b = Bitmap.createScaledBitmap(b, Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)), true);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 85, out);
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    @JavascriptInterface
    public void cmd(String what) {
        // Something playing (an app here, or the phone over Bluetooth) gets the command directly.
        // Otherwise the system media keys go to whatever played last, including the phone's Bluetooth audio.
        MediaController c = playing();
        if (c == null) { key(what); return; }
        MediaController.TransportControls t = c.getTransportControls();
        PlaybackState p = c.getPlaybackState();
        switch (what) {
            case "toggle":
                if (p != null && p.getState() == PlaybackState.STATE_PLAYING) t.pause(); else t.play();
                break;
            case "next": t.skipToNext(); break;
            case "prev": t.skipToPrevious(); break;
            case "restart": t.seekTo(0); break;
            case "fwd": t.seekTo(position(p) + 15000); break;
            case "back": t.seekTo(Math.max(0, position(p) - 15000)); break;
            default: break;
        }
    }

    @JavascriptInterface
    public void seek(double ms) {
        MediaController c = current();
        if (c != null) c.getTransportControls().seekTo((long) ms);
    }

    @JavascriptInterface
    public void openApp() {
        MediaController c = current();
        if (c == null) return;
        try {
            Intent i = act.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
            if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); act.startActivity(i); }
        } catch (Exception ignored) { }
    }

    /** Without notification access we press the media keys, and also hand the key straight to every
     *  app on the screen that listens for media buttons (the screen's Bluetooth music app among them). */
    private void key(String what) {
        int code;
        switch (what) {
            case "toggle": code = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; break;
            case "next": code = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case "prev": code = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            default: return;
        }
        long t = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0);
        KeyEvent up = new KeyEvent(t, t + 20, KeyEvent.ACTION_UP, code, 0);
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(down);
            am.dispatchMediaKeyEvent(up);
        } catch (Exception ignored) { }
        String mode = act.getSharedPreferences("obs", Context.MODE_PRIVATE).getString("keymode", "bt");
        if (mode.equals("system")) return;
        // FYT screens (SYU-Android): the Bluetooth music is driven by com.syu.music services
        if (mode.equals("bt") || mode.equals("fyt")) {
            String svc = what.equals("next") ? "BtavNextService" : what.equals("prev") ? "BtavPrevService" : "BtavPlayPauseService";
            if (startSvc("com.syu.music", "com.syu.music." + svc) && mode.equals("fyt")) return;
        }
        if (mode.equals("fyt")) return;
        for (String pkg : mediaApps()) {
            if (mode.equals("bt") && !btLike(pkg)) continue;
            if (!mode.equals("all") && !mode.equals("bt") && !mode.equals(pkg)) continue;
            for (KeyEvent e : new KeyEvent[]{down, up}) {
                try {
                    Intent i = new Intent(Intent.ACTION_MEDIA_BUTTON);
                    i.setPackage(pkg);
                    i.putExtra(Intent.EXTRA_KEY_EVENT, e);
                    act.sendBroadcast(i);
                } catch (Exception ignored) { }
            }
        }
    }

    private static boolean btLike(String p) {
        String l = p.toLowerCase();
        return l.contains("bt") || l.contains("bluetooth") || l.contains("a2dp");
    }

    /** Start another app's service; true if Android accepted it. */
    @JavascriptInterface
    public boolean startSvc(String pkg, String cls) {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(pkg, cls));
            return act.startService(i) != null;
        } catch (Exception e) {
            return false;
        }
    }

    @JavascriptInterface
    public boolean hasPkg(String pkg) {
        try { act.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    /** Apps (other than this one) that receive media buttons, Bluetooth / music apps first. */
    private java.util.List<String> mediaApps() {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            for (android.content.pm.ResolveInfo r : act.getPackageManager().queryBroadcastReceivers(new Intent(Intent.ACTION_MEDIA_BUTTON), 0)) {
                String p = r.activityInfo.packageName;
                if (p.equals(act.getPackageName()) || out.contains(p)) continue;
                String l = p.toLowerCase();
                if (l.contains("bt") || l.contains("bluetooth") || l.contains("music") || l.contains("a2dp")) out.add(0, p); else out.add(p);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Which app gets the buttons: "bt" (default: Bluetooth apps), "all", "system" (media keys only) or one package name. */
    @JavascriptInterface
    public void setKeyMode(String m) {
        act.getSharedPreferences("obs", Context.MODE_PRIVATE).edit().putString("keymode", m == null || m.isEmpty() ? "bt" : m).apply();
    }

    @JavascriptInterface
    public String mediaAppList() {
        JSONArray a = new JSONArray();
        PackageManager pm = act.getPackageManager();
        for (String p : mediaApps()) {
            JSONObject o = new JSONObject();
            try {
                o.put("pkg", p);
                String label = p;
                try { label = pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString(); } catch (Exception ignored) { }
                o.put("name", label);
            } catch (Exception ignored) { }
            a.put(o);
        }
        return a.toString();
    }

    // ---------- incoming calls ----------

    /** 1 = answer, 2 = decline / hang up, 0 = other. */
    static int kind(String t) {
        String s = t.toLowerCase();
        String[] yes = {"answer", "accept", "pick", "رد", "إجابة", "اجابة", "قبول", "接听"};
        String[] no = {"decline", "reject", "hang", "end", "refuse", "رفض", "إنهاء", "انهاء", "إغلاق", "挂断", "拒绝"};
        for (String k : no) if (s.contains(k)) return 2;
        for (String k : yes) if (s.contains(k)) return 1;
        return 0;
    }

    private boolean perm(String p) {
        return Build.VERSION.SDK_INT < 23 || act.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    /** 0 idle, 1 ringing, 2 in a call — from the screen's own phone service, if it uses it. */
    private int sysState() {
        try {
            if (!perm(Manifest.permission.READ_PHONE_STATE)) return 0;
            TelephonyManager tm = (TelephonyManager) act.getSystemService(Context.TELEPHONY_SERVICE);
            int s = tm.getCallState();
            return s == TelephonyManager.CALL_STATE_RINGING ? 1 : s == TelephonyManager.CALL_STATE_OFFHOOK ? 2 : 0;
        } catch (Exception e) { return 0; }
    }

    @JavascriptInterface
    public String call() {
        JSONObject o = new JSONObject();
        try {
            StatusBarNotification c = MediaListener.call;
            if (c != null) {
                Notification n = c.getNotification();
                o.put("on", true);
                o.put("name", MediaListener.text(n.extras, Notification.EXTRA_TITLE));
                o.put("text", MediaListener.text(n.extras, Notification.EXTRA_TEXT));
                boolean ans = false, dec = false;
                JSONArray a = new JSONArray();
                if (n.actions != null) for (Notification.Action x : n.actions) {
                    String t = x.title == null ? "" : x.title.toString();
                    a.put(t);
                    int k = kind(t);
                    if (k == 1) ans = true;
                    if (k == 2) dec = true;
                }
                o.put("actions", a);
                o.put("canAnswer", ans);
                o.put("canEnd", dec);
                o.put("ringing", ans);
                return o.toString();
            }
            int s = sysState();
            if (s != 0) {
                o.put("on", true);
                o.put("name", "");
                o.put("ringing", s == 1);
                o.put("canAnswer", s == 1);
                o.put("canEnd", true);
            }
        } catch (Exception ignored) { }
        return o.toString();
    }

    private boolean fire(int want) {
        StatusBarNotification c = MediaListener.call;
        if (c == null || c.getNotification().actions == null) return false;
        for (Notification.Action x : c.getNotification().actions) {
            if (x.title != null && kind(x.title.toString()) == want && x.actionIntent != null) {
                try { x.actionIntent.send(); return true; } catch (Exception ignored) { }
            }
        }
        return false;
    }

    @JavascriptInterface
    @SuppressWarnings("MissingPermission")
    public void answer() {
        if (fire(1)) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && perm(Manifest.permission.ANSWER_PHONE_CALLS)) {
                ((TelecomManager) act.getSystemService(Context.TELECOM_SERVICE)).acceptRingingCall();
                return;
            }
        } catch (Exception ignored) { }
        key2(KeyEvent.KEYCODE_HEADSETHOOK);
    }

    @JavascriptInterface
    @SuppressWarnings({"MissingPermission", "deprecation"})
    public void decline() {
        if (fire(2)) return;
        try {
            if (Build.VERSION.SDK_INT >= 28 && perm(Manifest.permission.ANSWER_PHONE_CALLS)) {
                ((TelecomManager) act.getSystemService(Context.TELECOM_SERVICE)).endCall();
                return;
            }
        } catch (Exception ignored) { }
        key2(KeyEvent.KEYCODE_ENDCALL);
    }

    /** Brings the screen's own call app to the front (for the keypad, switching to the phone, etc.). */
    @JavascriptInterface
    public void openCall() {
        StatusBarNotification c = MediaListener.call;
        try {
            Notification n = c == null ? null : c.getNotification();
            if (n != null && n.contentIntent != null) { n.contentIntent.send(); return; }
            if (n != null && n.fullScreenIntent != null) { n.fullScreenIntent.send(); }
        } catch (Exception ignored) { }
    }

    private void key2(int code) {
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        } catch (Exception ignored) { }
    }

    // ---------- version and support info ----------

    @JavascriptInterface
    public String appVer() { return "9"; }

    /** What the screen exposes: players and notifications (helps match this head unit's call app). */
    @JavascriptInterface
    public String diag() {
        StringBuilder b = new StringBuilder();
        b.append("access=").append(hasAccess()).append('\n');
        try {
            MediaSessionManager m = (MediaSessionManager) act.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController c : m.getActiveSessions(new ComponentName(act, MediaListener.class))) {
                PlaybackState p = c.getPlaybackState();
                b.append("player ").append(c.getPackageName()).append(" state=").append(p == null ? -1 : p.getState()).append('\n');
            }
        } catch (Exception e) { b.append("players: ").append(e.getClass().getSimpleName()).append('\n'); }
        try {
            MediaListener l = MediaListener.inst;
            if (l != null) for (StatusBarNotification s : l.getActiveNotifications()) {
                Notification n = s.getNotification();
                b.append("notif ").append(s.getPackageName()).append(" cat=").append(n.category);
                if (n.actions != null) for (Notification.Action a : n.actions) b.append(" [").append(a.title).append(']');
                b.append('\n');
            }
        } catch (Exception e) { b.append("notifs: ").append(e.getClass().getSimpleName()).append('\n'); }
        b.append("model=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" android=").append(Build.VERSION.RELEASE).append('\n');
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            b.append("musicActive=").append(am.isMusicActive()).append('\n');
        } catch (Exception ignored) { }
        b.append("keymode=").append(act.getSharedPreferences("obs", Context.MODE_PRIVATE).getString("keymode", "bt")).append('\n');
        b.append("mediaButtons=").append(mediaApps()).append('\n');
        b.append("syuMusic=").append(hasPkg("com.syu.music")).append(" syuBt=").append(hasPkg("com.syu.bt")).append('\n');
        b.append("apps=").append(apps()).append('\n');
        b.append("phone=").append(sysState());
        return b.toString();
    }

    // ---------- general tools, so the page can tune media control later without reinstalling ----------

    /** Press any key code. target: "system" (media keys), "bt", "all" or a package name. */
    @JavascriptInterface
    public void sendKey(int code, String target) {
        long t = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0);
        KeyEvent up = new KeyEvent(t, t + 20, KeyEvent.ACTION_UP, code, 0);
        if (target == null || target.isEmpty() || target.equals("system")) {
            try {
                AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
                am.dispatchMediaKeyEvent(down);
                am.dispatchMediaKeyEvent(up);
            } catch (Exception ignored) { }
            return;
        }
        for (String pkg : mediaApps()) {
            if (target.equals("bt") && !btLike(pkg)) continue;
            if (!target.equals("all") && !target.equals("bt") && !target.equals(pkg)) continue;
            for (KeyEvent e : new KeyEvent[]{down, up}) {
                try {
                    Intent i = new Intent(Intent.ACTION_MEDIA_BUTTON);
                    i.setPackage(pkg);
                    i.putExtra(Intent.EXTRA_KEY_EVENT, e);
                    act.sendBroadcast(i);
                } catch (Exception ignored) { }
            }
        }
    }

    /** Send any broadcast (for screens whose Bluetooth app listens to its own commands).
     *  extras: JSON object of strings, numbers and booleans. */
    @JavascriptInterface
    public void broadcast(String action, String pkg, String extras) {
        try {
            Intent i = new Intent(action);
            if (pkg != null && !pkg.isEmpty()) i.setPackage(pkg);
            if (extras != null && !extras.isEmpty()) {
                JSONObject o = new JSONObject(extras);
                java.util.Iterator<String> k = o.keys();
                while (k.hasNext()) {
                    String n = k.next();
                    Object v = o.get(n);
                    if (v instanceof Integer) i.putExtra(n, (Integer) v);
                    else if (v instanceof Long) i.putExtra(n, (Long) v);
                    else if (v instanceof Boolean) i.putExtra(n, (Boolean) v);
                    else if (v instanceof Double) i.putExtra(n, (Double) v);
                    else i.putExtra(n, String.valueOf(v));
                }
            }
            act.sendBroadcast(i);
        } catch (Exception ignored) { }
    }

    /** Every installed app with its package name, so we can spot the screen's Bluetooth / music app. */
    @JavascriptInterface
    public String apps() {
        JSONArray a = new JSONArray();
        try {
            PackageManager pm = act.getPackageManager();
            for (android.content.pm.ApplicationInfo ai : pm.getInstalledApplications(0)) {
                String p = ai.packageName.toLowerCase();
                if (p.startsWith("com.android.") && !p.contains("bluetooth") && !p.contains("music")) continue;
                if (p.startsWith("com.google.") || p.startsWith("android")) continue;
                a.put(ai.packageName + " | " + pm.getApplicationLabel(ai));
            }
        } catch (Exception ignored) { }
        return a.toString();
    }

    @JavascriptInterface
    public boolean musicActive() {
        try { return ((AudioManager) act.getSystemService(Context.AUDIO_SERVICE)).isMusicActive(); } catch (Exception e) { return false; }
    }
}

package app.obsidian.screen;

import android.app.Activity;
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

    /** Without notification access we can still press the media keys. */
    private void key(String what) {
        int code;
        switch (what) {
            case "toggle": code = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; break;
            case "next": code = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case "prev": code = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            default: return;
        }
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        } catch (Exception ignored) { }
    }
}

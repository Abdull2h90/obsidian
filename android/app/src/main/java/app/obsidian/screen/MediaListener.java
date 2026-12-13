package app.obsidian.screen;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Notification access lets us see and control what is playing, and spot the head unit's
 * incoming-call notification (from the phone over Bluetooth) so the page can answer or decline it.
 */
public class MediaListener extends NotificationListenerService {
    static volatile StatusBarNotification call;
    static volatile MediaListener inst;

    private static final String[] CALLISH = {"bluetooth", ".bt", "bt.", "phone", "dialer", "incall", "telecom", "call", "hfp"};

    static boolean isCall(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null) return false;
        if (n.actions == null || n.actions.length == 0) return false;
        // A call notification must offer answer / decline / hang up; this skips "missed call" notices.
        if (!Notification.CATEGORY_CALL.equals(n.category)) {
            String p = sbn.getPackageName().toLowerCase();
            boolean pkg = false;
            for (String k : CALLISH) if (p.contains(k)) { pkg = true; break; }
            if (!pkg) return false;
        }
        for (Notification.Action a : n.actions) {
            if (a.title != null && MediaBridge.kind(a.title.toString()) != 0) return true;
        }
        return false;
    }

    @Override
    public void onListenerConnected() {
        inst = this;
        try {
            for (StatusBarNotification s : getActiveNotifications()) if (isCall(s)) call = s;
        } catch (Exception ignored) { }
    }

    @Override
    public void onListenerDisconnected() { inst = null; }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (isCall(sbn)) call = sbn;
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        StatusBarNotification c = call;
        if (c != null && c.getKey().equals(sbn.getKey())) call = null;
    }

    static String text(Bundle ex, String key) {
        if (ex == null) return "";
        CharSequence c = ex.getCharSequence(key);
        return c == null ? "" : c.toString();
    }
}

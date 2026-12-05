package com.rafjaeger.philipspclink;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Enabled by the user in "Notification access". It lets the app read the
 * playing media (title/artist for the stereo display) and forwards new
 * notifications (WhatsApp, e-mail...) to the display, like the Windows app.
 */
public class MediaListener extends NotificationListenerService {
    interface Sink {
        void notification(String app, String title, String body);
    }

    static volatile Sink sink;
    private String lastKey = "";
    private long lastAt;

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        Sink s = sink;
        if (s == null || sbn == null) return;
        try {
            if (getPackageName().equals(sbn.getPackageName())) return;
            Notification n = sbn.getNotification();
            if (n == null || sbn.isOngoing() || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            if (Notification.CATEGORY_TRANSPORT.equals(n.category) || Notification.CATEGORY_PROGRESS.equals(n.category)) return;
            Bundle extras = n.extras;
            if (extras == null) return;
            CharSequence title = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence text = extras.getCharSequence(Notification.EXTRA_TEXT);
            if (title == null && text == null) return;
            // The same notification is often updated several times in a row.
            String key = sbn.getPackageName() + "|" + title + "|" + text;
            long now = System.currentTimeMillis();
            if (key.equals(lastKey) && now - lastAt < 10000) return;
            lastKey = key;
            lastAt = now;
            s.notification(appName(sbn.getPackageName()), title == null ? "" : title.toString(),
                text == null ? "" : text.toString());
        } catch (Exception ignored) {
        }
    }

    private String appName(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(info).toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}

package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;

@TargetApi(26)
public final class Api26NotificationWrapper {
    private Api26NotificationWrapper() {}

    /** Creates the low-importance channel (if needed) and returns a builder on it. */
    public static Notification.Builder newBuilder(Context context, String channelId, String channelName) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.createNotificationChannel(
                    new NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_LOW));
        }
        return new Notification.Builder(context, channelId);
    }
}

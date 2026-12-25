package io.github.drawerdev.aichat;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import io.github.drawerdev.aichat.compat.Api26NotificationWrapper;
import io.github.drawerdev.aichat.onboarding.OnboardingLogic;
import io.github.drawerdev.aichat.util.I18n;

/**
 * Keeps the process alive while the user signs in to OpenRouter in the browser, so the local
 * receiver is still there for the redirect. It does nothing else.
 */
public final class SignInService extends Service {
    private static final String CHANNEL_ID = "signin";
    private static final int NOTIFICATION_ID = 1;

    public static void start(Context c) {
        if (!OnboardingLogic.useLoginService(Build.VERSION.SDK_INT)) {
            return;
        }
        try {
            c.startService(new Intent(c, SignInService.class));
        } catch (Exception ignored) {
            // The sign-in goes on without it.
        }
    }

    public static void stop(Context c) {
        try {
            c.stopService(new Intent(c, SignInService.class));
        } catch (Exception ignored) {
            // Nothing else to do.
        }
    }

    // No foregroundServiceType: useLoginService() never starts this on Android 14+, where it is required.
    @SuppressLint("ForegroundServiceType")
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (Build.VERSION.SDK_INT < 21) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (Exception e) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Only reached on API 21+ (see onStartCommand). */
    @TargetApi(21)
    private Notification buildNotification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = Api26NotificationWrapper.newBuilder(this, CHANNEL_ID, I18n.tr("Sign-in", "ログイン"));
        } else {
            b = new Notification.Builder(this);
        }
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        b.setContentTitle(I18n.tr("Signing in to OpenRouter", "OpenRouter にログイン中"));
        String text = I18n.tr("When you're done, come back to HauntChat",
                "終わったら、HauntChat に戻ってください");
        b.setContentText(text);
        // The one-line text is cut off on narrow screens; the expanded view shows all of it.
        b.setStyle(new Notification.BigTextStyle().bigText(text));
        b.setSmallIcon(R.drawable.ic_stat_signin);
        b.setOngoing(true);
        b.setContentIntent(PendingIntent.getActivity(this, 0,
                ReturnActivity.bringToFrontIntent(this), piFlags));
        return b.build();
    }
}

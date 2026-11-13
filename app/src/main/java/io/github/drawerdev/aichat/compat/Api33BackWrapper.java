package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.app.Activity;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

@TargetApi(33)
public final class Api33BackWrapper {
    private Api33BackWrapper() {}

    public static Object register(Activity activity, final Runnable onBackAction) {
        OnBackInvokedDispatcher dispatcher = activity.getOnBackInvokedDispatcher();
        OnBackInvokedCallback callback = new OnBackInvokedCallback() {
            @Override
            public void onBackInvoked() {
                if (onBackAction != null) {
                    onBackAction.run();
                }
            }
        };
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        return callback;
    }

    public static void unregister(Activity activity, Object token) {
        if (token instanceof OnBackInvokedCallback) {
            activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) token);
        }
    }
}

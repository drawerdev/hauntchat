package io.github.drawerdev.aichat.compat;

import android.content.Context;
import android.os.Build;

public final class ClipboardHelper {
    private ClipboardHelper() {}

    public static void copyText(Context context, String text) {
        if (context == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 11) {
            Api11ClipboardWrapper.copyText(context, text);
        } else {
            copyLegacy(context, text);
        }
    }

    @SuppressWarnings("deprecation")
    private static void copyLegacy(Context context, String text) {
        android.text.ClipboardManager manager =
                (android.text.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setText(text != null ? text : "");
        }
    }
}

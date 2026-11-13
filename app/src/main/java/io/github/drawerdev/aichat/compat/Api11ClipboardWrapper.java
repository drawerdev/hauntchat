package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

@TargetApi(11)
public final class Api11ClipboardWrapper {
    private Api11ClipboardWrapper() {}

    public static void copyText(Context context, String text) {
        if (context == null) {
            return;
        }
        ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager == null) {
            return;
        }
        String value = text != null ? text : "";
        ClipData clip = ClipData.newPlainText("AI Chat", value);
        manager.setPrimaryClip(clip);
    }
}

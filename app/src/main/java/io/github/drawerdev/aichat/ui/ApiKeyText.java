package io.github.drawerdev.aichat.ui;

import io.github.drawerdev.aichat.util.I18n;

/** Pure text and decisions for the API key row in Settings. Never returns more of a key than its last 4 characters. */
public final class ApiKeyText {
    public static final int SAVE_NOTHING = 0;
    public static final int SAVE_KEY = 1;
    public static final int SAVE_CONFIRM_DELETE = 2;

    private ApiKeyText() {
    }

    /** Shown in Settings for the stored key. */
    public static String status(String storedKey) {
        String k = storedKey == null ? "" : storedKey.trim();
        if (k.length() == 0) {
            return I18n.tr("Not set", "未設定");
        }
        if (k.length() < 8) {
            return I18n.tr("Set", "設定済み");
        }
        String last4 = k.substring(k.length() - 4);
        return I18n.tr("Set (…" + last4 + ")", "設定済み（…" + last4 + "）");
    }

    /** What "Save" in the change dialog does. input and stored are compared trimmed. */
    public static int saveAction(String input, String stored) {
        String in = input == null ? "" : input.trim();
        String st = stored == null ? "" : stored.trim();
        if (in.length() == 0) {
            return st.length() == 0 ? SAVE_NOTHING : SAVE_CONFIRM_DELETE;
        }
        return in.equals(st) ? SAVE_NOTHING : SAVE_KEY;
    }
}

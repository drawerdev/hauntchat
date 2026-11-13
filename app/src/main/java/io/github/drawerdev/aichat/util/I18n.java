package io.github.drawerdev.aichat.util;

import java.util.Locale;

/**
 * Lightweight bilingual helper (English / Japanese) supporting runtime switching
 * across API 9 to API 36 without Activity recreation or resource-context issues.
 */
public final class I18n {
    public static final String LANG_AUTO = "auto";
    public static final String LANG_EN = "en";
    public static final String LANG_JA = "ja";

    private static volatile String languageMode = LANG_AUTO;

    private I18n() {}

    public static String normalizeMode(String mode) {
        if (LANG_EN.equalsIgnoreCase(mode)) {
            return LANG_EN;
        }
        if (LANG_JA.equalsIgnoreCase(mode)) {
            return LANG_JA;
        }
        return LANG_AUTO;
    }

    public static void setLanguageMode(String mode) {
        languageMode = normalizeMode(mode);
    }

    public static String getLanguageMode() {
        return languageMode;
    }

    public static boolean isJapanese() {
        String mode = languageMode;
        if (LANG_JA.equals(mode)) {
            return true;
        }
        if (LANG_EN.equals(mode)) {
            return false;
        }
        Locale def = Locale.getDefault();
        return def != null && "ja".equalsIgnoreCase(def.getLanguage());
    }

    public static String tr(String en, String ja) {
        return isJapanese() ? ja : en;
    }

    public static Locale getSpeechLocale() {
        return isJapanese() ? Locale.JAPAN : Locale.US;
    }
}

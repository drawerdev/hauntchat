package io.github.drawerdev.aichat.util;

import android.content.res.Configuration;

/** Pure helpers for physical-keyboard handling (kept free of Android calls so they can be tested). */
public final class HardKeyboard {

    // KeyEvent meta-state bits, written out because some are newer than API 9.
    private static final int META_ALT_ON = 0x2;
    private static final int META_SHIFT_ON = 0x1;
    private static final int META_CTRL_ON = 0x1000;
    private static final int META_META_ON = 0x10000;

    /** Line breaks closer together than this, from the third on, come from a held key. */
    static final long KEY_REPEAT_LIMIT_MS = 300L;

    private HardKeyboard() {
    }

    /**
     * True when a physical keyboard is usable: the keyboard type is QWERTY or 12-key and
     * it is not reported as hidden (closed slider and the like).
     */
    public static boolean isPresent(int keyboard, int hardKeyboardHidden) {
        boolean typed = keyboard == Configuration.KEYBOARD_QWERTY
                || keyboard == Configuration.KEYBOARD_12KEY;
        return typed && hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES;
    }

    public static final String MODE_AUTO = "auto";
    public static final String MODE_ON = "on";
    public static final String MODE_OFF = "off";

    /** Unknown or missing values fall back to auto. */
    public static String normalizeMode(String mode) {
        if (MODE_ON.equals(mode) || MODE_OFF.equals(mode)) {
            return mode;
        }
        return MODE_AUTO;
    }

    /** Auto follows the device configuration; on and off override it. */
    public static boolean isEnabled(String mode, int keyboard, int hardKeyboardHidden) {
        String m = normalizeMode(mode);
        if (MODE_ON.equals(m)) {
            return true;
        }
        if (MODE_OFF.equals(m)) {
            return false;
        }
        return isPresent(keyboard, hardKeyboardHidden);
    }

    /**
     * True when the change just made to a text is a second Enter in a row at the very end:
     * one "\n" was added (before == 0, count == 1), it is the last character, and the one
     * before it is also "\n". Anything else (paste, replace, delete, middle of the text) is false.
     * A third or later line break counts only after a pause: a held key repeats faster than that.
     */
    public static boolean isDoubleEnter(CharSequence text, int start, int before, int count,
                                        long msSinceLastLineBreak) {
        if (text == null || before != 0 || count != 1) {
            return false;
        }
        int len = text.length();
        if (start < 1 || start + 1 != len) {
            return false;
        }
        if (text.charAt(start) != '\n' || text.charAt(start - 1) != '\n') {
            return false;
        }
        boolean moreThanTwo = start >= 2 && text.charAt(start - 2) == '\n';
        return !moreThanTwo || msSinceLastLineBreak >= KEY_REPEAT_LIMIT_MS;
    }

    /** A printing key with no Ctrl, Alt or Meta held may be redirected into the input field. */
    public static boolean isPlainTypingKey(boolean isPrintingKey, int metaState) {
        return isPrintingKey && (metaState & (META_CTRL_ON | META_ALT_ON | META_META_ON)) == 0;
    }
}

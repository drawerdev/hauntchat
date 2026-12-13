package io.github.drawerdev.aichat.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.res.Configuration;

import org.junit.Test;

public class HardKeyboardTest {

    @Test
    public void qwertyAndTwelveKeyArePresent() {
        assertTrue(HardKeyboard.isPresent(Configuration.KEYBOARD_QWERTY,
                Configuration.HARDKEYBOARDHIDDEN_NO));
        assertTrue(HardKeyboard.isPresent(Configuration.KEYBOARD_12KEY,
                Configuration.HARDKEYBOARDHIDDEN_NO));
        assertTrue(HardKeyboard.isPresent(Configuration.KEYBOARD_QWERTY,
                Configuration.HARDKEYBOARDHIDDEN_UNDEFINED));
    }

    @Test
    public void noKeysAndUndefinedAreAbsent() {
        assertFalse(HardKeyboard.isPresent(Configuration.KEYBOARD_NOKEYS,
                Configuration.HARDKEYBOARDHIDDEN_NO));
        assertFalse(HardKeyboard.isPresent(Configuration.KEYBOARD_UNDEFINED,
                Configuration.HARDKEYBOARDHIDDEN_UNDEFINED));
    }

    @Test
    public void closedKeyboardIsAbsent() {
        assertFalse(HardKeyboard.isPresent(Configuration.KEYBOARD_QWERTY,
                Configuration.HARDKEYBOARDHIDDEN_YES));
        assertFalse(HardKeyboard.isPresent(Configuration.KEYBOARD_12KEY,
                Configuration.HARDKEYBOARDHIDDEN_YES));
    }

    @Test
    public void modifiers() {
        assertTrue(HardKeyboard.isPlainTypingKey(true, 0x1));
        assertFalse(HardKeyboard.isPlainTypingKey(true, 0x1000));
        assertFalse(HardKeyboard.isPlainTypingKey(true, 0x2));
        assertFalse(HardKeyboard.isPlainTypingKey(true, 0x10000));
        assertFalse(HardKeyboard.isPlainTypingKey(false, 0));
    }

    @Test
    public void normalizeModeFallsBackToAuto() {
        assertEquals("auto", HardKeyboard.normalizeMode(null));
        assertEquals("auto", HardKeyboard.normalizeMode("bogus"));
        assertEquals("auto", HardKeyboard.normalizeMode("auto"));
        assertEquals("on", HardKeyboard.normalizeMode("on"));
        assertEquals("off", HardKeyboard.normalizeMode("off"));
    }

    @Test
    public void modeOverridesDeviceState() {
        assertTrue(HardKeyboard.isEnabled("on", Configuration.KEYBOARD_NOKEYS,
                Configuration.HARDKEYBOARDHIDDEN_YES));
        assertFalse(HardKeyboard.isEnabled("off", Configuration.KEYBOARD_QWERTY,
                Configuration.HARDKEYBOARDHIDDEN_NO));
        assertTrue(HardKeyboard.isEnabled("auto", Configuration.KEYBOARD_QWERTY,
                Configuration.HARDKEYBOARDHIDDEN_NO));
        assertFalse(HardKeyboard.isEnabled("auto", Configuration.KEYBOARD_NOKEYS,
                Configuration.HARDKEYBOARDHIDDEN_YES));
        assertFalse(HardKeyboard.isEnabled(null, Configuration.KEYBOARD_NOKEYS,
                Configuration.HARDKEYBOARDHIDDEN_YES));
    }

    @Test
    public void doubleEnter() {
        // second Enter at the end sends
        assertTrue(HardKeyboard.isDoubleEnter("hi\n\n", 3, 0, 1, 150L));
        assertTrue(HardKeyboard.isDoubleEnter("\n\n", 1, 0, 1, 150L));
        // first Enter, or first Enter in an empty field
        assertFalse(HardKeyboard.isDoubleEnter("hi\n", 2, 0, 1, 150L));
        assertFalse(HardKeyboard.isDoubleEnter("\n", 0, 0, 1, 150L));
        // blank line in the middle
        assertFalse(HardKeyboard.isDoubleEnter("a\n\nb", 2, 0, 1, 150L));
        // two characters pasted, replacement, deletion
        assertFalse(HardKeyboard.isDoubleEnter("a\n\n\n", 3, 0, 2, 150L));
        assertFalse(HardKeyboard.isDoubleEnter("a\n\n", 2, 1, 1, 150L));
        assertFalse(HardKeyboard.isDoubleEnter("a\n", 1, 1, 0, 150L));
        // third line break: quick repeats of a held key do not send, a separate press does
        assertFalse(HardKeyboard.isDoubleEnter("hi\n\n\n", 4, 0, 1, 115L));
        assertTrue(HardKeyboard.isDoubleEnter("hi\n\n\n", 4, 0, 1, 300L));
        // not a line break
        assertFalse(HardKeyboard.isDoubleEnter("a\nb", 2, 0, 1, 150L));
        assertFalse(HardKeyboard.isDoubleEnter(null, 0, 0, 1, 150L));
    }
}

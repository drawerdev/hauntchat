package io.github.drawerdev.aichat.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.drawerdev.aichat.util.I18n;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class ApiKeyTextTest {
    private static final String LONG_KEY = "sk-or-v1-abcdefghijklmnopqrstuvwxyzW4Xz";

    @Before
    public void english() {
        I18n.setLanguageMode(I18n.LANG_EN);
    }

    @After
    public void reset() {
        I18n.setLanguageMode(I18n.LANG_AUTO);
    }

    @Test
    public void notSet() {
        assertEquals("Not set", ApiKeyText.status(null));
        assertEquals("Not set", ApiKeyText.status(""));
        assertEquals("Not set", ApiKeyText.status("   "));
    }

    @Test
    public void longKeyShowsOnlyLastFour() {
        assertEquals(39, LONG_KEY.length());
        String s = ApiKeyText.status(LONG_KEY);
        assertEquals("Set (…W4Xz)", s);
        assertFalse(s.contains(LONG_KEY.substring(0, 8)));
        assertFalse(s.contains(LONG_KEY.substring(8, 16)));
    }

    @Test
    public void shortKeyShowsNothing() {
        assertEquals("Set", ApiKeyText.status("abcdefg"));
        assertEquals("Set", ApiKeyText.status("a"));
        assertEquals("Set (…efgh)", ApiKeyText.status("abcdefgh"));
        assertEquals("Set (…efgh)", ApiKeyText.status("  abcdefgh  "));
    }

    @Test
    public void japaneseStatus() {
        I18n.setLanguageMode(I18n.LANG_JA);
        assertEquals("設定済み（…W4Xz）", ApiKeyText.status(LONG_KEY));
    }

    @Test
    public void saveActions() {
        assertEquals(ApiKeyText.SAVE_NOTHING, ApiKeyText.saveAction("", ""));
        assertEquals(ApiKeyText.SAVE_NOTHING, ApiKeyText.saveAction("  ", null));
        assertEquals(ApiKeyText.SAVE_CONFIRM_DELETE, ApiKeyText.saveAction("", " abc "));
        assertEquals(ApiKeyText.SAVE_CONFIRM_DELETE, ApiKeyText.saveAction("   ", "abc"));
        assertEquals(ApiKeyText.SAVE_NOTHING, ApiKeyText.saveAction(" abc ", "abc"));
        assertEquals(ApiKeyText.SAVE_NOTHING, ApiKeyText.saveAction("abc", " abc "));
        assertEquals(ApiKeyText.SAVE_KEY, ApiKeyText.saveAction(" new ", "old"));
        assertEquals(ApiKeyText.SAVE_KEY, ApiKeyText.saveAction("new", ""));
        assertTrue(ApiKeyText.SAVE_KEY != ApiKeyText.SAVE_NOTHING);
    }
}

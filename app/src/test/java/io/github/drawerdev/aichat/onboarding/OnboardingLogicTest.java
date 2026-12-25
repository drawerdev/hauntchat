package io.github.drawerdev.aichat.onboarding;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.drawerdev.aichat.net.ProxyMessages;
import io.github.drawerdev.aichat.util.I18n;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class OnboardingLogicTest {
    @Before
    public void english() {
        I18n.setLanguageMode(I18n.LANG_EN);
    }

    @After
    public void reset() {
        I18n.setLanguageMode(I18n.LANG_AUTO);
    }

    @Test
    public void shouldShowOnboarding() {
        assertTrue(OnboardingLogic.shouldShowOnboarding(false, false, false));
        assertFalse(OnboardingLogic.shouldShowOnboarding(true, false, false));
        assertFalse(OnboardingLogic.shouldShowOnboarding(false, true, false));
        assertFalse(OnboardingLogic.shouldShowOnboarding(false, false, true));
        assertFalse(OnboardingLogic.shouldShowOnboarding(true, true, true));
    }

    @Test
    public void geminiFlowBySdk() {
        assertTrue(OnboardingLogic.useGeminiFlow(19));
        assertTrue(OnboardingLogic.useGeminiFlow(20));
        assertFalse(OnboardingLogic.useGeminiFlow(21));
        assertFalse(OnboardingLogic.useGeminiFlow(36));
    }

    @Test
    public void isConfigured() {
        // requiresKey, hasKey, useProxy, proxyUrlBlank, delegated
        assertTrue(OnboardingLogic.isConfigured(true, true, false, true, false));
        assertFalse(OnboardingLogic.isConfigured(true, false, false, true, false));
        assertTrue(OnboardingLogic.isConfigured(false, false, false, true, false));
        assertFalse(OnboardingLogic.isConfigured(false, false, true, true, false));
        assertFalse(OnboardingLogic.isConfigured(true, true, true, true, true));
        assertTrue(OnboardingLogic.isConfigured(true, false, true, false, true));
        assertFalse(OnboardingLogic.isConfigured(true, false, true, false, false));
        assertTrue(OnboardingLogic.isConfigured(true, true, true, false, false));
    }

    @Test
    public void subtitleStates() {
        assertEquals(OnboardingLogic.SUBTITLE_READY, OnboardingLogic.subtitleState(true, true));
        assertEquals(OnboardingLogic.SUBTITLE_CONFIGURED, OnboardingLogic.subtitleState(false, true));
        assertEquals(OnboardingLogic.SUBTITLE_SETUP, OnboardingLogic.subtitleState(false, false));
        assertEquals(OnboardingLogic.SUBTITLE_SETUP, OnboardingLogic.subtitleState(true, false));
    }

    @Test
    public void subtitleLinesEnglishAndJapanese() {
        assertArrayEquals(new String[] {"You're all set", "Say something to get started"},
                OnboardingLogic.subtitleLines(OnboardingLogic.SUBTITLE_READY));
        assertArrayEquals(new String[] {"Talk to AI, even on an old phone"},
                OnboardingLogic.subtitleLines(OnboardingLogic.SUBTITLE_CONFIGURED));
        assertArrayEquals(
                new String[] {"Set up an AI service and key in Settings, from the menu at the top left"},
                OnboardingLogic.subtitleLines(OnboardingLogic.SUBTITLE_SETUP));
        I18n.setLanguageMode(I18n.LANG_JA);
        assertArrayEquals(new String[] {"準備ができました", "話しかけてみましょう"},
                OnboardingLogic.subtitleLines(OnboardingLogic.SUBTITLE_READY));
        assertArrayEquals(new String[] {"古いスマホでも、AI と話せます"},
                OnboardingLogic.subtitleLines(OnboardingLogic.SUBTITLE_CONFIGURED));
        assertArrayEquals(new String[] {"左上のメニューの「設定」から、AI の会社とキーを設定してください"},
                OnboardingLogic.subtitleLines(OnboardingLogic.SUBTITLE_SETUP));
    }

    @Test
    public void chooseFreeModel() {
        assertEquals("openrouter/free", OnboardingLogic.chooseFreeModel(
                Arrays.asList("a/b:free", "openrouter/free", "c/d")));
        assertEquals("a/b:free", OnboardingLogic.chooseFreeModel(
                Arrays.asList("x/y", "a/b:free", "c/d:free")));
        assertNull(OnboardingLogic.chooseFreeModel(Arrays.asList("x/y", "c/d")));
        assertNull(OnboardingLogic.chooseFreeModel(null));
        assertNull(OnboardingLogic.chooseFreeModel(new ArrayList<String>()));
    }

    @Test
    public void isAutoFreeModel() {
        assertTrue(OnboardingLogic.isAutoFreeModel("m", "openrouter", "m"));
        assertFalse(OnboardingLogic.isAutoFreeModel("", "openrouter", ""));
        assertFalse(OnboardingLogic.isAutoFreeModel(null, "openrouter", "m"));
        assertFalse(OnboardingLogic.isAutoFreeModel("m", "openai", "m"));
        assertFalse(OnboardingLogic.isAutoFreeModel("m", "openrouter", "other"));
    }

    @Test
    public void geminiKeyCheckError() {
        assertEquals(ProxyMessages.relayNeededHint(),
                OnboardingLogic.geminiKeyCheckError(401, true, "fb"));
        assertEquals("A new key can take about a minute to work. Wait a moment and try again.",
                OnboardingLogic.geminiKeyCheckError(401, false, "fb"));
        assertEquals("That key doesn't seem right. Please check it again.",
                OnboardingLogic.geminiKeyCheckError(400, false, "fb"));
        assertEquals("That key doesn't seem right. Please check it again.",
                OnboardingLogic.geminiKeyCheckError(403, false, "fb"));
        assertEquals("fb", OnboardingLogic.geminiKeyCheckError(500, false, "fb"));
        assertEquals("fb", OnboardingLogic.geminiKeyCheckError(0, false, "fb"));
        I18n.setLanguageMode(I18n.LANG_JA);
        assertEquals("キーが使えるまで 1 分ほどかかることがあります。少し待ってから、もう一度",
                OnboardingLogic.geminiKeyCheckError(401, false, "fb"));
        assertEquals("キーが違うようです。もう一度確かめてください",
                OnboardingLogic.geminiKeyCheckError(400, false, "fb"));
    }

    @Test
    public void exchangeDecisionFreshAndExpired() {
        long t0 = 1000000L;
        long life = OnboardingLogic.CODE_LIFETIME_MS;
        assertEquals(OnboardingLogic.EXCHANGE_NOW, OnboardingLogic.exchangeDecision(true, t0, t0 + 5));
        assertEquals(OnboardingLogic.EXCHANGE_WAIT, OnboardingLogic.exchangeDecision(false, t0, t0 + 5));
        assertEquals(OnboardingLogic.EXCHANGE_EXPIRED, OnboardingLogic.exchangeDecision(true, t0, t0 + life));
        assertEquals(OnboardingLogic.EXCHANGE_EXPIRED, OnboardingLogic.exchangeDecision(false, t0, t0 + life));
        assertEquals(OnboardingLogic.EXCHANGE_NOW, OnboardingLogic.exchangeDecision(true, t0, t0 + life - 1));
        assertEquals(OnboardingLogic.EXCHANGE_NOW, OnboardingLogic.exchangeDecision(true, t0, t0 - 50));
        assertEquals(OnboardingLogic.EXCHANGE_WAIT, OnboardingLogic.exchangeDecision(false, t0, t0 - 50));
    }

    @Test
    public void chooseGeminiModelPrefersFlashLite35() {
        assertEquals("gemini-3.5-flash-lite", OnboardingLogic.chooseGeminiModel(Arrays.asList(
                "gemini-3.6-flash-lite", "gemini-3.5-flash-lite", "gemini-flash-latest")));
    }

    @Test
    public void chooseGeminiModelStableBeatsNewerPreview() {
        assertEquals("gemini-3.6-flash-lite", OnboardingLogic.chooseGeminiModel(Arrays.asList(
                "gemini-2.5-flash-lite", "gemini-4.0-flash-lite-preview-06-17", "gemini-3.6-flash-lite",
                "gemini-flash-lite-latest", "gemini-3.8-flash")));
    }

    @Test
    public void chooseGeminiModelOnlyUnstableTakesNewest() {
        assertEquals("gemini-4.0-flash-lite-preview-06-17", OnboardingLogic.chooseGeminiModel(Arrays.asList(
                "gemini-2.5-flash-lite-preview-06-17", "gemini-4.0-flash-lite-preview-06-17",
                "gemini-3.1-flash-lite-exp", "gemini-3.8-flash")));
    }

    @Test
    public void chooseGeminiModelStripsModelsPrefix() {
        assertEquals("gemini-3.5-flash-lite", OnboardingLogic.chooseGeminiModel(Arrays.asList(
                "models/gemini-3.5-flash-lite", "models/gemini-3.8-flash")));
        assertEquals("gemini-2.5-flash-lite", OnboardingLogic.chooseGeminiModel(Arrays.asList(
                " models/gemini-2.5-flash-lite ", null, "  ")));
    }

    @Test
    public void chooseGeminiModelIgnoresLatestAlias() {
        assertNull(OnboardingLogic.chooseGeminiModel(Arrays.asList(
                "gemini-3.8-flash", "text-embedding-004", "models/gemini-flash-latest")));
    }

    @Test
    public void chooseGeminiModelNothingFits() {
        assertNull(OnboardingLogic.chooseGeminiModel(Arrays.asList("gemini-3.8-flash", "text-embedding-004")));
        assertNull(OnboardingLogic.chooseGeminiModel(new ArrayList<String>()));
        assertNull(OnboardingLogic.chooseGeminiModel(null));
    }

    @Test
    public void isAutoGeminiModel() {
        assertTrue(OnboardingLogic.isAutoGeminiModel("gemini-3.5-flash-lite", "gemini", "gemini-3.5-flash-lite"));
        assertFalse(OnboardingLogic.isAutoGeminiModel("gemini-3.5-flash-lite", "openrouter", "gemini-3.5-flash-lite"));
        assertFalse(OnboardingLogic.isAutoGeminiModel("gemini-3.5-flash-lite", "gemini", "gemini-3.8-flash"));
        assertFalse(OnboardingLogic.isAutoGeminiModel("", "gemini", ""));
        assertFalse(OnboardingLogic.isAutoGeminiModel(null, "gemini", "x"));
    }

    @Test
    public void starterTextAndCursor() {
        String en = "Translate the following into {}:";
        assertEquals("Translate the following into :\n", OnboardingLogic.starterText(en));
        assertEquals("Translate the following into ".length(), OnboardingLogic.starterCursor(en));
        String ja = "次の文を（{}）に訳して：";
        assertEquals("次の文を（）に訳して：\n", OnboardingLogic.starterText(ja));
        assertEquals("次の文を（".length(), OnboardingLogic.starterCursor(ja));
        assertEquals("Summarize:\n", OnboardingLogic.starterText("Summarize:"));
        assertEquals("Summarize:\n".length(), OnboardingLogic.starterCursor("Summarize:"));
        assertEquals("", OnboardingLogic.starterText(null));
        assertEquals(0, OnboardingLogic.starterCursor(null));
    }

    @Test
    public void starterPreviewShowsAPlaceholder() {
        assertEquals("Translate the following into \u2026:",
                OnboardingLogic.starterPreview("Translate the following into {}:"));
        assertEquals("\u6b21\u306e\u6587\u3092\uff08\u2026\uff09\u306b\u8a33\u3057\u3066\uff1a",
                OnboardingLogic.starterPreview("\u6b21\u306e\u6587\u3092\uff08{}\uff09\u306b\u8a33\u3057\u3066\uff1a"));
        assertEquals("Summarize", OnboardingLogic.starterPreview("Summarize"));
        assertEquals("", OnboardingLogic.starterPreview(null));
    }

    @Test
    public void loginServiceOnlyOn5To13() {
        assertFalse(OnboardingLogic.useLoginService(20));
        assertTrue(OnboardingLogic.useLoginService(21));
        assertTrue(OnboardingLogic.useLoginService(24));
        assertTrue(OnboardingLogic.useLoginService(33));
        assertFalse(OnboardingLogic.useLoginService(34));
        assertFalse(OnboardingLogic.useLoginService(36));
    }

    private static int resume(boolean hasKey, String v, String s, int port, long started, long now) {
        return OnboardingLogic.resumeDecision(hasKey, v, s, port, started, now);
    }

    @Test
    public void resumeDecisionRules() {
        long t = 1000000L;
        long window = OnboardingLogic.LOGIN_RESUME_WINDOW_MS;
        assertEquals(OnboardingLogic.RESUME_NONE, resume(false, "", "", 0, 0, t));
        assertEquals(OnboardingLogic.RESUME_NONE, resume(false, null, null, 0, 0, t));
        assertEquals(OnboardingLogic.RESUME_NONE, resume(true, "", "", 0, 0, t));
        assertEquals(OnboardingLogic.RESUME_CLEAR, resume(true, "v", "s", 5000, t, t));
        assertEquals(OnboardingLogic.RESUME_CLEAR, resume(false, "", "s", 5000, t, t));
        assertEquals(OnboardingLogic.RESUME_CLEAR, resume(false, "v", "", 5000, t, t));
        assertEquals(OnboardingLogic.RESUME_CLEAR, resume(false, "v", "s", 0, t, t));
        assertEquals(OnboardingLogic.RESUME_CLEAR, resume(false, "v", "s", 70000, t, t));
        assertEquals(OnboardingLogic.RESUME_CLEAR, resume(false, "v", "s", 5000, 0, t));
        assertEquals(OnboardingLogic.RESUME_EXPIRED, resume(false, "v", "s", 5000, t, t - 1));
        assertEquals(OnboardingLogic.RESUME_OK, resume(false, "v", "s", 5000, t, t));
        assertEquals(OnboardingLogic.RESUME_OK, resume(false, "v", "s", 5000, t, t + window));
        assertEquals(OnboardingLogic.RESUME_EXPIRED, resume(false, "v", "s", 5000, t, t + window + 1));
    }
}

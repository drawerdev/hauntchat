package io.github.drawerdev.aichat.onboarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.drawerdev.aichat.util.I18n;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class FreeStartErrorsTest {
    private static final String PER_DAY = "{\"error\":{\"message\":\"Rate limit exceeded: free-models-per-day\"}}";
    private static final String PRIVACY =
            "{\"error\":{\"message\":\"No endpoints found matching your data policy. "
                    + "Configure at https://openrouter.ai/settings/privacy\"}}";

    @Before
    public void english() {
        I18n.setLanguageMode(I18n.LANG_EN);
    }

    @After
    public void reset() {
        I18n.setLanguageMode(I18n.LANG_AUTO);
    }

    @Test
    public void dailyLimit() {
        assertTrue(FreeStartErrors.isDailyFreeLimit(429, PER_DAY));
        assertTrue(FreeStartErrors.isDailyFreeLimit(429, "RATE LIMIT EXCEEDED: FREE-MODELS-PER-DAY"));
        assertFalse(FreeStartErrors.isDailyFreeLimit(429, "50 requests per day"));
        assertFalse(FreeStartErrors.isDailyFreeLimit(429, "{\"error\":\"limit per-day reached\"}"));
        assertFalse(FreeStartErrors.isDailyFreeLimit(429, "{\"error\":\"Too many requests\"}"));
        assertFalse(FreeStartErrors.isDailyFreeLimit(500, PER_DAY));
        assertFalse(FreeStartErrors.isDailyFreeLimit(429, null));
    }

    @Test
    public void privacy() {
        assertTrue(FreeStartErrors.isPrivacyBlocked(404, PRIVACY));
        assertFalse(FreeStartErrors.isPrivacyBlocked(404, "{\"error\":\"model not found\"}"));
        assertFalse(FreeStartErrors.isPrivacyBlocked(400, PRIVACY));
        assertFalse(FreeStartErrors.isPrivacyBlocked(404, null));
    }

    @Test
    public void messagesOnlyWhenFlagged() {
        assertNull(FreeStartErrors.messageFor(false, 429, PER_DAY));
        assertNull(FreeStartErrors.messageFor(false, 404, PRIVACY));
        assertEquals("You've reached the daily limit of OpenRouter's free tier. Try again tomorrow or later.",
                FreeStartErrors.messageFor(true, 429, PER_DAY));
        assertEquals("Your OpenRouter privacy settings don't allow free models.",
                FreeStartErrors.messageFor(true, 404, PRIVACY));
        assertNull(FreeStartErrors.messageFor(true, 429, "plain"));
        assertNull(FreeStartErrors.messageFor(true, 429, "50 requests per day"));
        assertNull(FreeStartErrors.messageFor(true, 404, "plain"));
        I18n.setLanguageMode(I18n.LANG_JA);
        assertEquals("OpenRouter の無料枠の、1 日の上限に達しました。明日以降にまた試してください",
                FreeStartErrors.messageFor(true, 429, PER_DAY));
        assertEquals("OpenRouter のプライバシーの設定で、無料のモデルが使えません",
                FreeStartErrors.messageFor(true, 404, PRIVACY));
    }

    @Test
    public void skipRetry() {
        assertTrue(FreeStartErrors.skipRetry(true, 429, PER_DAY));
        assertFalse(FreeStartErrors.skipRetry(false, 429, PER_DAY));
        assertFalse(FreeStartErrors.skipRetry(true, 429, "plain"));
        assertFalse(FreeStartErrors.skipRetry(true, 429, "50 requests per day"));
        assertFalse(FreeStartErrors.skipRetry(true, 429, "limit per-day reached"));
        assertFalse(FreeStartErrors.skipRetry(true, 500, PER_DAY));
        assertFalse(FreeStartErrors.skipRetry(true, 404, PRIVACY));
    }

    @Test
    public void geminiModelGoneOnlyOn404() {
        assertTrue(FreeStartErrors.isGeminiModelGone(404));
        assertFalse(FreeStartErrors.isGeminiModelGone(429));
        assertFalse(FreeStartErrors.isGeminiModelGone(503));
        assertFalse(FreeStartErrors.isGeminiModelGone(403));
        assertFalse(FreeStartErrors.isGeminiModelGone(500));
        assertFalse(FreeStartErrors.isGeminiModelGone(0));
    }

    @Test
    public void geminiMessage() {
        String msg = FreeStartErrors.geminiMessageFor(true, 404);
        assertEquals("This model may not be available on the free tier. Pick another one from the model name at the top.",
                msg);
        assertNull(FreeStartErrors.geminiMessageFor(false, 404));
        // Busy and quota errors keep the usual retries and text, even with a quota of 0 in the body.
        assertNull(FreeStartErrors.geminiMessageFor(true, 429));
        assertNull(FreeStartErrors.geminiMessageFor(true, 503));
        assertNull(FreeStartErrors.geminiMessageFor(true, 500));
    }
}

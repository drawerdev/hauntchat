package io.github.drawerdev.aichat.onboarding;

import io.github.drawerdev.aichat.util.I18n;

import java.util.Locale;

/** Error lines for the free-start user (the model the app picked, on OpenRouter). */
public final class FreeStartErrors {
    private FreeStartErrors() {}

    public static boolean isDailyFreeLimit(int status, String body) {
        if (status != 429 || body == null) {
            return false;
        }
        String b = body.toLowerCase(Locale.US);
        // Only OpenRouter's own free daily limit. Another provider's "requests per day" is not it.
        return b.contains("free-models-per-day");
    }

    public static boolean isPrivacyBlocked(int status, String body) {
        if (status != 404 || body == null) {
            return false;
        }
        String b = body.toLowerCase(Locale.US);
        return b.contains("data policy") || b.contains("settings/privacy");
    }

    /** Null when not flagged or when the error is not one of the two known ones. */
    public static String messageFor(boolean flagged, int status, String body) {
        if (!flagged) {
            return null;
        }
        if (isDailyFreeLimit(status, body)) {
            return I18n.tr("You've reached the daily limit of OpenRouter's free tier. Try again tomorrow or later.",
                    "OpenRouter の無料枠の、1 日の上限に達しました。明日以降にまた試してください");
        }
        if (isPrivacyBlocked(status, body)) {
            return I18n.tr("Your OpenRouter privacy settings don't allow free models.",
                    "OpenRouter のプライバシーの設定で、無料のモデルが使えません");
        }
        return null;
    }

    public static boolean skipRetry(boolean flagged, int status, String body) {
        return flagged && isDailyFreeLimit(status, body);
    }

    /**
     * Gemini: the model the app picked is gone (404: no such model, or it was retired). A 429 or 503
     * is not used: on a free account it can't be told apart from a busy model, so those keep the
     * usual retries and text.
     */
    public static boolean isGeminiModelGone(int status) {
        return status == 404;
    }

    /** Null when not flagged or when the error is not a missing model. */
    public static String geminiMessageFor(boolean flagged, int status) {
        if (flagged && isGeminiModelGone(status)) {
            return I18n.tr("This model may not be available on the free tier. Pick another one from the model name at the top.",
                    "このモデルは無料枠では使えないことがあります。上のモデル名から選び直してください");
        }
        return null;
    }
}

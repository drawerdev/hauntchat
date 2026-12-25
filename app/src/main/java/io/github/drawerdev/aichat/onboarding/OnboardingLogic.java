package io.github.drawerdev.aichat.onboarding;

import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.net.ProxyMessages;
import io.github.drawerdev.aichat.util.I18n;

import java.util.List;

/** Pure static decisions for the first-run flow. */
public final class OnboardingLogic {
    public static final int SUBTITLE_READY = 0;
    public static final int SUBTITLE_CONFIGURED = 1;
    public static final int SUBTITLE_SETUP = 2;

    public static final String FREE_ROUTER_ID = "openrouter/free";
    public static final String OPENROUTER_PROVIDER_ID = "openrouter";

    /** OpenRouter codes stop working 10 minutes after they are made. */
    public static final long CODE_LIFETIME_MS = 10L * 60L * 1000L;
    public static final int EXCHANGE_NOW = 0;
    public static final int EXCHANGE_WAIT = 1;
    public static final int EXCHANGE_EXPIRED = 2;

    public static final long LOGIN_RESUME_WINDOW_MS = 30L * 60L * 1000L;
    public static final int RESUME_NONE = 0;     // nothing saved
    public static final int RESUME_OK = 1;       // continue on step 2
    public static final int RESUME_CLEAR = 2;    // drop what was saved, show step 1 quietly
    public static final int RESUME_EXPIRED = 3;  // drop it, show step 1 with the timed-out line

    private OnboardingLogic() {}

    /** Android 5.0–13 only: from 14 a foreground service needs a declared type; 15 works without it. */
    public static boolean useLoginService(int sdkInt) {
        return sdkInt >= 21 && sdkInt <= 33;
    }

    /** What to do with a sign-in saved before the process ended. Times are System.currentTimeMillis(). */
    public static int resumeDecision(boolean hasOpenRouterKey, String verifier, String state, int port,
                                     long startedAtMs, long nowMs) {
        boolean noVerifier = verifier == null || verifier.length() == 0;
        boolean noState = state == null || state.length() == 0;
        if (noVerifier && noState && port <= 0 && startedAtMs <= 0) {
            return RESUME_NONE;
        }
        if (hasOpenRouterKey) {
            return RESUME_CLEAR;
        }
        if (noVerifier || noState || port < 1 || port > 65535 || startedAtMs <= 0) {
            return RESUME_CLEAR;
        }
        if (nowMs < startedAtMs || nowMs - startedAtMs > LOGIN_RESUME_WINDOW_MS) {
            return RESUME_EXPIRED;
        }
        return RESUME_OK;
    }

    /** receivedAtMs and nowMs come from SystemClock.elapsedRealtime(). */
    public static int exchangeDecision(boolean appInFront, long receivedAtMs, long nowMs) {
        long elapsed = nowMs - receivedAtMs;
        if (elapsed < 0) {
            elapsed = 0;
        }
        if (elapsed >= CODE_LIFETIME_MS) {
            return EXCHANGE_EXPIRED;
        }
        return appInFront ? EXCHANGE_NOW : EXCHANGE_WAIT;
    }

    /** Mirrors the checks LlmDispatcher makes before sending. */
    public static boolean isConfigured(boolean providerRequiresKey, boolean hasKey, boolean useProxy,
                                       boolean proxyUrlBlank, boolean delegatedAuth) {
        if (useProxy && proxyUrlBlank) {
            return false;
        }
        if (providerRequiresKey && !(useProxy && delegatedAuth) && !hasKey) {
            return false;
        }
        return true;
    }

    /** anyKeyStored protects users who upgraded with a key already saved. */
    public static boolean shouldShowOnboarding(boolean done, boolean configured, boolean anyKeyStored) {
        return !done && !configured && !anyKeyStored;
    }

    /** Android 5.1 and below (API 20 and below) use the Gemini key flow. */
    public static boolean useGeminiFlow(int sdkInt) {
        return sdkInt <= 20;
    }

    public static int subtitleState(boolean justDone, boolean configured) {
        if (justDone && configured) {
            return SUBTITLE_READY;
        }
        if (configured) {
            return SUBTITLE_CONFIGURED;
        }
        return SUBTITLE_SETUP;
    }

    public static String[] subtitleLines(int state) {
        if (state == SUBTITLE_READY) {
            return new String[] {
                    I18n.tr("You're all set", "準備ができました"),
                    I18n.tr("Say something to get started", "話しかけてみましょう")
            };
        }
        if (state == SUBTITLE_CONFIGURED) {
            return new String[] {
                    I18n.tr("Talk to AI, even on an old phone", "古いスマホでも、AI と話せます")
            };
        }
        return new String[] {
                I18n.tr("Set up an AI service and key in Settings, from the menu at the top left",
                        "左上のメニューの「設定」から、AI の会社とキーを設定してください")
        };
    }

    /** "openrouter/free" if present; else the first id ending in ":free"; else null. */
    public static String chooseFreeModel(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return null;
        }
        String firstFree = null;
        for (String id : ids) {
            if (id == null) {
                continue;
            }
            if (FREE_ROUTER_ID.equals(id)) {
                return id;
            }
            if (firstFree == null && id.endsWith(":free")) {
                firstFree = id;
            }
        }
        return firstFree;
    }

    public static final String GEMINI_PREFERRED_MODEL = "gemini-3.5-flash-lite";

    private static final java.util.regex.Pattern GEMINI_VERSION =
            java.util.regex.Pattern.compile("^gemini-(\\d+)(?:\\.(\\d+))?-.*");

    private static String geminiId(String raw) {
        if (raw == null) {
            return null;
        }
        String id = raw.trim();
        if (id.startsWith("models/")) {
            id = id.substring("models/".length()).trim();
        }
        return id.length() == 0 ? null : id;
    }

    private static boolean geminiUnstable(String id) {
        return id.contains("preview") || id.contains("exp");
    }

    /** Version as major*1000+minor; -1 when the id has no parsable version. */
    private static int geminiVersion(String id) {
        java.util.regex.Matcher m = GEMINI_VERSION.matcher(id);
        if (!m.matches()) {
            return -1;
        }
        try {
            int major = Integer.parseInt(m.group(1));
            int minor = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
            return major * 1000 + minor;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** True when a is a better flash-lite pick than b. */
    private static boolean geminiBetter(String a, String b) {
        boolean ua = geminiUnstable(a);
        boolean ub = geminiUnstable(b);
        if (ua != ub) {
            return !ua;
        }
        int va = geminiVersion(a);
        int vb = geminiVersion(b);
        if (va != vb) {
            return va > vb;
        }
        if (a.length() != b.length()) {
            return a.length() < b.length();
        }
        return a.compareTo(b) < 0;
    }

    /** The Gemini model to start with, picked from the key's own model list. Null when nothing fits. */
    public static String chooseGeminiModel(List<String> ids) {
        if (ids == null) {
            return null;
        }
        boolean hasPreferred = false;
        String best = null;
        for (String raw : ids) {
            String id = geminiId(raw);
            if (id == null) {
                continue;
            }
            if (id.equals(GEMINI_PREFERRED_MODEL)) {
                hasPreferred = true;
            }
            if (id.contains("flash-lite") && (best == null || geminiBetter(id, best))) {
                best = id;
            }
        }
        if (hasPreferred) {
            return GEMINI_PREFERRED_MODEL;
        }
        return best;
    }

    public static boolean isAutoGeminiModel(String autoId, String providerId, String modelId) {
        return autoId != null && autoId.trim().length() > 0
                && ProviderType.GEMINI.id.equals(providerId)
                && autoId.equals(modelId);
    }

    public static boolean isAutoFreeModel(String autoId, String providerId, String modelId) {
        return autoId != null && autoId.trim().length() > 0
                && OPENROUTER_PROVIDER_ID.equals(providerId)
                && autoId.equals(modelId);
    }

    /** The text for a failed key check on the old-Android (Gemini) flow. */
    public static String geminiKeyCheckError(int status, boolean handshakeRefused, String fallbackMessage) {
        if (handshakeRefused) {
            return ProxyMessages.relayNeededHint();
        }
        if (status == 401) {
            return I18n.tr("A new key can take about a minute to work. Wait a moment and try again.",
                    "キーが使えるまで 1 分ほどかかることがあります。少し待ってから、もう一度");
        }
        if (status == 400 || status == 403) {
            return I18n.tr("That key doesn't seem right. Please check it again.",
                    "キーが違うようです。もう一度確かめてください");
        }
        return fallbackMessage;
    }

    /** Marks where the cursor goes in a welcome-card template. */
    public static final String CURSOR_MARK = "{}";

    /** The text put in the message box: the template without the mark, plus a line break. */
    public static String starterText(String template) {
        if (template == null) {
            return "";
        }
        int i = template.indexOf(CURSOR_MARK);
        String base = i < 0 ? template
                : template.substring(0, i) + template.substring(i + CURSOR_MARK.length());
        return base + "\n";
    }

    /** The text shown on the card: the mark becomes "…" (where the user types). */
    public static String starterPreview(String template) {
        if (template == null) {
            return "";
        }
        return template.replace(CURSOR_MARK, "\u2026");
    }

    /** Where the cursor goes in starterText(template): at the mark, or at the end when there is none. */
    public static int starterCursor(String template) {
        if (template == null) {
            return 0;
        }
        int i = template.indexOf(CURSOR_MARK);
        return i < 0 ? starterText(template).length() : i;
    }
}

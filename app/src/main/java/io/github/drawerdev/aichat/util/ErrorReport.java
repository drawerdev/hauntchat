package io.github.drawerdev.aichat.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the text a user copies to report a failed reply.
 * <p>
 * It contains only: app version, Android version and API level, device model, provider,
 * model id, connection mode, HTTP status and the error text. API keys, proxy tokens,
 * base URLs (and anything in them) and conversation content are never added, and the
 * error text is scrubbed of anything that looks like a credential or a URL path.
 * Pure Java so it can be unit tested.
 */
public final class ErrorReport {
    /** Where reports go. When empty, the UI offers only "copy". */
    public static final String REPORT_URL = "https://github.com/drawerdev/hauntchat/issues";

    public static final String MODE_DIRECT = "direct";
    public static final String MODE_PROXY = "proxy";
    public static final String MODE_UNKNOWN = "unknown";

    static final int MAX_ERROR_CHARS = 1500;
    static final String REDACTED = "[redacted]";

    private static final Pattern URL = Pattern.compile(
            "(https?)://(?:[^/\\s@\"'<>]*@)?([^/\\s?#\"'<>]+)[^\\s\"'<>]*",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)\\b(api[_-]?key|x-api-key|x-goog-api-key|x-proxy-token|access[_-]?token|token"
                    + "|authorization|password|secret|key)(\"?\\s*[:=]\\s*\"?)[^\\s\"'&,;}]+");
    private static final Pattern TOKEN_LIKE = Pattern.compile(
            "\\b(?:sk|pk|rk|gsk|xai|sess)[-_][A-Za-z0-9_-]{12,}|\\bAIza[0-9A-Za-z_-]{20,}");
    private static final Pattern LONG_OPAQUE = Pattern.compile("\\b[A-Za-z0-9_-]{40,}\\b");

    /** Marker: the form without stage details prints no Stage / Error type / Elapsed lines. */
    private static final String NO_STAGE_LINES = new String("");

    private ErrorReport() {}

    public static boolean hasReportUrl() {
        return REPORT_URL != null && REPORT_URL.trim().length() > 0;
    }

    /**
     * @param secrets values that must never appear in the output (API key, proxy token, ...);
     *                any that still slip into the error text are replaced.
     */
    public static String build(String appVersion,
                               String androidRelease,
                               int apiLevel,
                               String device,
                               String providerName,
                               String modelId,
                               String connectionMode,
                               int httpStatus,
                               String errorMessage,
                               String... secrets) {
        return build(appVersion, androidRelease, apiLevel, device, providerName, modelId,
                connectionMode, httpStatus, NO_STAGE_LINES, null, -1, errorMessage, secrets);
    }

    /**
     * Same as the form above, with three more lines after the HTTP status: the stage
     * ("connecting", "waiting" or "receiving"), the short exception name and the seconds the
     * attempt took. Each shows "-" when unknown (null, empty or a negative number).
     */
    public static String build(String appVersion,
                               String androidRelease,
                               int apiLevel,
                               String device,
                               String providerName,
                               String modelId,
                               String connectionMode,
                               int httpStatus,
                               String stage,
                               String errorType,
                               int elapsedSec,
                               String errorMessage,
                               String... secrets) {
        StringBuilder sb = new StringBuilder();
        sb.append("HauntChat error report\n");
        sb.append("App: ").append(orUnknown(appVersion)).append('\n');
        sb.append("Android: ").append(orUnknown(androidRelease))
                .append(" (API ").append(apiLevel > 0 ? String.valueOf(apiLevel) : "?").append(")\n");
        sb.append("Device: ").append(orUnknown(sanitize(device, secrets))).append('\n');
        sb.append("Provider: ").append(orUnknown(providerName)).append('\n');
        sb.append("Model: ").append(orUnknown(sanitize(modelId, secrets))).append('\n');
        sb.append("Connection: ").append(orUnknown(connectionMode)).append('\n');
        sb.append("HTTP status: ").append(httpStatus > 0 ? String.valueOf(httpStatus) : "-").append('\n');
        if (stage != NO_STAGE_LINES) {
            sb.append("Stage: ").append(orDash(sanitize(stage, secrets))).append('\n');
            sb.append("Error type: ").append(orDash(sanitize(errorType, secrets))).append('\n');
            sb.append("Elapsed: ").append(elapsedSec >= 0 ? elapsedSec + " s" : "-").append('\n');
        }
        sb.append("Error: ").append(orUnknown(sanitize(errorMessage, secrets))).append('\n');
        return sb.toString();
    }

    /** Removes credentials, URL paths/queries/user-info and known secret values; trims length. */
    public static String sanitize(String text, String... secrets) {
        if (text == null) {
            return null;
        }
        String out = text;
        if (secrets != null) {
            for (int i = 0; i < secrets.length; i++) {
                String s = secrets[i] != null ? secrets[i].trim() : "";
                if (s.length() >= 4) {
                    out = out.replace(s, REDACTED);
                }
            }
        }
        // Keep only scheme://host of any URL: paths, queries and user-info can carry tokens.
        Matcher m = URL.matcher(out);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + "://" + m.group(2) + "/…"));
        }
        m.appendTail(sb);
        out = sb.toString();
        out = BEARER.matcher(out).replaceAll("$1 " + REDACTED);
        out = KEY_VALUE.matcher(out).replaceAll("$1$2" + REDACTED);
        out = TOKEN_LIKE.matcher(out).replaceAll(REDACTED);
        out = LONG_OPAQUE.matcher(out).replaceAll(REDACTED);
        if (out.length() > MAX_ERROR_CHARS) {
            out = out.substring(0, MAX_ERROR_CHARS) + "…";
        }
        return out;
    }

    private static String orDash(String s) {
        return s != null && s.trim().length() > 0 ? s.trim() : "-";
    }

    private static String orUnknown(String s) {
        return s != null && s.trim().length() > 0 ? s.trim() : "?";
    }
}

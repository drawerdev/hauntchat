package io.github.drawerdev.aichat.onboarding;

import android.content.Context;

import io.github.drawerdev.aichat.net.BundledTrustManager;
import io.github.drawerdev.aichat.net.RawHttpClient;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OpenRouter's OAuth PKCE sign-in: builds the authorization URLs and exchanges the code for an
 * API key. Never logs or reports the code, the verifier or the key.
 */
public final class OpenRouterAuth {
    public static final String AUTH_URL = "https://openrouter.ai/auth";
    public static final String KEYS_URL = "https://openrouter.ai/api/v1/auth/keys";
    public static final String KEY_LABEL = "HauntChat";

    private OpenRouterAuth() {}

    public static final class ExchangeResult {
        public final boolean ok;
        public final String key;
        public final int httpStatus;
        /** Short single-line reason from the server's error answer, or null. */
        public final String reason;
        /** Never contains the code or the verifier. */
        public final IOException error;

        ExchangeResult(boolean ok, String key, int httpStatus, String reason, IOException error) {
            this.ok = ok;
            this.key = key;
            this.httpStatus = httpStatus;
            this.reason = reason;
            this.error = error;
        }
    }

    /** Authorization URL with a localhost callback: http://localhost:PORT/callback. */
    public static String buildAuthUrl(int port, String challenge, String state) {
        StringBuilder sb = new StringBuilder(AUTH_URL);
        sb.append("?callback_url=").append(enc("http://localhost:" + port + "/callback"));
        sb.append("&code_challenge=").append(enc(challenge));
        sb.append("&code_challenge_method=S256");
        if (state != null && state.length() > 0) {
            sb.append("&state=").append(enc(state));
        }
        sb.append("&key_label=").append(enc(KEY_LABEL));
        return sb.toString();
    }

    /** Headless URL: no callback_url and no state; the page shows a code to paste. */
    public static String buildHeadlessAuthUrl(String challenge) {
        return AUTH_URL + "?code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256&key_label=" + enc(KEY_LABEL);
    }

    public static String buildExchangeBody(String code, String verifier) {
        try {
            JSONObject o = new JSONObject();
            o.put("code", code);
            o.put("code_verifier", verifier);
            o.put("code_challenge_method", "S256");
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException("Could not build the request");
        }
    }

    /** The "key" of the response, or null. */
    public static String parseKey(String responseBody) {
        if (responseBody == null || responseBody.trim().length() == 0) {
            return null;
        }
        try {
            JSONObject o = new JSONObject(responseBody.trim());
            String key = o.optString("key", "");
            return key.trim().length() > 0 ? key.trim() : null;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Trims whitespace and surrounding quotes; null or empty gives null. */
    public static String normalizePastedCode(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        while (t.length() > 0) {
            char c = t.charAt(0);
            char l = t.charAt(t.length() - 1);
            boolean lead = c == '"' || c == '\'' || c == '`';
            boolean trail = l == '"' || l == '\'' || l == '`';
            if (!lead && !trail) {
                break;
            }
            if (lead) {
                t = t.substring(1);
            }
            if (trail && t.length() > 0) {
                t = t.substring(0, t.length() - 1);
            }
            t = t.trim();
        }
        return t.length() > 0 ? t : null;
    }

    /** Blocking; run on a background thread. */
    public static ExchangeResult exchange(Context ctx, String code, String verifier) {
        return exchange(new RawHttpClient(BundledTrustManager.create(ctx)), code, verifier);
    }

    /** Blocking; run on a background thread. */
    public static ExchangeResult exchange(RawHttpClient client, String code, String verifier) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "application/json; charset=UTF-8");
        try {
            RawHttpClient.HttpResponse r = client.executeJsonRequest(
                    "POST", KEYS_URL, headers, buildExchangeBody(code, verifier));
            if (r.isSuccessful()) {
                String key = parseKey(r.body);
                if (key != null) {
                    return new ExchangeResult(true, key, r.statusCode, null, null);
                }
                return new ExchangeResult(false, null, r.statusCode, null,
                        new IOException("OpenRouter returned no key"));
            }
            return new ExchangeResult(false, null, r.statusCode, errorReason(r.body, code, verifier),
                    new IOException("OpenRouter refused the code (HTTP " + r.statusCode + ")"));
        } catch (IOException e) {
            // The exception text comes from the network layer; it never includes the request body.
            return new ExchangeResult(false, null, 0, null, e);
        }
    }

    /** One short line from {"error":{"message":"..."}}, or null. Never returns text with the code or verifier. */
    public static String errorReason(String body, String code, String verifier) {
        if (body == null || body.trim().length() == 0) {
            return null;
        }
        String msg;
        try {
            JSONObject o = new JSONObject(body.trim());
            JSONObject e = o.optJSONObject("error");
            if (e == null) {
                return null;
            }
            Object m = e.opt("message");
            if (!(m instanceof String)) {
                return null;
            }
            msg = (String) m;
        } catch (JSONException ex) {
            return null;
        }
        msg = msg.replaceAll("\\s+", " ").trim();
        if (msg.length() == 0) {
            return null;
        }
        if (code != null && code.length() > 0 && msg.contains(code)) {
            return null;
        }
        if (verifier != null && verifier.length() > 0 && msg.contains(verifier)) {
            return null;
        }
        if (msg.length() > 80) {
            msg = msg.substring(0, 79) + "\u2026";
        }
        return msg;
    }

    /** "HTTP 400: reason", "HTTP 400", or null when there was no HTTP answer. */
    public static String failureDetail(int httpStatus, String reason) {
        if (httpStatus <= 0) {
            return null;
        }
        if (reason == null || reason.trim().length() == 0) {
            return "HTTP " + httpStatus;
        }
        return "HTTP " + httpStatus + ": " + reason;
    }

    private static String enc(String v) {
        try {
            return URLEncoder.encode(v, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is not available");
        }
    }
}

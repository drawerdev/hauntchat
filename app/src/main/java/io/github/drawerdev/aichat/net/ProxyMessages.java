package io.github.drawerdev.aichat.net;

import io.github.drawerdev.aichat.util.I18n;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Short, readable texts about companion-proxy: the /health result, the hint shown when the
 * proxy cannot be reached, and the proxy's "no API key on the PC" error.
 * Pure Java (plus org.json) so it can be unit tested.
 */
public final class ProxyMessages {
    /** Error code companion-proxy sends when delegated auth is asked for but the PC has no key. */
    public static final String CODE_DELEGATED_KEY_MISSING = "delegated_key_missing";

    private ProxyMessages() {}

    /**
     * Turns the /health JSON into one short line, e.g. "Connected · keys on the PC: 2 (gemini, openai)".
     * Falls back to "Connected" when the body is not the JSON we expect.
     */
    public static String summarizeHealth(String body) {
        String connected = I18n.tr("Connected", "つながりました");
        if (body == null || body.trim().length() == 0) {
            return connected;
        }
        JSONObject json;
        try {
            json = new JSONObject(body.trim());
        } catch (JSONException e) {
            return connected;
        }
        JSONArray providers = json.optJSONArray("delegated_providers");
        if (providers == null) {
            return connected;
        }
        int n = providers.length();
        if (n == 0) {
            return connected + I18n.tr(" · no API keys on the PC", "・PC にキーはありません");
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                names.append(", ");
            }
            names.append(providers.optString(i, "?"));
        }
        return connected + I18n.tr(
                " · keys on the PC: " + n + " (" + names + ")",
                "・PC のキー " + n + " 個（" + names + "）");
    }

    /** True for "the proxy is not there" failures: refused, timed out, no route, unknown host. */
    public static boolean isUnreachable(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException
                    || t instanceof SocketTimeoutException
                    || t instanceof NoRouteToHostException
                    || t instanceof UnknownHostException) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null) {
                String m = msg.toLowerCase(Locale.US);
                if (m.contains("econnrefused") || m.contains("connection refused")
                        || m.contains("timed out") || m.contains("ehostunreach")
                        || m.contains("enetunreach") || m.contains("network is unreachable")) {
                    return true;
                }
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    public static String unreachableHint() {
        return I18n.tr(
                "Could not reach the PC proxy. Check that companion-proxy is running on the PC, "
                        + "the Proxy URL is right, and the PC and this device are on the same network.",
                "PC の中継につながりません。PC で companion-proxy が動いているか、"
                        + "プロキシ URL が正しいか、PC とこの端末が同じネットワークにあるかを確かめてください。");
    }

    /** Appends {@link #unreachableHint()} when {@code e} means the proxy could not be reached. */
    public static String withUnreachableHint(String message, Throwable e) {
        if (!isUnreachable(e)) {
            return message;
        }
        if (message == null || message.length() == 0) {
            return unreachableHint();
        }
        return message + "\n" + unreachableHint();
    }

    /**
     * Returns a readable message for errors that come from the proxy itself (not from the AI
     * provider), or null when the body is not one of them.
     */
    public static String explainProxyError(int statusCode, String body) {
        if (body == null || body.trim().length() == 0 || !body.trim().startsWith("{")) {
            return null;
        }
        try {
            JSONObject json = new JSONObject(body.trim());
            if (!CODE_DELEGATED_KEY_MISSING.equals(json.optString("code", ""))) {
                return null;
            }
            String provider = json.optString("provider", "");
            String envName = json.optString("env", "");
            String who = provider.length() > 0 ? provider : "?";
            String env = envName.length() > 0 ? envName : "…_API_KEY";
            return I18n.tr(
                    "The PC proxy has no API key for " + who + ". Set " + env
                            + " on the PC and restart companion-proxy, or turn off Delegated Auth Mode"
                            + " and enter the key in this app.",
                    "PC の中継に " + who + " の API キーが設定されていません。PC で " + env
                            + " を設定して companion-proxy を起動し直すか、代理認証モードをオフにして"
                            + "このアプリにキーを入れてください。");
        } catch (JSONException e) {
            return null;
        }
    }
}

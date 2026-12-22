package io.github.drawerdev.aichat.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;

import io.github.drawerdev.aichat.compat.Api23KeyStoreWrapper;
import io.github.drawerdev.aichat.model.ModelInfo;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.model.ProxyMode;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SecurePrefManager {
    private static final String PREF_NAME = "ai_chat_universal_secure_prefs";
    private static final String KEYSTORE_ALIAS = "ai_chat_universal_master_key_v1";

    private static final String PREFIX_KEYSTORE = "ks:";
    private static final String PREFIX_OBF_DEVICE = "v1_dev:";
    private static final String PREFIX_OBF_PASSCODE = "v1_pwd:";

    private static final String KEY_API_KEY_PREFIX = "api_key_";
    private static final String KEY_BASE_URL_PREFIX = "base_url_";
    private static final String KEY_ACTIVE_PROVIDER_ID = "active_provider_id";
    private static final String KEY_ACTIVE_MODEL_ID = "active_model_id";
    private static final String KEY_PROXY_MODE = "proxy_mode";
    private static final String KEY_PENDING_LOGIN_VERIFIER = "pending_login_verifier";
    private static final String KEY_PENDING_LOGIN_STATE = "pending_login_state";
    private static final String KEY_PENDING_LOGIN_PORT = "pending_login_port";
    private static final String KEY_PENDING_LOGIN_STARTED_AT = "pending_login_started_at";
    private static final String KEY_PROXY_URL = "proxy_url";
    private static final String KEY_PROXY_TOKEN = "proxy_token";
    private static final String KEY_PROXY_DELEGATED_AUTH = "proxy_delegated_auth";
    private static final String KEY_PROXY_BYPASS_LOCAL = "proxy_bypass_local";
    private static final String KEY_AI_TITLES = "ai_titles";
    private static final String KEY_DARK_THEME = "dark_theme";
    private static final String KEY_UNTESTED_NOTICE_PREFIX = "untested_notice_shown_";
    private static final String KEY_MAX_IMAGE_EDGE_PX = "max_image_edge_px";
    private static final String KEY_CHAT_FONT_SIZE_SP = "chat_font_size_sp";
    private static final String KEY_LANGUAGE_MODE = "language_mode";
    private static final String KEY_HARD_KEYBOARD_MODE = "hard_keyboard_mode";
    private static final String KEY_SAVED_MODELS_PREFIX = "saved_models_";
    private static final String KEY_ONBOARDING_DONE = "onboarding_done";
    private static final String KEY_ONBOARDING_JUST_DONE = "onboarding_just_done";
    private static final String KEY_AUTO_FREE_MODEL_ID = "auto_free_model_id";
    private static final String KEY_AUTO_GEMINI_MODEL_ID = "auto_gemini_model_id";

    public static final int DEFAULT_CHAT_FONT_SIZE_SP = 15;

    private static final String KEY_PASSCODE_SALT = "passcode_salt";
    private static final String KEY_PASSCODE_VERIFIER = "passcode_verifier";

    private static final String DEFAULT_MODEL_ID = "";
    private static final int PASSCODE_PBKDF_ROUNDS = 4096;
    private static final int SALT_BYTES = 16;
    private static final int NONCE_BYTES = 16;

    // Process-wide session lock state so all SecurePrefManager instances share unlock state.
    private static final Object LOCK = new Object();
    private static volatile boolean sessionUnlocked = false;
    private static volatile byte[] sessionPasscodeKey = null;

    private final Context appContext;
    private final SharedPreferences prefs;

    public SecurePrefManager(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        this.appContext = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.prefs = this.appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public String getApiKey(String providerId) {
        if (providerId == null || providerId.length() == 0) {
            return "";
        }
        return readSecret(KEY_API_KEY_PREFIX + providerId);
    }

    public void setApiKey(String providerId, String apiKey) {
        if (providerId == null || providerId.length() == 0) {
            return;
        }
        writeSecret(KEY_API_KEY_PREFIX + providerId, apiKey);
    }

    public String getBaseUrl(String providerId) {
        String key = KEY_BASE_URL_PREFIX + (providerId != null ? providerId : ProviderType.GEMINI.id);
        String stored = prefs.getString(key, null);
        if (stored != null && stored.trim().length() > 0) {
            return stored.trim();
        }
        return ProviderType.fromId(providerId).defaultBaseUrl;
    }

    public void setBaseUrl(String providerId, String baseUrl) {
        if (providerId == null || providerId.length() == 0) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        if (baseUrl == null || baseUrl.trim().length() == 0) {
            editor.remove(KEY_BASE_URL_PREFIX + providerId);
        } else {
            editor.putString(KEY_BASE_URL_PREFIX + providerId, baseUrl.trim());
        }
        editor.apply();
    }

    public String getActiveProviderId() {
        return prefs.getString(KEY_ACTIVE_PROVIDER_ID, ProviderType.GEMINI.id);
    }

    public void setActiveProviderId(String providerId) {
        String value = (providerId != null && providerId.length() > 0)
                ? providerId : ProviderType.GEMINI.id;
        prefs.edit().putString(KEY_ACTIVE_PROVIDER_ID, value).apply();
    }

    public String getActiveModelId() {
        return prefs.getString(KEY_ACTIVE_MODEL_ID, DEFAULT_MODEL_ID);
    }

    public void setActiveModelId(String modelId) {
        String value = modelId != null ? modelId.trim() : DEFAULT_MODEL_ID;
        prefs.edit().putString(KEY_ACTIVE_MODEL_ID, value).apply();
    }

    public String getLanguageMode() {
        return prefs.getString(KEY_LANGUAGE_MODE, "auto");
    }

    public void setLanguageMode(String mode) {
        String clean = (mode != null && mode.trim().length() > 0) ? mode.trim() : "auto";
        prefs.edit().putString(KEY_LANGUAGE_MODE, clean).apply();
    }

    public String getHardKeyboardMode() {
        return io.github.drawerdev.aichat.util.HardKeyboard.normalizeMode(
                prefs.getString(KEY_HARD_KEYBOARD_MODE, "auto"));
    }

    public void setHardKeyboardMode(String mode) {
        prefs.edit().putString(KEY_HARD_KEYBOARD_MODE,
                io.github.drawerdev.aichat.util.HardKeyboard.normalizeMode(mode)).apply();
    }

    public List<ModelInfo> getSavedModels(String providerId) {
        List<ModelInfo> out = new ArrayList<ModelInfo>();
        if (providerId == null || providerId.length() == 0) {
            return out;
        }
        String raw = prefs.getString(KEY_SAVED_MODELS_PREFIX + providerId, null);
        return deserializeModelsJson(providerId, raw);
    }

    public void setSavedModels(String providerId, List<ModelInfo> models) {
        if (providerId == null || providerId.length() == 0) {
            return;
        }
        String json = serializeModelsJson(models);
        prefs.edit().putString(KEY_SAVED_MODELS_PREFIX + providerId, json).apply();
    }

    public static String serializeModelsJson(List<ModelInfo> models) {
        JSONArray arr = new JSONArray();
        if (models != null) {
            for (int i = 0; i < models.size(); i++) {
                ModelInfo m = models.get(i);
                if (m == null || m.id == null || m.id.length() == 0) {
                    continue;
                }
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("id", m.id);
                    obj.put("name", m.displayName != null && m.displayName.length() > 0 ? m.displayName : m.id);
                    obj.put("vision", m.supportsVision);
                    obj.put("thinking", m.supportsThinking);
                    arr.put(obj);
                } catch (Exception ignored) {
                }
            }
        }
        return arr.toString();
    }

    public static List<ModelInfo> deserializeModelsJson(String providerId, String raw) {
        List<ModelInfo> out = new ArrayList<ModelInfo>();
        if (raw == null || raw.trim().length() == 0) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String id = obj.optString("id", "");
                if (id == null || id.length() == 0) {
                    continue;
                }
                String name = obj.optString("name", id);
                boolean vision = obj.optBoolean("vision", false);
                boolean thinking = obj.optBoolean("thinking", false);
                out.add(new ModelInfo(id, name, providerId, vision, thinking));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public int getProxyMode() {
        return prefs.getInt(KEY_PROXY_MODE, ProxyMode.AUTO);
    }

    public void setProxyMode(int mode) {
        prefs.edit().putInt(KEY_PROXY_MODE, mode).apply();
    }

    public String getProxyUrl() {
        return prefs.getString(KEY_PROXY_URL, "");
    }

    public void setProxyUrl(String url) {
        String value = url != null ? url.trim() : "";
        prefs.edit().putString(KEY_PROXY_URL, value).apply();
    }

    public String getProxyToken() {
        return readSecret(KEY_PROXY_TOKEN);
    }

    public void setProxyToken(String token) {
        writeSecret(KEY_PROXY_TOKEN, token);
    }

    public boolean isProxyDelegatedAuth() {
        return prefs.getBoolean(KEY_PROXY_DELEGATED_AUTH, true);
    }

    public void setProxyDelegatedAuth(boolean enabled) {
        prefs.edit().putBoolean(KEY_PROXY_DELEGATED_AUTH, enabled).apply();
    }

    /** Off by default: an AI-made title costs one more request after the first reply. */
    public boolean isAiTitleEnabled() {
        return prefs.getBoolean(KEY_AI_TITLES, false);
    }

    public void setAiTitleEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AI_TITLES, enabled).apply();
    }

    /** Saves a sign-in in progress. Written at once (commit), before the browser opens. */
    public boolean savePendingOpenRouterLogin(String verifier, String state, int port, long startedAtMs) {
        synchronized (LOCK) {
            try {
                if (isLocked()) {
                    return false;
                }
                return prefs.edit()
                        .putString(KEY_PENDING_LOGIN_VERIFIER, encryptPlainValue(verifier))
                        .putString(KEY_PENDING_LOGIN_STATE, encryptPlainValue(state))
                        .putInt(KEY_PENDING_LOGIN_PORT, port)
                        .putLong(KEY_PENDING_LOGIN_STARTED_AT, startedAtMs)
                        .commit();
            } catch (Exception e) {
                return false;
            }
        }
    }

    public String getPendingLoginVerifier() {
        try {
            return readSecret(KEY_PENDING_LOGIN_VERIFIER);
        } catch (Exception e) {
            return "";
        }
    }

    public String getPendingLoginState() {
        try {
            return readSecret(KEY_PENDING_LOGIN_STATE);
        } catch (Exception e) {
            return "";
        }
    }

    public int getPendingLoginPort() {
        try {
            return isLocked() ? 0 : prefs.getInt(KEY_PENDING_LOGIN_PORT, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    /** System.currentTimeMillis() of the first start; 0 when none. */
    public long getPendingLoginStartedAt() {
        try {
            return isLocked() ? 0L : prefs.getLong(KEY_PENDING_LOGIN_STARTED_AT, 0L);
        } catch (Exception e) {
            return 0L;
        }
    }

    public void clearPendingOpenRouterLogin() {
        try {
            if (!prefs.contains(KEY_PENDING_LOGIN_VERIFIER) && !prefs.contains(KEY_PENDING_LOGIN_STATE)
                    && !prefs.contains(KEY_PENDING_LOGIN_PORT) && !prefs.contains(KEY_PENDING_LOGIN_STARTED_AT)) {
                return; // nothing saved: no write on every start
            }
            prefs.edit()
                    .remove(KEY_PENDING_LOGIN_VERIFIER)
                    .remove(KEY_PENDING_LOGIN_STATE)
                    .remove(KEY_PENDING_LOGIN_PORT)
                    .remove(KEY_PENDING_LOGIN_STARTED_AT)
                    .commit();
        } catch (Exception ignored) {
            // Never crash the sign-in over this.
        }
    }

    public boolean isOnboardingDone() {
        return prefs.getBoolean(KEY_ONBOARDING_DONE, false);
    }

    public void setOnboardingDone(boolean done) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply();
    }

    /** Set when the free-start flow finishes; cleared after the first send. */
    public boolean isOnboardingJustDone() {
        return prefs.getBoolean(KEY_ONBOARDING_JUST_DONE, false);
    }

    public void setOnboardingJustDone(boolean justDone) {
        prefs.edit().putBoolean(KEY_ONBOARDING_JUST_DONE, justDone).apply();
    }

    /** The model the app picked for the free-start user; empty when there is no such flag. */
    public String getAutoFreeModelId() {
        String v = prefs.getString(KEY_AUTO_FREE_MODEL_ID, "");
        return v != null ? v : "";
    }

    public void setAutoFreeModelId(String modelId) {
        String v = modelId != null ? modelId.trim() : "";
        prefs.edit().putString(KEY_AUTO_FREE_MODEL_ID, v).apply();
    }

    /** The Gemini model the app picked from the list at first run; empty when there is no such flag. */
    public String getAutoGeminiModelId() {
        String v = prefs.getString(KEY_AUTO_GEMINI_MODEL_ID, "");
        return v != null ? v : "";
    }

    public void setAutoGeminiModelId(String modelId) {
        String v = modelId != null ? modelId.trim() : "";
        prefs.edit().putString(KEY_AUTO_GEMINI_MODEL_ID, v).apply();
    }

    /** True when any provider has a non-blank stored API key. */
    public boolean hasAnyApiKey() {
        for (ProviderType type : ProviderType.values()) {
            String key = getApiKey(type.id);
            if (key != null && key.trim().length() > 0) {
                return true;
            }
        }
        return false;
    }

    public boolean isProxyBypassLocal() {
        return prefs.getBoolean(KEY_PROXY_BYPASS_LOCAL, true);
    }

    public void setProxyBypassLocal(boolean enabled) {
        prefs.edit().putBoolean(KEY_PROXY_BYPASS_LOCAL, enabled).apply();
    }

    /** Whether the one-time "the author has not tested this provider" notice was already shown. */
    public boolean isUntestedNoticeShown(String providerId) {
        return prefs.getBoolean(KEY_UNTESTED_NOTICE_PREFIX + providerId, false);
    }

    public void setUntestedNoticeShown(String providerId) {
        prefs.edit().putBoolean(KEY_UNTESTED_NOTICE_PREFIX + providerId, true).apply();
    }

    public boolean isDarkTheme() {
        return prefs.getBoolean(KEY_DARK_THEME, true);
    }

    public void setDarkTheme(boolean dark) {
        prefs.edit().putBoolean(KEY_DARK_THEME, dark).apply();
    }

    public int getMaxImageEdgePx() {
        int defaultEdge = Build.VERSION.SDK_INT >= 21 ? 1024 : 768;
        int value = prefs.getInt(KEY_MAX_IMAGE_EDGE_PX, defaultEdge);
        return value > 0 ? value : defaultEdge;
    }

    public void setMaxImageEdgePx(int px) {
        int value = px > 0 ? px : (Build.VERSION.SDK_INT >= 21 ? 1024 : 768);
        prefs.edit().putInt(KEY_MAX_IMAGE_EDGE_PX, value).apply();
    }

    public int getChatFontSizeSp() {
        int value = prefs.getInt(KEY_CHAT_FONT_SIZE_SP, DEFAULT_CHAT_FONT_SIZE_SP);
        return normalizeChatFontSizeSp(value);
    }

    public void setChatFontSizeSp(int sp) {
        prefs.edit().putInt(KEY_CHAT_FONT_SIZE_SP, normalizeChatFontSizeSp(sp)).apply();
    }

    public static int normalizeChatFontSizeSp(int sp) {
        if (sp < 11) {
            return DEFAULT_CHAT_FONT_SIZE_SP;
        }
        return Math.min(sp, 26);
    }

    public boolean hasPasscode() {
        String verifier = prefs.getString(KEY_PASSCODE_VERIFIER, null);
        String salt = prefs.getString(KEY_PASSCODE_SALT, null);
        return verifier != null && verifier.length() > 0 && salt != null && salt.length() > 0;
    }

    public void setPasscode(String passcode) {
        if (passcode == null || passcode.length() == 0) {
            clearPasscode();
            return;
        }
        synchronized (LOCK) {
            if (isLocked()) {
                throw new IllegalStateException("Unlock with existing passcode before setting a new one");
            }
            Map<String, String> plainSecrets = readAllSecretsInternal();

            byte[] salt = new byte[SALT_BYTES];
            new SecureRandom().nextBytes(salt);
            byte[] derivedKey = derivePasscodeKey(salt, passcode);
            byte[] verifier = sha256(derivedKey);

            SharedPreferences.Editor editor = prefs.edit();
            editor.putString(KEY_PASSCODE_SALT, Base64.encodeToString(salt, Base64.NO_WRAP));
            editor.putString(KEY_PASSCODE_VERIFIER, Base64.encodeToString(verifier, Base64.NO_WRAP));
            editor.commit();

            setSessionPasscodeKey(derivedKey);
            sessionUnlocked = true;

            rewriteAllSecretsInternal(plainSecrets);
        }
    }

    public void clearPasscode() {
        synchronized (LOCK) {
            boolean wasLocked = isLocked();
            Map<String, String> plainSecrets = wasLocked ? null : readAllSecretsInternal();

            SharedPreferences.Editor editor = prefs.edit();
            editor.remove(KEY_PASSCODE_SALT);
            editor.remove(KEY_PASSCODE_VERIFIER);
            if (wasLocked) {
                // Secrets protected by unknown passcode cannot be recovered; wipe them cleanly.
                List<String> keys = collectSecretKeys();
                for (int i = 0; i < keys.size(); i++) {
                    editor.remove(keys.get(i));
                }
            }
            editor.commit();

            clearSessionPasscodeKey();
            sessionUnlocked = false;

            if (plainSecrets != null) {
                rewriteAllSecretsInternal(plainSecrets);
            }
        }
    }

    public boolean verifyPasscode(String passcode) {
        if (!hasPasscode() || passcode == null || passcode.length() == 0) {
            return false;
        }
        String saltB64 = prefs.getString(KEY_PASSCODE_SALT, null);
        String verifierB64 = prefs.getString(KEY_PASSCODE_VERIFIER, null);
        if (saltB64 == null || verifierB64 == null) {
            return false;
        }
        byte[] salt = Base64.decode(saltB64, Base64.DEFAULT);
        byte[] expectedVerifier = Base64.decode(verifierB64, Base64.DEFAULT);
        byte[] derived = derivePasscodeKey(salt, passcode);
        byte[] actualVerifier = sha256(derived);
        boolean ok = constantTimeEquals(expectedVerifier, actualVerifier);
        Arrays.fill(derived, (byte) 0);
        return ok;
    }

    public boolean isLocked() {
        if (!hasPasscode()) {
            return false;
        }
        synchronized (LOCK) {
            return !sessionUnlocked;
        }
    }

    public boolean unlockWithPasscode(String passcode) {
        synchronized (LOCK) {
            if (!hasPasscode()) {
                sessionUnlocked = true;
                return true;
            }
            if (passcode == null || passcode.length() == 0) {
                return false;
            }
            String saltB64 = prefs.getString(KEY_PASSCODE_SALT, null);
            String verifierB64 = prefs.getString(KEY_PASSCODE_VERIFIER, null);
            if (saltB64 == null || verifierB64 == null) {
                return false;
            }
            byte[] salt = Base64.decode(saltB64, Base64.DEFAULT);
            byte[] expectedVerifier = Base64.decode(verifierB64, Base64.DEFAULT);
            byte[] derived = derivePasscodeKey(salt, passcode);
            byte[] actualVerifier = sha256(derived);
            if (constantTimeEquals(expectedVerifier, actualVerifier)) {
                setSessionPasscodeKey(derived);
                sessionUnlocked = true;
                return true;
            }
            Arrays.fill(derived, (byte) 0);
            return false;
        }
    }

    public void lockNow() {
        synchronized (LOCK) {
            sessionUnlocked = false;
            clearSessionPasscodeKey();
        }
    }

    private String readSecret(String prefKey) {
        synchronized (LOCK) {
            if (isLocked()) {
                return "";
            }
            String stored = prefs.getString(prefKey, null);
            if (stored == null || stored.length() == 0) {
                return "";
            }
            return decryptStoredValue(stored);
        }
    }

    private void writeSecret(String prefKey, String plainValue) {
        synchronized (LOCK) {
            if (isLocked()) {
                throw new IllegalStateException("Cannot modify secrets while locked");
            }
            SharedPreferences.Editor editor = prefs.edit();
            if (plainValue == null || plainValue.length() == 0) {
                editor.remove(prefKey);
            } else {
                editor.putString(prefKey, encryptPlainValue(plainValue));
            }
            editor.apply();
        }
    }

    private Map<String, String> readAllSecretsInternal() {
        Map<String, String> result = new HashMap<String, String>();
        List<String> keys = collectSecretKeys();
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            String raw = prefs.getString(key, null);
            if (raw != null && raw.length() > 0) {
                String plain = decryptStoredValue(raw);
                if (plain.length() > 0) {
                    result.put(key, plain);
                }
            }
        }
        return result;
    }

    private void rewriteAllSecretsInternal(Map<String, String> plainSecrets) {
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, String> entry : plainSecrets.entrySet()) {
            editor.putString(entry.getKey(), encryptPlainValue(entry.getValue()));
        }
        editor.commit();
    }

    private List<String> collectSecretKeys() {
        List<String> keys = new ArrayList<String>();
        Map<String, ?> all = prefs.getAll();
        if (all != null) {
            for (String key : all.keySet()) {
                if (key.startsWith(KEY_API_KEY_PREFIX) || KEY_PROXY_TOKEN.equals(key)) {
                    keys.add(key);
                }
            }
        }
        return keys;
    }

    private String encryptPlainValue(String plainText) {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                String enc = Api23KeyStoreWrapper.encrypt(KEYSTORE_ALIAS, plainText);
                if (enc != null) {
                    return PREFIX_KEYSTORE + enc;
                }
            } catch (Exception ignored) {
                // Fall back to obfuscation if KeyStore is unavailable on device/test environment.
            }
        }
        boolean withPasscode = hasPasscode() && sessionPasscodeKey != null;
        byte[] key = getLegacyXorKey(withPasscode);
        String payload = xorEncrypt(plainText, key);
        Arrays.fill(key, (byte) 0);
        return (withPasscode ? PREFIX_OBF_PASSCODE : PREFIX_OBF_DEVICE) + payload;
    }

    private String decryptStoredValue(String stored) {
        if (stored.startsWith(PREFIX_KEYSTORE)) {
            if (Build.VERSION.SDK_INT >= 23) {
                try {
                    String dec = Api23KeyStoreWrapper.decrypt(
                            KEYSTORE_ALIAS, stored.substring(PREFIX_KEYSTORE.length()));
                    return dec != null ? dec : "";
                } catch (Exception ignored) {
                    return "";
                }
            }
            return "";
        }
        if (stored.startsWith(PREFIX_OBF_PASSCODE)) {
            if (sessionPasscodeKey == null) {
                return "";
            }
            byte[] key = getLegacyXorKey(true);
            String dec = xorDecrypt(stored.substring(PREFIX_OBF_PASSCODE.length()), key);
            Arrays.fill(key, (byte) 0);
            return dec;
        }
        if (stored.startsWith(PREFIX_OBF_DEVICE)) {
            byte[] key = getLegacyXorKey(false);
            String dec = xorDecrypt(stored.substring(PREFIX_OBF_DEVICE.length()), key);
            Arrays.fill(key, (byte) 0);
            return dec;
        }
        return "";
    }

    private byte[] getLegacyXorKey(boolean includePasscode) {
        String androidId = Settings.Secure.getString(
                appContext.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null || androidId.length() == 0) {
            androidId = "fallback_android_id";
        }
        String pkg = appContext.getPackageName();
        if (pkg == null) {
            pkg = "io.github.drawerdev.aichat";
        }
        byte[] baseInput = toUtf8(androidId + ":" + pkg + ":legacy_v1");
        byte[] deviceKey = sha256(baseInput);
        if (!includePasscode || sessionPasscodeKey == null) {
            return deviceKey;
        }
        byte[] combined = new byte[deviceKey.length + sessionPasscodeKey.length];
        System.arraycopy(deviceKey, 0, combined, 0, deviceKey.length);
        System.arraycopy(sessionPasscodeKey, 0, combined, deviceKey.length, sessionPasscodeKey.length);
        byte[] result = sha256(combined);
        Arrays.fill(deviceKey, (byte) 0);
        Arrays.fill(combined, (byte) 0);
        return result;
    }

    private static String xorEncrypt(String plainText, byte[] key) {
        byte[] plainBytes = toUtf8(plainText);
        byte[] nonce = new byte[NONCE_BYTES];
        new SecureRandom().nextBytes(nonce);

        byte[] out = new byte[NONCE_BYTES + plainBytes.length];
        System.arraycopy(nonce, 0, out, 0, NONCE_BYTES);

        xorWithKeystream(plainBytes, 0, out, NONCE_BYTES, plainBytes.length, key, nonce);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    private static String xorDecrypt(String encoded, byte[] key) {
        try {
            byte[] data = Base64.decode(encoded, Base64.DEFAULT);
            if (data.length <= NONCE_BYTES) {
                return "";
            }
            byte[] nonce = new byte[NONCE_BYTES];
            System.arraycopy(data, 0, nonce, 0, NONCE_BYTES);
            int payloadLen = data.length - NONCE_BYTES;
            byte[] plain = new byte[payloadLen];
            xorWithKeystream(data, NONCE_BYTES, plain, 0, payloadLen, key, nonce);
            return new String(plain, "UTF-8");
        } catch (Exception ignored) {
            return "";
        }
    }

    private static void xorWithKeystream(
            byte[] src, int srcOffset,
            byte[] dst, int dstOffset,
            int len,
            byte[] key,
            byte[] nonce) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            int processed = 0;
            int counter = 0;
            while (processed < len) {
                md.reset();
                md.update(key);
                md.update(nonce);
                md.update((byte) (counter >>> 24));
                md.update((byte) (counter >>> 16));
                md.update((byte) (counter >>> 8));
                md.update((byte) counter);
                byte[] block = md.digest();
                int take = Math.min(block.length, len - processed);
                for (int i = 0; i < take; i++) {
                    dst[dstOffset + processed + i] = (byte) (src[srcOffset + processed + i] ^ block[i]);
                }
                processed += take;
                counter++;
            }
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] derivePasscodeKey(byte[] salt, String passcode) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] passBytes = toUtf8(passcode);
            md.update(salt);
            md.update(passBytes);
            byte[] digest = md.digest();
            for (int i = 1; i < PASSCODE_PBKDF_ROUNDS; i++) {
                md.reset();
                md.update(digest);
                md.update(salt);
                digest = md.digest();
            }
            return digest;
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] sha256(byte[] input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(input);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] toUtf8(String value) {
        try {
            return value.getBytes("UTF-8");
        } catch (Exception e) {
            throw new IllegalStateException("UTF-8 unsupported", e);
        }
    }

    private static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= (a[i] ^ b[i]);
        }
        return diff == 0;
    }

    private static void setSessionPasscodeKey(byte[] key) {
        clearSessionPasscodeKey();
        sessionPasscodeKey = key;
    }

    private static void clearSessionPasscodeKey() {
        if (sessionPasscodeKey != null) {
            Arrays.fill(sessionPasscodeKey, (byte) 0);
            sessionPasscodeKey = null;
        }
    }
}

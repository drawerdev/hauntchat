package io.github.drawerdev.aichat.net;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import io.github.drawerdev.aichat.BuildConfig;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.model.ModelInfo;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.model.ProxyMode;
import io.github.drawerdev.aichat.onboarding.FreeStartErrors;
import io.github.drawerdev.aichat.onboarding.OnboardingLogic;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.util.I18n;

import java.io.EOFException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

/**
 * Coordinates provider adapters, proxy/direct routing, retries,
 * title generation, model discovery, and 50-80ms UI-throttled streaming callbacks.
 */
public final class LlmDispatcher {
    private static final int MAX_RETRIES = 2;
    private static final long INITIAL_BACKOFF_MS = 1000L;
    private static final long UI_THROTTLE_MS = 64L;
    private static final int TITLE_LOCAL_MAX_CHARS = 32;
    private static final String TITLE_LOG_TAG = "HauntChatTitle";
    private static final int TITLE_MAX_RETRIES = 2;
    private static final long[] TITLE_RETRY_BACKOFF_MS = new long[]{1000L, 2000L};
    private static final int TITLE_CONNECT_TIMEOUT_MS = 8000;
    private static final int TITLE_READ_TIMEOUT_MS = 60000;

    public static final int STATUS_CONNECTING = 1;
    public static final int STATUS_RETRYING = 2;

    public interface StreamCallback {
        void onStatus(int status, int attempt, int maxRetries, int httpStatus);
        void onThinkingDelta(String delta);
        void onContentDelta(String delta);
        void onComplete();
        void onError(String message, boolean partialPreserved);

        /**
         * Called on the main thread right before {@link #onError}, with what the error report
         * needs: the HTTP status (0 when there was none), whether the request went via the proxy,
         * the stage the attempt had reached ("connecting", "waiting", "receiving" or "-"), the
         * short name of the exception ("in-reply error" for an error inside the reply, "-" when
         * unknown) and the seconds from the start of the attempt (-1 when unknown).
         */
        void onErrorDetails(int httpStatus, boolean viaProxy, String stage, String errorType,
                            int elapsedSec);
    }

    public interface ModelsCallback {
        void onSuccess(List<ModelInfo> models);
        void onError(String message);
    }

    /** Result of {@link #checkModelsAccess}; delivered on the main thread. */
    public interface KeyCheckCallback {
        void onResult(boolean ok, int httpStatus, boolean handshakeRefused, String message,
                      List<String> modelIds);
    }

    public interface HealthCallback {
        void onResult(boolean ok, String detail);
    }

    public interface TitleCallback {
        void onTitle(String title);
    }

    private final Context appContext;
    private final SecurePrefManager prefs;
    private final RawHttpClient httpClient;
    private final Handler mainHandler;
    private final ExecutorService executor;

    public LlmDispatcher(Context context, SecurePrefManager prefs) {
        this.appContext = context.getApplicationContext();
        this.prefs = prefs;
        BundledTrustManager trustManager = BundledTrustManager.create(this.appContext);
        this.httpClient = new RawHttpClient(trustManager);
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.executor = Executors.newCachedThreadPool();
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    public RawHttpClient.CancelToken sendChat(final List<ChatMessage> history,
                                              final String systemPrompt,
                                              final ProviderType provider,
                                              final String modelId,
                                              final StreamCallback callback) {
        final RawHttpClient.CancelToken cancelToken = new RawHttpClient.CancelToken();
        final ProviderType effectiveProvider = provider != null ? provider : ProviderType.GEMINI;

        executor.execute(new Runnable() {
            @Override
            public void run() {
                executeChatWithRetry(history, systemPrompt, effectiveProvider, modelId, callback, cancelToken);
            }
        });
        return cancelToken;
    }

    private void executeChatWithRetry(List<ChatMessage> history,
                                      String systemPrompt,
                                      ProviderType provider,
                                      String modelId,
                                      StreamCallback callback,
                                      RawHttpClient.CancelToken cancelToken) {
        final StreamAccumulator accumulator = new StreamAccumulator(mainHandler, callback);
        final ProviderAdapter adapter = ProviderAdapter.forProvider(provider);

        String baseUrl = prefs.getBaseUrl(provider.id);
        String apiKey = prefs.getApiKey(provider.id);
        String targetUrl = adapter.buildChatUrl(baseUrl, modelId, true);
        RoutingConfig routing = resolveRouting(targetUrl);
        accumulator.setViaProxy(routing.useProxy);
        final boolean freeFlagged = OnboardingLogic.isAutoFreeModel(
                prefs.getAutoFreeModelId(), provider.id, modelId);
        final boolean geminiFlagged = OnboardingLogic.isAutoGeminiModel(
                prefs.getAutoGeminiModelId(), provider.id, modelId);

        if (routing.useProxy && isBlank(routing.proxyUrl)) {
            accumulator.finishError("Proxy URL is not configured", false);
            return;
        }
        if (provider.requiresKey && !(routing.useProxy && routing.delegatedAuth) && isBlank(apiKey)) {
            accumulator.finishError("API key is not configured for " + provider.displayName, false);
            return;
        }

        final String requestBody;
        try {
            requestBody = adapter.buildChatBody(history, systemPrompt, modelId, true);
        } catch (Exception e) {
            accumulator.finishError("Failed to build request payload: " + e.getMessage(), false);
            return;
        }

        String requestUrl = routing.useProxy ? buildProxyEndpoint(routing.proxyUrl) : targetUrl;
        Map<String, String> headers = buildRoutedHeaders(
                adapter, provider, apiKey, targetUrl, routing, true);

        final boolean expectsEndSignal = expectsEndSignal(provider, baseUrl);

        int attempt = 0;
        while (true) {
            if (cancelToken.isCancelled()) {
                accumulator.finishSuccess();
                return;
            }
            accumulator.dispatchStatus(STATUS_CONNECTING, attempt, MAX_RETRIES, 0);

            final AttemptState state = new AttemptState();
            RawHttpClient.SseListener listener = new RawHttpClient.SseListener() {
                @Override
                public void onStage(int stage) {
                    state.stage = stage;
                }

                @Override
                public void onEvent(String event, String data) {
                    if (cancelToken.isCancelled() || state.failed) {
                        return;
                    }
                    ProviderAdapter.ParseResult res = adapter.parseStreamEvent(event, data);
                    if (res == null) {
                        return;
                    }
                    if (res.errorMessage != null && res.errorMessage.length() > 0) {
                        state.failed = true;
                        state.errorMessage = res.errorMessage;
                        state.statusCode = res.errorStatus > 0 ? res.errorStatus : -1;
                        return;
                    }
                    if (res.thinkingDelta != null && res.thinkingDelta.length() > 0) {
                        state.receivedAnyChunk = true;
                        accumulator.appendThinking(res.thinkingDelta);
                    }
                    if (res.textDelta != null && res.textDelta.length() > 0) {
                        state.receivedAnyChunk = true;
                        state.receivedText = true;
                        accumulator.appendContent(res.textDelta);
                    }
                    if (res.done) {
                        state.streamDone = true;
                    }
                }

                @Override
                public void onComplete() {
                    if (cancelToken.isCancelled()) {
                        state.cancelled = true;
                        return;
                    }
                    if (!state.failed && endedWithoutSignal(state.streamDone, expectsEndSignal)) {
                        state.failed = true;
                        state.statusCode = 200;
                        state.exception = new EOFException("reply ended without its end signal");
                    }
                }

                @Override
                public void onError(int statusCode, String body, Exception e) {
                    if (cancelToken.isCancelled()) {
                        state.cancelled = true;
                        return;
                    }
                    if (state.errorMessage != null) {
                        // An error that arrived inside the reply came first; the dropped
                        // connection after it must not replace its text or number.
                        state.failed = true;
                        return;
                    }
                    if (droppedAfterEnd(statusCode, e, state.streamDone)) {
                        return;
                    }
                    state.failed = true;
                    state.statusCode = statusCode;
                    state.errorBody = body;
                    state.exception = e;
                }
            };

            if (adapter.usesNdjson()) {
                httpClient.executeNdjsonRequest("POST", requestUrl, headers, requestBody, listener, cancelToken);
            } else {
                httpClient.executeSseRequest("POST", requestUrl, headers, requestBody, listener, cancelToken);
            }

            if (cancelToken.isCancelled() || state.cancelled) {
                accumulator.finishSuccess();
                return;
            }

            if (!state.failed) {
                accumulator.finishSuccess();
                return;
            }

            if (state.receivedAnyChunk) {
                String msg = buildFailureMessage(state.statusCode, state.errorBody, state.exception,
                        state.errorMessage, routing.useProxy, state.receivedText,
                        state.stage, state.elapsedSec());
                accumulator.setHttpStatus(state.statusCode);
                accumulator.setFailureInfo(state.stage, state.errorType(), state.elapsedSec());
                accumulator.finishError(msg, true);
                return;
            }

            String freeBody = !isBlank(state.errorBody) ? state.errorBody : state.errorMessage;
            if (attempt < MAX_RETRIES
                    && !FreeStartErrors.skipRetry(freeFlagged, state.statusCode, freeBody)
                    && isRetryableError(state.statusCode, state.exception, state.errorMessage,
                    state.stage)) {
                attempt++;
                accumulator.dispatchStatus(STATUS_RETRYING, attempt, MAX_RETRIES, state.statusCode);
                long backoffMs = INITIAL_BACKOFF_MS * (1L << (attempt - 1));
                if (!sleepWithCancel(backoffMs, cancelToken)) {
                    accumulator.finishSuccess();
                    return;
                }
                continue;
            }

            String finalMsg = buildFailureMessage(state.statusCode, state.errorBody, state.exception,
                    state.errorMessage, routing.useProxy, false, state.stage, state.elapsedSec());
            String freeMsg = FreeStartErrors.messageFor(freeFlagged, state.statusCode, freeBody);
            if (freeMsg == null) {
                freeMsg = FreeStartErrors.geminiMessageFor(geminiFlagged, state.statusCode);
            }
            if (freeMsg != null) {
                finalMsg = freeMsg;
            }
            accumulator.setHttpStatus(state.statusCode);
            accumulator.setFailureInfo(state.stage, state.errorType(), state.elapsedSec());
            accumulator.finishError(finalMsg, false);
            return;
        }
    }

    public void fetchModels(final ProviderType provider, final ModelsCallback callback) {
        final ProviderType effectiveProvider = provider != null ? provider : ProviderType.GEMINI;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<ModelInfo> models = fetchModelsInternal(
                            httpClient, prefs, effectiveProvider);
                    postModelsSuccess(callback, models);
                } catch (Exception e) {
                    String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    postModelsError(callback, msg);
                }
            }
        });
    }

    public static List<ModelInfo> fetchModels(Context context,
                                              SecurePrefManager prefs,
                                              ProviderType provider) throws IOException {
        ProviderType effectiveProvider = provider != null ? provider : ProviderType.GEMINI;
        RawHttpClient client = new RawHttpClient(BundledTrustManager.create(context));
        return fetchModelsInternal(client, prefs, effectiveProvider);
    }

    private static List<ModelInfo> fetchModelsInternal(RawHttpClient client,
                                                       SecurePrefManager prefs,
                                                       ProviderType provider) throws IOException {
        ProviderAdapter adapter = ProviderAdapter.forProvider(provider);
        String baseUrl = prefs.getBaseUrl(provider.id);
        String apiKey = prefs.getApiKey(provider.id);
        String targetUrl = adapter.buildModelsUrl(baseUrl);
        if (isBlank(targetUrl)) {
            throw new IOException("Base URL is not configured for " + provider.displayName);
        }

        RoutingConfig routing = resolveRouting(client, prefs, targetUrl);
        if (routing.useProxy && isBlank(routing.proxyUrl)) {
            throw new IOException("Proxy URL is not configured");
        }
        if (provider.requiresKey
                && !(routing.useProxy && routing.delegatedAuth)
                && isBlank(apiKey)) {
            throw new IOException("API key is not configured for " + provider.displayName);
        }

        String requestUrl = routing.useProxy ? buildProxyEndpoint(routing.proxyUrl) : targetUrl;
        Map<String, String> headers = buildRoutedHeaders(
                adapter, provider, apiKey, targetUrl, routing, false);

        int maxFetchRetries = 1;
        for (int attempt = 0; ; attempt++) {
            try {
                RawHttpClient.HttpResponse response = client.executeJsonRequest(
                        "GET", requestUrl, headers, null);

                if (response.isSuccessful()) {
                    List<ModelInfo> parsed = adapter.parseModelsResponse(response.body);
                    List<ModelInfo> safe = parsed != null ? parsed : Collections.<ModelInfo>emptyList();
                    if (prefs != null) {
                        prefs.setSavedModels(provider.id, safe);
                    }
                    return safe;
                }
                if (attempt < maxFetchRetries && isRetryableError(response.statusCode, null, null)) {
                    try {
                        Thread.sleep(800L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }
                String proxyMsg = routing.useProxy
                        ? ProxyMessages.explainProxyError(response.statusCode, response.body) : null;
                throw new HttpStatusException(response.statusCode, proxyMsg != null ? proxyMsg
                        : ProviderAdapter.extractErrorMessage(response.statusCode, response.body));
            } catch (HttpStatusException statusEx) {
                throw statusEx;
            } catch (IOException ioEx) {
                if (attempt < maxFetchRetries && !(ioEx instanceof SSLException)) {
                    try {
                        Thread.sleep(800L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        throw ioEx;
                    }
                    continue;
                }
                if (routing.useProxy && ProxyMessages.isUnreachable(ioEx)) {
                    String base = ioEx.getMessage() != null ? ioEx.getMessage() : ioEx.getClass().getSimpleName();
                    throw new IOException(ProxyMessages.withUnreachableHint(base, ioEx), ioEx);
                }
                if (!routing.useProxy && Build.VERSION.SDK_INT < 21
                        && ProxyMessages.isHandshakeRefused(ioEx)) {
                    String base = ioEx.getMessage() != null ? ioEx.getMessage() : ioEx.getClass().getSimpleName();
                    throw new IOException(ProxyMessages.withRelayNeededHint(
                            base, ioEx, Build.VERSION.SDK_INT), ioEx);
                }
                throw ioEx;
            }
        }
        throw new IOException("Model fetch interrupted");
    }

    /**
     * Checks that the stored key works by fetching the model list. The result is delivered on the
     * main thread. The HTTP status is 0 when there was no HTTP answer.
     */
    public void checkModelsAccess(final ProviderType provider, final KeyCheckCallback cb) {
        final ProviderType effectiveProvider = provider != null ? provider : ProviderType.GEMINI;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                int status = 0;
                boolean handshake = false;
                String message = null;
                List<String> modelIds = null;
                try {
                    List<ModelInfo> fetched = fetchModelsInternal(httpClient, prefs, effectiveProvider);
                    ok = true;
                    modelIds = new ArrayList<String>();
                    if (fetched != null) {
                        for (ModelInfo mi : fetched) {
                            if (mi != null && mi.id != null) {
                                modelIds.add(mi.id);
                            }
                        }
                    }
                } catch (Exception e) {
                    if (e instanceof HttpStatusException) {
                        status = ((HttpStatusException) e).statusCode;
                    }
                    handshake = ProxyMessages.isHandshakeRefused(e);
                    message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                }
                postKeyCheck(cb, ok, status, handshake, message, modelIds);
            }
        });
    }

    private void postKeyCheck(final KeyCheckCallback cb, final boolean ok, final int status,
                              final boolean handshake, final String message,
                              final List<String> modelIds) {
        if (cb == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(ok, status, handshake, message, modelIds);
            }
        });
    }

    /**
     * Whether a message could be sent now with the saved settings: the same checks as
     * {@link #sendChat}. The proxy-or-direct decision uses the host of the provider's chat URL.
     */
    public boolean isActiveProviderConfigured(ProviderType p) {
        ProviderType provider = p != null ? p : ProviderType.GEMINI;
        ProviderAdapter adapter = ProviderAdapter.forProvider(provider);
        String targetUrl = adapter.buildChatUrl(prefs.getBaseUrl(provider.id), "x", true);
        RoutingConfig routing = resolveRouting(targetUrl);
        return OnboardingLogic.isConfigured(provider.requiresKey,
                !isBlank(prefs.getApiKey(provider.id)), routing.useProxy,
                isBlank(routing.proxyUrl), routing.delegatedAuth);
    }

    public void testProxyHealth(final HealthCallback callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                String proxyUrl = prefs.getProxyUrl();
                if (isBlank(proxyUrl)) {
                    postHealth(callback, false, "Proxy URL is empty");
                    return;
                }
                try {
                    String detail = testProxyHealthInternal(httpClient, proxyUrl, prefs.getProxyToken());
                    postHealth(callback, true, detail);
                } catch (Exception e) {
                    String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    postHealth(callback, false, msg);
                }
            }
        });
    }

    public static String testProxyHealth(Context context,
                                         String proxyUrl,
                                         String proxyToken) throws IOException {
        RawHttpClient client = new RawHttpClient(BundledTrustManager.create(context));
        return testProxyHealthInternal(client, proxyUrl, proxyToken);
    }

    private static String testProxyHealthInternal(RawHttpClient client,
                                                  String proxyUrl,
                                                  String proxyToken) throws IOException {
        if (isBlank(proxyUrl)) {
            throw new IOException("Proxy URL is empty");
        }
        client.setAllowedProxyHost(extractHost(proxyUrl));
        String healthUrl = ProviderAdapter.normalizeBaseUrl(proxyUrl, "") + "/health";
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (!isBlank(proxyToken)) {
            headers.put("X-Proxy-Token", proxyToken.trim());
        }
        RawHttpClient.HttpResponse response;
        try {
            response = client.executeJsonRequest("GET", healthUrl, headers, null, 5000, 5000);
        } catch (IOException e) {
            if (ProxyMessages.isUnreachable(e)) {
                String base = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                throw new IOException(ProxyMessages.withUnreachableHint(base, e), e);
            }
            throw e;
        }
        if (response.isSuccessful()) {
            return ProxyMessages.summarizeHealth(response.body);
        }
        throw new IOException(ProviderAdapter.extractErrorMessage(response.statusCode, response.body));
    }

    public void generateTitle(final ProviderType provider,
                              final String modelId,
                              final String firstUserText,
                              final String firstAssistantText,
                              final TitleCallback callback) {
        final String fallback = buildLocalTitle(firstUserText);
        final ProviderType effectiveProvider = provider != null ? provider : ProviderType.GEMINI;
        if (!prefs.isAiTitleEnabled()) {
            // Default: no extra request (it would cost money on paid APIs).
            if (BuildConfig.DEBUG) {
                Log.d(TITLE_LOG_TAG, "skip: aiTitleEnabled=false");
            }
            postTitle(callback, fallback);
            return;
        }

        executor.execute(new Runnable() {
            @Override
            public void run() {
                long startMs = System.currentTimeMillis();
                String apiKey = null;
                String proxyToken = null;
                int attempt = 0;
                try {
                    ProviderAdapter adapter = ProviderAdapter.forProvider(effectiveProvider);
                    String baseUrl = prefs.getBaseUrl(effectiveProvider.id);
                    apiKey = prefs.getApiKey(effectiveProvider.id);
                    String targetUrl = adapter.buildChatUrl(baseUrl, modelId, false);
                    RoutingConfig routing = resolveRouting(targetUrl);
                    proxyToken = routing.proxyToken;

                    if (routing.useProxy && isBlank(routing.proxyUrl)) {
                        if (BuildConfig.DEBUG) {
                            Log.d(TITLE_LOG_TAG, "skip: proxyUrl blank provider=" + effectiveProvider.id);
                        }
                        postTitle(callback, fallback);
                        return;
                    }
                    if (effectiveProvider.requiresKey
                            && !(routing.useProxy && routing.delegatedAuth)
                            && isBlank(apiKey)) {
                        if (BuildConfig.DEBUG) {
                            Log.d(TITLE_LOG_TAG, "skip: missing apiKey provider=" + effectiveProvider.id);
                        }
                        postTitle(callback, fallback);
                        return;
                    }

                    String userExcerpt = truncate(firstUserText, 500);
                    String assistantExcerpt = truncate(firstAssistantText, 500);
                    String prompt = "Generate a concise title (max 20 characters or 5 words, no quotes, no trailing period) "
                            + "in the same language as the conversation:\n"
                            + "User: " + userExcerpt + "\n"
                            + "Assistant: " + assistantExcerpt;

                    ChatMessage msg = new ChatMessage(0L, ChatMessage.ROLE_USER, prompt, modelId, System.currentTimeMillis());
                    List<ChatMessage> oneShot = Collections.singletonList(msg);
                    String body = adapter.buildChatBody(oneShot, "Reply with only the short title.", modelId, false);

                    String requestUrl = routing.useProxy ? buildProxyEndpoint(routing.proxyUrl) : targetUrl;
                    Map<String, String> headers = buildRoutedHeaders(
                            adapter, effectiveProvider, apiKey, targetUrl, routing, true);

                    while (true) {
                        RawHttpClient.HttpResponse response = httpClient.executeJsonRequest(
                                "POST", requestUrl, headers, body,
                                TITLE_CONNECT_TIMEOUT_MS, TITLE_READ_TIMEOUT_MS);
                        long elapsedMs = System.currentTimeMillis() - startMs;
                        if (response.isSuccessful()) {
                            String rawTitle = adapter.parseNonStreamResponse(response.body);
                            String cleaned = cleanGeneratedTitle(rawTitle);
                            int rawLen = rawTitle != null ? rawTitle.length() : -1;
                            int cleanedLen = cleaned.length();
                            if (cleanedLen > 0) {
                                if (BuildConfig.DEBUG) {
                                    Log.d(TITLE_LOG_TAG, "ok: provider=" + effectiveProvider.id
                                            + " model=" + modelId
                                            + " status=" + response.statusCode
                                            + " retries=" + attempt
                                            + " elapsedMs=" + elapsedMs
                                            + " rawLen=" + rawLen
                                            + " cleanedLen=" + cleanedLen);
                                }
                                postTitle(callback, cleaned);
                                return;
                            }
                            if (BuildConfig.DEBUG) {
                                Log.w(TITLE_LOG_TAG, "empty: provider=" + effectiveProvider.id
                                        + " model=" + modelId
                                        + " status=" + response.statusCode
                                        + " retries=" + attempt
                                        + " elapsedMs=" + elapsedMs
                                        + " rawLen=" + rawLen
                                        + " cleanedLen=0"
                                        + " bodyHead=" + safeLogSnippet(response.body, 200, apiKey, proxyToken));
                            }
                            break;
                        }
                        if (BuildConfig.DEBUG) {
                            Log.w(TITLE_LOG_TAG, "httpError: provider=" + effectiveProvider.id
                                    + " model=" + modelId
                                    + " status=" + response.statusCode
                                    + " retries=" + attempt
                                    + " elapsedMs=" + elapsedMs
                                    + " bodyHead=" + safeLogSnippet(response.body, 200, apiKey, proxyToken));
                        }
                        if (!isRetryableTitleStatus(response.statusCode) || attempt >= TITLE_MAX_RETRIES) {
                            break;
                        }
                        long waitMs = TITLE_RETRY_BACKOFF_MS[attempt];
                        attempt++;
                        if (BuildConfig.DEBUG) {
                            Log.d(TITLE_LOG_TAG, "retry: provider=" + effectiveProvider.id
                                    + " model=" + modelId
                                    + " nextRetry=" + attempt
                                    + " waitMs=" + waitMs);
                        }
                        try {
                            Thread.sleep(waitMs);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                } catch (Exception e) {
                    if (BuildConfig.DEBUG) {
                        long elapsedMs = System.currentTimeMillis() - startMs;
                        Log.w(TITLE_LOG_TAG, "exception: provider=" + effectiveProvider.id
                                + " model=" + modelId
                                + " retries=" + attempt
                                + " elapsedMs=" + elapsedMs
                                + " ex=" + e.getClass().getSimpleName()
                                + " msg=" + safeLogSnippet(e.getMessage(), 200, apiKey, proxyToken));
                    }
                }
                postTitle(callback, fallback);
            }
        });
    }

    /** HTTP status codes for which title generation should be retried (rate limit or 5xx). */
    public static boolean isRetryableTitleStatus(int statusCode) {
        return statusCode == 429 || (statusCode >= 500 && statusCode < 600);
    }

    private static String safeLogSnippet(String text, int maxLen, String secret1, String secret2) {
        if (text == null) {
            return "";
        }
        String sanitized = text;
        String[] secrets = new String[]{secret1, secret2};
        for (int i = 0; i < secrets.length; i++) {
            String sec = secrets[i];
            if (sec != null) {
                String trimmedSec = sec.trim();
                if (trimmedSec.length() >= 4) {
                    sanitized = sanitized.replace(trimmedSec, "[REDACTED]");
                }
            }
        }
        sanitized = sanitized.replace('\r', ' ').replace('\n', ' ').trim();
        if (sanitized.length() <= maxLen) {
            return sanitized;
        }
        return sanitized.substring(0, maxLen);
    }

    public static List<ModelInfo> getBuiltInModels(ProviderType provider) {
        return Collections.emptyList();
    }

    private RoutingConfig resolveRouting(String targetUrl) {
        return resolveRouting(httpClient, prefs, targetUrl);
    }

    private static RoutingConfig resolveRouting(RawHttpClient client,
                                                SecurePrefManager prefs,
                                                String targetUrl) {
        String proxyUrl = prefs.getProxyUrl();
        String proxyToken = prefs.getProxyToken();
        int proxyMode = prefs.getProxyMode();
        boolean delegatedAuth = prefs.isProxyDelegatedAuth();
        boolean bypassLocal = prefs.isProxyBypassLocal();

        client.setForceTls12OnApi16(true);
        client.setAllowedProxyHost(extractHost(proxyUrl));

        boolean useProxy;
        String targetHost = extractHost(targetUrl);
        if (bypassLocal && RawHttpClient.isLocalAddress(targetHost)) {
            useProxy = false;
        } else if (proxyMode == ProxyMode.ALWAYS_DIRECT) {
            useProxy = false;
        } else if (proxyMode == ProxyMode.ALWAYS_PROXY) {
            useProxy = true;
        } else {
            // ProxyMode.AUTO: see autoUsesProxy
            useProxy = autoUsesProxy(Build.VERSION.SDK_INT, proxyUrl);
        }
        return new RoutingConfig(useProxy, proxyUrl, proxyToken, delegatedAuth);
    }

    /**
     * ProxyMode.AUTO: API 21+ always direct. API 20 and below: via proxy if a proxy URL is set,
     * otherwise direct. API 16-19 force TLS 1.2; API 15 and below use the device's TLS 1.0,
     * which few providers still accept.
     */
    static boolean autoUsesProxy(int sdkInt, String proxyUrl) {
        if (sdkInt >= 21) {
            return false;
        }
        return !isBlank(proxyUrl);
    }

    private static Map<String, String> buildRoutedHeaders(ProviderAdapter adapter,
                                                            ProviderType provider,
                                                            String apiKey,
                                                            String targetUrl,
                                                            RoutingConfig routing,
                                                            boolean hasJsonBody) {
        if (!routing.useProxy) {
            Map<String, String> direct = adapter.buildHeaders(apiKey);
            if (!hasJsonBody) {
                direct.remove("Content-Type");
            }
            return direct;
        }

        return buildProxyHeaders(adapter, provider, apiKey, targetUrl,
                routing.proxyToken, routing.delegatedAuth, hasJsonBody);
    }

    /**
     * Headers for a request sent through companion-proxy. Public so it can be unit tested.
     * <p>
     * With delegated auth the API key never leaves the device: the adapter's headers are built
     * without it (provider headers such as {@code anthropic-version} are kept). For providers
     * that need a key, {@code X-Delegated-Auth: 1} asks the proxy to add the key stored on the
     * PC, and the proxy answers with a clear error when it has none. Providers that work
     * without a key (OpenAI Compatible, Ollama) do not send the header, so the proxy adds its
     * key only when it has one and otherwise passes the request through.
     */
    public static Map<String, String> buildProxyHeaders(ProviderAdapter adapter,
                                                        ProviderType provider,
                                                        String apiKey,
                                                        String targetUrl,
                                                        String proxyToken,
                                                        boolean delegatedAuth,
                                                        boolean hasJsonBody) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.putAll(adapter.buildHeaders(delegatedAuth ? null : apiKey));
        if (!hasJsonBody) {
            headers.remove("Content-Type");
        }
        if (delegatedAuth && provider.requiresKey) {
            headers.put("X-Delegated-Auth", "1");
        }
        if (!isBlank(proxyToken)) {
            headers.put("X-Proxy-Token", proxyToken.trim());
        }
        headers.put("X-Provider-Id", provider.id);
        headers.put("X-Target-URL", targetUrl);
        return headers;
    }

    private static String buildProxyEndpoint(String proxyUrl) {
        return ProviderAdapter.normalizeBaseUrl(proxyUrl, "") + "/proxy";
    }

    private static String extractHost(String urlStr) {
        if (isBlank(urlStr)) {
            return null;
        }
        try {
            return RawHttpClient.normalizeHost(new URL(urlStr.trim()).getHost());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Whether a reply from this place must carry an end signal (finish reason, message_stop,
     * done) to count as complete. A base URL the user pointed elsewhere may be a compatible
     * server that sends none. The relay's URL does not matter, only the provider's.
     */
    static boolean expectsEndSignal(ProviderType provider, String baseUrl) {
        if (provider == ProviderType.OLLAMA || isBlank(baseUrl)) {
            return true;
        }
        String host = extractHost(baseUrl);
        return host != null && host.equalsIgnoreCase(extractHost(provider.defaultBaseUrl));
    }

    /** The body ended normally, but the reply is cut: a needed end signal never came. */
    static boolean endedWithoutSignal(boolean streamDone, boolean expectsEndSignal) {
        return !streamDone && expectsEndSignal;
    }

    /** The body was cut after the end signal: the whole reply had arrived. */
    static boolean droppedAfterEnd(int statusCode, Exception e, boolean streamDone) {
        return streamDone && statusCode >= 200 && statusCode < 300 && e instanceof EOFException;
    }

    static boolean isRetryableError(int statusCode, Exception e, String parsedStreamError) {
        return isRetryableError(statusCode, e, parsedStreamError, RawHttpClient.STAGE_CONNECTING);
    }

    /**
     * {@code stage} is where the attempt stopped (RawHttpClient.STAGE_*). A TLS read error
     * (SSLException) is retried only after the connection was made ("waiting" or "receiving")
     * and only when it is not a failed handshake, a failed host name check or a certificate
     * problem: those are never retried.
     */
    static boolean isRetryableError(int statusCode, Exception e, String parsedStreamError, int stage) {
        if (parsedStreamError != null) {
            // An error that arrived inside the reply: retry only when its number says the
            // server was busy or failing. No number (0 / -1) means retrying would not help.
            return statusCode == 429 || (statusCode >= 500 && statusCode < 600);
        }
        if (statusCode == 400 || statusCode == 401 || statusCode == 403 || statusCode == 404 || statusCode == 422) {
            return false;
        }
        if (statusCode == 429 || (statusCode >= 500 && statusCode < 600)) {
            return true;
        }
        if (statusCode <= 0 && e != null) {
            return !(e instanceof SSLException) || isTransientSslError((SSLException) e, stage);
        }
        // The reply had started (2xx) and then the connection dropped, e.g. Wi-Fi went away.
        if (statusCode >= 200 && statusCode < 300 && e != null) {
            return !(e instanceof SSLException) || isTransientSslError((SSLException) e, stage);
        }
        return false;
    }

    private static boolean isTransientSslError(SSLException e, int stage) {
        if (stage != RawHttpClient.STAGE_WAITING && stage != RawHttpClient.STAGE_RECEIVING) {
            return false;
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SSLHandshakeException
                    || t instanceof SSLPeerUnverifiedException
                    || t instanceof CertificateException) {
                return false;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return true;
    }

    /**
     * Text shown for a failed reply. {@code streamError} is the text of an error that came
     * inside the reply (HTTP 200), or null for an HTTP error / dropped connection.
     * 503 and 529 get a short "overloaded" text; other in-reply errors get "HTTP n: " in front.
     */
    static String buildFailureMessage(int statusCode, String errorBody, Exception e,
                                      String streamError, boolean viaProxy, boolean partial) {
        return buildFailureMessage(statusCode, errorBody, e, streamError, viaProxy, partial,
                RawHttpClient.STAGE_CONNECTING, -1);
    }

    static String buildFailureMessage(int statusCode, String errorBody, Exception e,
                                      String streamError, boolean viaProxy, boolean partial,
                                      int stage, int elapsedSec) {
        if (streamError != null) {
            String overloaded = overloadedMessage(statusCode, partial);
            if (overloaded != null) {
                return overloaded;
            }
            return statusCode > 0 ? ("HTTP " + statusCode + ": " + streamError) : streamError;
        }
        if (viaProxy) {
            String proxyMsg = ProxyMessages.explainProxyError(statusCode, errorBody);
            if (proxyMsg != null) {
                return proxyMsg;
            }
        }
        String overloaded = overloadedMessage(statusCode, partial);
        if (overloaded != null) {
            return overloaded;
        }
        return buildErrorMessage(statusCode, errorBody, e, viaProxy, stage, elapsedSec);
    }

    /** Text for "the AI is busy" (503 / 529), or null for any other number. */
    static String overloadedMessage(int statusCode, boolean partial) {
        if (statusCode != 503 && statusCode != 529) {
            return null;
        }
        if (partial) {
            return I18n.tr(
                    "The AI is overloaded and stopped partway (" + statusCode + "). "
                            + "Tap \"Continue\", or switch models.",
                    "AI が混み合っていて、返事が途中で止まりました（" + statusCode + "）。"
                            + "「続きから」を押すか、モデルを変えてください。");
        }
        return I18n.tr(
                "The AI is overloaded (" + statusCode + "). Wait a little, or switch models.",
                "AI が混み合っています（" + statusCode + "）。少し待つか、モデルを変えてください。");
    }

    private static String buildErrorMessage(int statusCode, String errorBody, Exception e,
                                            boolean viaProxy, int stage, int elapsedSec) {
        if (viaProxy) {
            String proxyMsg = ProxyMessages.explainProxyError(statusCode, errorBody);
            if (proxyMsg != null) {
                return proxyMsg;
            }
            if (statusCode <= 0 && stage == RawHttpClient.STAGE_CONNECTING) {
                return ProxyMessages.withUnreachableHint(
                        buildErrorMessage(statusCode, errorBody, e, stage, elapsedSec), e);
            }
        }
        String plain = buildErrorMessage(statusCode, errorBody, e, stage, elapsedSec);
        if (!viaProxy && statusCode <= 0 && stage == RawHttpClient.STAGE_CONNECTING) {
            return ProxyMessages.withRelayNeededHint(plain, e, Build.VERSION.SDK_INT);
        }
        return plain;
    }

    private static String buildErrorMessage(int statusCode, String errorBody, Exception e,
                                            int stage, int elapsedSec) {
        if (e != null && statusCode >= 200 && statusCode < 300) {
            return interruptedMessage(e, RawHttpClient.STAGE_RECEIVING, elapsedSec);
        }
        if (e != null && statusCode <= 0 && stage == RawHttpClient.STAGE_WAITING) {
            return interruptedMessage(e, RawHttpClient.STAGE_WAITING, elapsedSec);
        }
        if (statusCode > 0) {
            return ProviderAdapter.extractErrorMessage(statusCode, errorBody);
        }
        if (e != null && e.getMessage() != null && e.getMessage().length() > 0) {
            return e.getMessage();
        }
        if (e != null) {
            return e.getClass().getSimpleName();
        }
        return "Connection failed";
    }

    /**
     * Message for an attempt that was connected and then broke off or ran out of time.
     * {@code stage} is STAGE_WAITING (no reply head yet) or STAGE_RECEIVING (2xx arrived).
     * The end holds the exception's short name, the seconds since the attempt began (left out
     * when negative) and the original text, so a saved chat alone shows the cause.
     */
    public static String interruptedMessage(Exception e, int stage, int elapsedSec) {
        boolean timeout = isTimeout(e);
        boolean waiting = stage == RawHttpClient.STAGE_WAITING;
        String en;
        String ja;
        if (waiting) {
            en = timeout ? "No reply arrived in time."
                    : "The connection broke before the reply arrived.";
            ja = timeout ? "返事が届かないまま、時間切れになりました。"
                    : "返事が届く前に、通信が切れました。";
        } else {
            en = timeout ? "The rest of the reply did not arrive in time."
                    : "The connection broke while the reply was arriving.";
            ja = timeout ? "返事の続きが届かないまま、時間切れになりました。"
                    : "返事の途中で、通信が切れました。";
        }
        StringBuilder tail = new StringBuilder(" (").append(e.getClass().getSimpleName());
        if (elapsedSec >= 0) {
            tail.append(", ").append(elapsedSec).append(" s");
        }
        String original = e.getMessage();
        if (original != null && original.length() > 0) {
            tail.append(": ").append(original);
        }
        tail.append(')');
        return I18n.tr(en + tail, ja + tail);
    }

    private static boolean isTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private static boolean sleepWithCancel(long millis, RawHttpClient.CancelToken cancelToken) {
        long remaining = millis;
        while (remaining > 0) {
            if (cancelToken.isCancelled()) {
                return false;
            }
            long step = Math.min(100L, remaining);
            try {
                Thread.sleep(step);
            } catch (InterruptedException ignored) {
                return !cancelToken.isCancelled();
            }
            remaining -= step;
        }
        return !cancelToken.isCancelled();
    }

    /**
     * Title made on the device from the first message, without any request: the first
     * non-empty line, leading Markdown marks removed, cut at the end of the first sentence
     * and kept to about {@value #TITLE_LOCAL_MAX_CHARS} characters (at a word break for
     * spaced languages). Public for tests.
     */
    public static String buildLocalTitle(String firstUserText) {
        String line = null;
        if (firstUserText != null) {
            String[] lines = firstUserText.split("\\r?\\n|\\r");
            for (int i = 0; i < lines.length; i++) {
                String t = stripLeadingMarks(lines[i]);
                if (t.length() > 0) {
                    line = t;
                    break;
                }
            }
        }
        if (line == null) {
            return I18n.tr("New Chat", "新しい会話");
        }
        line = line.replace('\t', ' ');
        while (line.contains("  ")) {
            line = line.replace("  ", " ");
        }
        // End of the first sentence, unless that leaves too little to say anything.
        int end = -1;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\u3002' || c == '\uFF01' || c == '\uFF1F' || c == '\uFF0E') {
                end = i; // 。！？．
                break;
            }
            if ((c == '.' || c == '!' || c == '?') && (i + 1 == line.length() || line.charAt(i + 1) == ' ')) {
                end = i;
                break;
            }
        }
        if (end >= 4) {
            line = line.substring(0, end).trim();
        }
        if (line.codePointCount(0, line.length()) <= TITLE_LOCAL_MAX_CHARS) {
            return line;
        }
        int cut = line.offsetByCodePoints(0, TITLE_LOCAL_MAX_CHARS);
        int space = line.lastIndexOf(' ', cut);
        if (space >= cut / 2) {
            cut = space;
        }
        return line.substring(0, cut).trim() + "\u2026";
    }

    private static String stripLeadingMarks(String s) {
        String t = s.trim();
        int i = 0;
        while (i < t.length() && "#>*-+`\u3000 ".indexOf(t.charAt(i)) >= 0) {
            i++;
        }
        return t.substring(i).trim();
    }

    private static String cleanGeneratedTitle(String raw) {
        if (isBlank(raw)) {
            return "";
        }
        String s = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'"))) {
            if (s.length() >= 2) {
                s = s.substring(1, s.length() - 1).trim();
            }
        }
        if (s.startsWith("#")) {
            while (s.startsWith("#")) {
                s = s.substring(1);
            }
            s = s.trim();
        }
        if (s.length() > 40) {
            s = s.substring(0, 40).trim();
        }
        return s;
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        String trimmed = s.trim();
        if (trimmed.length() <= maxLen) {
            return trimmed;
        }
        return trimmed.substring(0, maxLen);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().length() == 0;
    }

    private void postModelsSuccess(final ModelsCallback callback, final List<ModelInfo> models) {
        if (callback == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onSuccess(models);
            }
        });
    }

    private void postModelsError(final ModelsCallback callback, final String message) {
        if (callback == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(message != null ? message : "Failed to fetch models");
            }
        });
    }

    private void postHealth(final HealthCallback callback, final boolean ok, final String detail) {
        if (callback == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onResult(ok, detail != null ? detail : "");
            }
        });
    }

    private void postTitle(final TitleCallback callback, final String title) {
        if (callback == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                callback.onTitle(title);
            }
        });
    }

    /** An HTTP error answer: not retried as a network failure and never given the "proxy unreachable" hint. */
    private static final class HttpStatusException extends IOException {
        final int statusCode;

        HttpStatusException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    private static final class RoutingConfig {
        final boolean useProxy;
        final String proxyUrl;
        final String proxyToken;
        final boolean delegatedAuth;

        RoutingConfig(boolean useProxy, String proxyUrl, String proxyToken, boolean delegatedAuth) {
            this.useProxy = useProxy;
            this.proxyUrl = proxyUrl;
            this.proxyToken = proxyToken;
            this.delegatedAuth = delegatedAuth;
        }
    }

    private static final class AttemptState {
        int stage = RawHttpClient.STAGE_CONNECTING;
        final long startNanos = System.nanoTime();
        boolean receivedAnyChunk = false;
        /** Reply text, not only thinking: the "Continue" button needs some text to go on from. */
        boolean receivedText = false;
        boolean streamDone = false;
        boolean failed = false;
        boolean cancelled = false;
        int statusCode = -1;
        String errorBody = "";
        String errorMessage = null;
        Exception exception = null;

        int elapsedSec() {
            return (int) ((System.nanoTime() - startNanos) / 1000000000L);
        }

        String errorType() {
            if (exception != null) {
                return exception.getClass().getSimpleName();
            }
            if (errorMessage != null) {
                return "in-reply error";
            }
            return "-";
        }
    }

    private static final class StreamAccumulator {
        private final Handler mainHandler;
        private final StreamCallback callback;
        private final Object lock = new Object();
        private final StringBuilder thinkingBuf = new StringBuilder();
        private final StringBuilder contentBuf = new StringBuilder();
        private boolean flushScheduled = false;
        private boolean finished = false;
        private volatile int errorHttpStatus = 0;
        private volatile boolean viaProxy = false;
        private volatile String errorStage = "-";
        private volatile String errorType = "-";
        private volatile int errorElapsedSec = -1;

        void setHttpStatus(int status) {
            errorHttpStatus = status;
        }

        void setFailureInfo(int stage, String type, int elapsedSec) {
            errorStage = RawHttpClient.stageName(stage);
            errorType = type != null ? type : "-";
            errorElapsedSec = elapsedSec;
        }

        void setViaProxy(boolean proxy) {
            viaProxy = proxy;
        }

        private final Runnable flushRunnable = new Runnable() {
            @Override
            public void run() {
                flushPending();
            }
        };

        StreamAccumulator(Handler mainHandler, StreamCallback callback) {
            this.mainHandler = mainHandler;
            this.callback = callback;
        }

        void dispatchStatus(final int status, final int attempt, final int maxRetries, final int httpStatus) {
            synchronized (lock) {
                if (finished) {
                    return;
                }
            }
            if (callback == null) {
                return;
            }
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    synchronized (lock) {
                        if (finished) {
                            return;
                        }
                    }
                    callback.onStatus(status, attempt, maxRetries, httpStatus);
                }
            });
        }

        void appendThinking(String delta) {
            if (delta == null || delta.length() == 0) {
                return;
            }
            synchronized (lock) {
                if (finished) {
                    return;
                }
                thinkingBuf.append(delta);
                scheduleFlushLocked();
            }
        }

        void appendContent(String delta) {
            if (delta == null || delta.length() == 0) {
                return;
            }
            synchronized (lock) {
                if (finished) {
                    return;
                }
                contentBuf.append(delta);
                scheduleFlushLocked();
            }
        }

        private void scheduleFlushLocked() {
            if (!flushScheduled) {
                flushScheduled = true;
                mainHandler.postDelayed(flushRunnable, UI_THROTTLE_MS);
            }
        }

        private void flushPending() {
            String thinking;
            String content;
            synchronized (lock) {
                flushScheduled = false;
                if (finished) {
                    thinkingBuf.setLength(0);
                    contentBuf.setLength(0);
                    return;
                }
                thinking = thinkingBuf.length() > 0 ? thinkingBuf.toString() : null;
                content = contentBuf.length() > 0 ? contentBuf.toString() : null;
                thinkingBuf.setLength(0);
                contentBuf.setLength(0);
            }
            if (callback != null) {
                if (thinking != null) {
                    callback.onThinkingDelta(thinking);
                }
                if (content != null) {
                    callback.onContentDelta(content);
                }
            }
        }

        void finishSuccess() {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    String thinking;
                    String content;
                    synchronized (lock) {
                        if (finished) {
                            return;
                        }
                        finished = true;
                        flushScheduled = false;
                        mainHandler.removeCallbacks(flushRunnable);
                        thinking = thinkingBuf.length() > 0 ? thinkingBuf.toString() : null;
                        content = contentBuf.length() > 0 ? contentBuf.toString() : null;
                        thinkingBuf.setLength(0);
                        contentBuf.setLength(0);
                    }
                    if (callback != null) {
                        if (thinking != null) {
                            callback.onThinkingDelta(thinking);
                        }
                        if (content != null) {
                            callback.onContentDelta(content);
                        }
                        callback.onComplete();
                    }
                }
            });
        }

        void finishError(final String message, final boolean partialPreserved) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    String thinking;
                    String content;
                    synchronized (lock) {
                        if (finished) {
                            return;
                        }
                        finished = true;
                        flushScheduled = false;
                        mainHandler.removeCallbacks(flushRunnable);
                        thinking = thinkingBuf.length() > 0 ? thinkingBuf.toString() : null;
                        content = contentBuf.length() > 0 ? contentBuf.toString() : null;
                        thinkingBuf.setLength(0);
                        contentBuf.setLength(0);
                    }
                    if (callback != null) {
                        if (thinking != null) {
                            callback.onThinkingDelta(thinking);
                        }
                        if (content != null) {
                            callback.onContentDelta(content);
                        }
                        callback.onErrorDetails(errorHttpStatus, viaProxy, errorStage, errorType, errorElapsedSec);
                        callback.onError(message != null ? message : "Request failed", partialPreserved);
                    }
                }
            });
        }
    }
}

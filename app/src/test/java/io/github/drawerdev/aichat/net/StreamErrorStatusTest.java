package io.github.drawerdev.aichat.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.util.I18n;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.SocketException;

import javax.net.ssl.SSLException;

/** Errors that arrive inside a reply (HTTP 200): their number, and what the dispatcher does with it. */
public class StreamErrorStatusTest {

    @Before
    public void english() {
        I18n.setLanguageMode(I18n.LANG_EN);
    }

    @After
    public void reset() {
        I18n.setLanguageMode(I18n.LANG_AUTO);
    }

    private static int status(String json) throws Exception {
        return ProviderAdapter.extractErrorStatus(new JSONObject(json));
    }

    @Test
    public void geminiCodeAndStatus() throws Exception {
        assertEquals(503, status("{\"error\":{\"code\":503,\"status\":\"UNAVAILABLE\",\"message\":\"x\"}}"));
        assertEquals(503, status("{\"error\":{\"status\":\"UNAVAILABLE\",\"message\":\"x\"}}"));
        assertEquals(429, status("{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}"));
        assertEquals(500, status("{\"error\":{\"status\":\"INTERNAL\"}}"));
        assertEquals(504, status("{\"error\":{\"status\":\"DEADLINE_EXCEEDED\"}}"));
    }

    @Test
    public void codeAsNumberOrNumericString() throws Exception {
        assertEquals(502, status("{\"error\":{\"code\":502,\"message\":\"Provider returned error\"}}"));
        assertEquals(502, status("{\"error\":{\"code\":\"502\"}}"));
        assertEquals(0, status("{\"error\":{\"code\":200}}"));
        assertEquals(0, status("{\"error\":{\"code\":600}}"));
    }

    @Test
    public void claudeAndOpenAiTypes() throws Exception {
        assertEquals(529, status("{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"x\"}}"));
        assertEquals(429, status("{\"error\":{\"type\":\"rate_limit_error\"}}"));
        assertEquals(429, status("{\"error\":{\"code\":\"rate_limit_exceeded\"}}"));
        assertEquals(500, status("{\"error\":{\"type\":\"api_error\"}}"));
        assertEquals(500, status("{\"error\":{\"type\":\"server_error\"}}"));
    }

    @Test
    public void insufficientQuotaIsZero() throws Exception {
        assertEquals(0, status("{\"error\":{\"type\":\"insufficient_quota\",\"code\":\"insufficient_quota\"}}"));
        assertEquals(0, status("{\"error\":{\"code\":429,\"type\":\"insufficient_quota\"}}"));
        assertEquals(0, status("{\"error\":{\"code\":429,\"status\":\"RESOURCE_EXHAUSTED\",\"type\":\"insufficient_quota\"}}"));
    }

    @Test
    public void unknownShapesAreZero() throws Exception {
        assertEquals(0, status("{\"error\":\"something broke\"}"));
        assertEquals(0, status("{\"message\":\"no error object\"}"));
        assertEquals(0, status("{\"error\":{\"message\":\"no hints\"}}"));
        assertEquals(0, status("{\"candidates\":[]}"));
        assertEquals(0, ProviderAdapter.extractErrorStatus(null));
    }

    private static void assertError(ProviderAdapter.ParseResult r, int status, String message) {
        assertNotNull(r);
        assertEquals(message, r.errorMessage);
        assertEquals(status, r.errorStatus);
    }

    @Test
    public void adaptersReturnNumberAndText() {
        String gemini = "{\"error\":{\"code\":503,\"status\":\"UNAVAILABLE\","
                + "\"message\":\"This model is currently experiencing high demand\"}}";
        assertError(new GeminiAdapter().parseStreamEvent(null, gemini), 503,
                "This model is currently experiencing high demand");

        String openAi = "{\"error\":{\"message\":\"Rate limit\",\"type\":\"rate_limit_exceeded\"}}";
        assertError(new OpenAiAdapter(ProviderType.OPENAI).parseStreamEvent(null, openAi), 429, "Rate limit");

        String openRouter = "{\"error\":{\"code\":502,\"message\":\"Provider returned error\"}}";
        assertError(new OpenAiAdapter(ProviderType.OPENROUTER).parseStreamEvent(null, openRouter), 502,
                "Provider returned error");

        String claude = "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}";
        assertError(new ClaudeAdapter().parseStreamEvent("error", claude), 529, "Overloaded");

        String ollama = "{\"error\":{\"message\":\"model failed\",\"type\":\"server_error\"}}";
        assertError(new OllamaAdapter().parseStreamEvent(null, ollama), 500, "model failed");
    }

    @Test
    public void adapterErrorWithoutNumberKeepsText() {
        ProviderAdapter.ParseResult r = new GeminiAdapter().parseStreamEvent(null, "{\"error\":{\"message\":\"odd\"}}");
        assertError(r, 0, "odd");
        assertEquals(0, ProviderAdapter.ParseResult.error("x").errorStatus);
    }

    @Test
    public void retryDecisionForErrorsInsideTheReply() {
        assertTrue(LlmDispatcher.isRetryableError(503, null, "busy"));
        assertTrue(LlmDispatcher.isRetryableError(429, null, "limit"));
        assertTrue(LlmDispatcher.isRetryableError(529, null, "overloaded"));
        assertTrue(LlmDispatcher.isRetryableError(500, null, "x"));
        assertFalse(LlmDispatcher.isRetryableError(-1, null, "x"));
        assertFalse(LlmDispatcher.isRetryableError(0, null, "x"));
        assertFalse(LlmDispatcher.isRetryableError(400, null, "x"));
        assertFalse(LlmDispatcher.isRetryableError(401, null, "x"));
    }

    @Test
    public void retryDecisionForHttpAndNetworkIsUnchanged() {
        assertTrue(LlmDispatcher.isRetryableError(503, null, null));
        assertTrue(LlmDispatcher.isRetryableError(429, null, null));
        assertFalse(LlmDispatcher.isRetryableError(400, null, null));
        assertFalse(LlmDispatcher.isRetryableError(401, null, null));
        assertFalse(LlmDispatcher.isRetryableError(403, null, null));
        assertFalse(LlmDispatcher.isRetryableError(404, null, null));
        assertFalse(LlmDispatcher.isRetryableError(422, null, null));
        assertTrue(LlmDispatcher.isRetryableError(-1, new IOException("reset"), null));
        assertTrue(LlmDispatcher.isRetryableError(0, new SocketException("x"), null));
        assertFalse(LlmDispatcher.isRetryableError(-1, new SSLException("x"), null));
        assertTrue(LlmDispatcher.isRetryableError(200, new IOException("dropped"), null));
        assertFalse(LlmDispatcher.isRetryableError(200, new SSLException("x"), null));
        assertFalse(LlmDispatcher.isRetryableError(-1, null, null));
    }

    @Test
    public void overloadedTextsEnglish() {
        assertEquals("The AI is overloaded (503). Wait a little, or switch models.",
                LlmDispatcher.overloadedMessage(503, false));
        assertEquals("The AI is overloaded and stopped partway (529). Tap \"Continue\", or switch models.",
                LlmDispatcher.overloadedMessage(529, true));
        assertNull(LlmDispatcher.overloadedMessage(500, false));
        assertNull(LlmDispatcher.overloadedMessage(-1, true));
    }

    @Test
    public void overloadedTextsJapanese() {
        I18n.setLanguageMode(I18n.LANG_JA);
        assertEquals("AI が混み合っています（503）。少し待つか、モデルを変えてください。",
                LlmDispatcher.overloadedMessage(503, false));
        assertEquals("AI が混み合っていて、返事が途中で止まりました（503）。「続きから」を押すか、モデルを変えてください。",
                LlmDispatcher.overloadedMessage(503, true));
    }

    @Test
    public void failureMessages() {
        // In-reply 503: short text, with or without text already received.
        assertEquals("The AI is overloaded (503). Wait a little, or switch models.",
                LlmDispatcher.buildFailureMessage(503, "", null, "high demand", false, false));
        assertTrue(LlmDispatcher.buildFailureMessage(503, "", null, "high demand", false, true)
                .startsWith("The AI is overloaded and stopped partway (503)."));
        // Other in-reply numbers get "HTTP n: " in front; no number, no prefix.
        assertEquals("HTTP 429: slow down",
                LlmDispatcher.buildFailureMessage(429, "", null, "slow down", false, true));
        assertEquals("odd",
                LlmDispatcher.buildFailureMessage(-1, "", null, "odd", false, false));
        // HTTP 503 error answer gets the same short text.
        assertEquals("The AI is overloaded (503). Wait a little, or switch models.",
                LlmDispatcher.buildFailureMessage(503, "{\"error\":{\"message\":\"x\"}}", null, null, false, false));
        // HTTP errors that are not 503/529 keep the old text.
        assertEquals("HTTP 401: bad key",
                LlmDispatcher.buildFailureMessage(401, "{\"error\":{\"message\":\"bad key\"}}", null, null, false, false));
        // The proxy's own explanation wins over the short text.
        String proxyBody = "{\"code\":\"delegated_key_missing\",\"provider\":\"gemini\",\"env\":\"GEMINI_API_KEY\"}";
        String viaProxy = LlmDispatcher.buildFailureMessage(503, proxyBody, null, null, true, false);
        assertTrue(viaProxy, viaProxy.contains("GEMINI_API_KEY"));
    }

    private static final int C = RawHttpClient.STAGE_CONNECTING;
    private static final int W = RawHttpClient.STAGE_WAITING;
    private static final int R = RawHttpClient.STAGE_RECEIVING;

    @Test
    public void sslReadErrorIsRetriedOnlyAfterConnecting() {
        assertFalse(LlmDispatcher.isRetryableError(-1, new SSLException("x"), null, C));
        assertTrue(LlmDispatcher.isRetryableError(-1, new SSLException("x"), null, W));
        assertTrue(LlmDispatcher.isRetryableError(200, new SSLException("x"), null, R));
    }

    @Test
    public void sslCertificateAndHandshakeProblemsAreNeverRetried() {
        Exception[] never = new Exception[] {
                new javax.net.ssl.SSLHandshakeException("x"),
                new javax.net.ssl.SSLPeerUnverifiedException("x"),
                new SSLException("x", new java.security.cert.CertificateException("bad")),
        };
        for (Exception e : never) {
            assertFalse(LlmDispatcher.isRetryableError(-1, e, null, C));
            assertFalse(LlmDispatcher.isRetryableError(-1, e, null, W));
            assertFalse(LlmDispatcher.isRetryableError(200, e, null, R));
        }
    }

    @Test
    public void statusNumbersDoNotDependOnStage() {
        int[] stages = new int[] {C, W, R};
        for (int st : stages) {
            assertFalse(LlmDispatcher.isRetryableError(401, null, null, st));
            assertFalse(LlmDispatcher.isRetryableError(400, null, null, st));
            assertTrue(LlmDispatcher.isRetryableError(503, null, null, st));
            assertTrue(LlmDispatcher.isRetryableError(-1, new IOException("reset"), null, st));
        }
    }

    @Test
    public void interruptedTextByStageAndKind() {
        Exception timeout = new java.net.SocketTimeoutException("Read timed out");
        Exception broke = new SSLException("I/O error during system call, Resource temporarily unavailable");
        assertEquals("No reply arrived in time. (SocketTimeoutException, 5 s: Read timed out)",
                LlmDispatcher.buildFailureMessage(-1, "", timeout, null, false, false, W, 5));
        assertEquals("The connection broke before the reply arrived. (SSLException, 9 s: I/O error during"
                + " system call, Resource temporarily unavailable)",
                LlmDispatcher.buildFailureMessage(-1, "", broke, null, false, false, W, 9));
        assertEquals("The rest of the reply did not arrive in time. (SocketTimeoutException, 5 s: Read timed out)",
                LlmDispatcher.buildFailureMessage(200, "", timeout, null, false, false, R, 5));
        assertEquals("The connection broke while the reply was arriving. (SSLException, 1 s: I/O error during"
                + " system call, Resource temporarily unavailable)",
                LlmDispatcher.buildFailureMessage(200, "", broke, null, false, false, R, 1));
        // timeout found through the cause chain; no original text
        String chained = LlmDispatcher.buildFailureMessage(-1, "", new IOException(timeout), null,
                false, false, W, 3);
        assertTrue(chained.startsWith("No reply arrived in time."));
        I18n.setLanguageMode(I18n.LANG_JA);
        assertEquals("返事が届く前に、通信が切れました。 (SSLException, 2 s)",
                LlmDispatcher.buildFailureMessage(-1, "", new SSLException(""), null, false, false, W, 2));
        assertEquals("返事の続きが届かないまま、時間切れになりました。 (SocketTimeoutException, 4 s)",
                LlmDispatcher.buildFailureMessage(200, "", new java.net.SocketTimeoutException(), null,
                        false, false, R, 4));
        assertFalse(LlmDispatcher.buildFailureMessage(200, "", timeout, null, false, false, R, 4)
                .contains("Wi-Fi"));
    }

    @Test
    public void proxyHintOnlyWhileConnecting() {
        Exception e = new java.net.ConnectException("refused");
        assertTrue(LlmDispatcher.buildFailureMessage(-1, "", e, null, true, false, C, 1)
                .contains("companion-proxy"));
        assertFalse(LlmDispatcher.buildFailureMessage(-1, "", new java.net.SocketTimeoutException("t"),
                null, true, false, W, 1).contains("companion-proxy"));
    }
}

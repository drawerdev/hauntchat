package io.github.drawerdev.aichat;

import io.github.drawerdev.aichat.markdown.NativeMarkdownRenderer;
import io.github.drawerdev.aichat.model.ChatMessage;
import io.github.drawerdev.aichat.model.ModelInfo;
import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.net.GeminiAdapter;
import io.github.drawerdev.aichat.net.LlmDispatcher;
import io.github.drawerdev.aichat.net.ProviderAdapter;
import io.github.drawerdev.aichat.net.RawHttpClient;
import io.github.drawerdev.aichat.security.SecurePrefManager;
import io.github.drawerdev.aichat.ui.ProviderLabels;
import io.github.drawerdev.aichat.util.ErrorReport;
import io.github.drawerdev.aichat.util.I18n;

import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class CoreUnitTest {

    @Test
    public void testNonLocalCleartextHttpBlocked() {
        RawHttpClient client = new RawHttpClient(null);
        try {
            client.executeJsonRequest("GET", "http://api.openai.com/v1/models",
                    Collections.<String, String>emptyMap(), null);
            Assert.fail("Expected non-local cleartext HTTP to be rejected");
        } catch (IOException expected) {
            Assert.assertTrue(expected.getMessage() != null && expected.getMessage().length() > 0);
        }
    }

    @Test
    public void testChunkedSseWithSplitUtf8MultibyteAndEvents() throws Exception {
        final ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        final int port = server.getLocalPort();

        Thread serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                Socket clientSock = null;
                try {
                    clientSock = server.accept();
                    InputStream in = clientSock.getInputStream();
                    byte[] reqBuf = new byte[1024];
                    in.read(reqBuf);

                    OutputStream out = clientSock.getOutputStream();
                    String headers = "HTTP/1.1 200 OK\r\n"
                            + "Content-Type: text/event-stream; charset=utf-8\r\n"
                            + "Transfer-Encoding: chunked\r\n"
                            + "Connection: close\r\n\r\n";
                    out.write(headers.getBytes("UTF-8"));
                    out.flush();

                    // Mix keepalive comment, CRLF, event: line, and split UTF-8 multi-byte chars across chunks
                    String ssePayload = ": keepalive\r\n"
                            + "event: content_block_delta\r\n"
                            + "data: {\"text\":\"こんにちは世界🚀\"}\r\n\r\n"
                            + "data: [DONE]\n\n";
                    byte[] payloadBytes = ssePayload.getBytes("UTF-8");

                    // Intentionally split right inside the multi-byte UTF-8 sequence
                    int split1 = 42;
                    int split2 = 50;
                    writeChunk(out, payloadBytes, 0, split1);
                    Thread.sleep(20);
                    writeChunk(out, payloadBytes, split1, split2 - split1);
                    Thread.sleep(20);
                    writeChunk(out, payloadBytes, split2, payloadBytes.length - split2);
                    out.write("0\r\n\r\n".getBytes("UTF-8"));
                    out.flush();
                } catch (Exception ignored) {
                } finally {
                    try {
                        if (clientSock != null) {
                            clientSock.close();
                        }
                    } catch (IOException ignored) {
                    }
                    try {
                        server.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        });
        serverThread.start();

        RawHttpClient client = new RawHttpClient(null);
        final List<String> events = new ArrayList<String>();
        final List<String> dataList = new ArrayList<String>();
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean completed = new AtomicBoolean(false);

        client.executeSseRequest(
                "POST",
                "http://127.0.0.1:" + port + "/v1/chat",
                Collections.<String, String>emptyMap(),
                "{\"hello\":true}",
                new RawHttpClient.SseListener() {
                    @Override
                    public void onStage(int stage) {}

                    @Override
                    public void onEvent(String event, String data) {
                        events.add(event);
                        dataList.add(data);
                    }

                    @Override
                    public void onComplete() {
                        completed.set(true);
                        latch.countDown();
                    }

                    @Override
                    public void onError(int statusCode, String body, Exception e) {
                        latch.countDown();
                    }
                },
                new RawHttpClient.CancelToken());

        Assert.assertTrue("SSE stream should complete", latch.await(5, TimeUnit.SECONDS));
        Assert.assertTrue(completed.get());
        Assert.assertEquals(2, dataList.size());
        Assert.assertEquals("content_block_delta", events.get(0));
        Assert.assertEquals("{\"text\":\"こんにちは世界🚀\"}", dataList.get(0));
        Assert.assertEquals("[DONE]", dataList.get(1));
    }

    @Test
    public void testHttpErrorResponsePreservesBodyAndStatus() throws Exception {
        final ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        final int port = server.getLocalPort();

        Thread serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                Socket sock = null;
                try {
                    sock = server.accept();
                    // Read the whole request (headers and body arrive in separate writes): closing
                    // with unread data resets the connection, and the client may lose the reply.
                    InputStream in = sock.getInputStream();
                    StringBuilder request = new StringBuilder();
                    int c;
                    while (request.indexOf("\r\n\r\n{}") < 0 && (c = in.read()) != -1) {
                        request.append((char) c);
                    }
                    String jsonErr = "{\"error\":{\"message\":\"Invalid API key\"}}";
                    byte[] body = jsonErr.getBytes("UTF-8");
                    String resp = "HTTP/1.1 401 Unauthorized\r\n"
                            + "Content-Type: application/json\r\n"
                            + "Content-Length: " + body.length + "\r\n"
                            + "Connection: close\r\n\r\n";
                    OutputStream out = sock.getOutputStream();
                    out.write(resp.getBytes("UTF-8"));
                    out.write(body);
                    out.flush();
                } catch (Exception ignored) {
                } finally {
                    try {
                        if (sock != null) sock.close();
                    } catch (IOException ignored) {
                    }
                    try {
                        server.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        });
        serverThread.start();

        RawHttpClient client = new RawHttpClient(null);
        final AtomicInteger statusOut = new AtomicInteger(0);
        final String[] bodyOut = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);

        client.executeSseRequest(
                "POST",
                "http://127.0.0.1:" + port + "/v1/chat",
                Collections.<String, String>emptyMap(),
                "{}",
                new RawHttpClient.SseListener() {
                    @Override
                    public void onStage(int stage) {}

                    @Override
                    public void onEvent(String event, String data) {}

                    @Override
                    public void onComplete() {
                        latch.countDown();
                    }

                    @Override
                    public void onError(int statusCode, String body, Exception e) {
                        statusOut.set(statusCode);
                        bodyOut[0] = body;
                        latch.countDown();
                    }
                },
                new RawHttpClient.CancelToken());

        Assert.assertTrue(latch.await(5, TimeUnit.SECONDS));
        Assert.assertEquals(401, statusOut.get());
        Assert.assertTrue(bodyOut[0] != null && bodyOut[0].contains("Invalid API key"));
    }

    @Test
    public void testMarkdownPlainTextForTts() {
        String md = "# タイトル\n\nこれは**重要**な`コード`と[リンク](https://example.com)です。\n"
                + "```java\nSystem.out.println(\"hi\");\n```\n"
                + "> 引用テスト";
        try {
            I18n.setLanguageMode(I18n.LANG_JA);
            String ttsJa = NativeMarkdownRenderer.toPlainTextForTts(md);
            Assert.assertFalse(ttsJa.contains("**"));
            Assert.assertFalse(ttsJa.contains("```"));
            Assert.assertFalse(ttsJa.contains("https://example.com"));
            Assert.assertTrue(ttsJa.contains("コード省略"));
            Assert.assertTrue(ttsJa.contains("重要"));
            Assert.assertTrue(ttsJa.contains("リンク"));
            Assert.assertTrue(ttsJa.contains("引用テスト"));

            I18n.setLanguageMode(I18n.LANG_EN);
            String ttsEn = NativeMarkdownRenderer.toPlainTextForTts(md);
            Assert.assertTrue(ttsEn.contains("Code omitted"));
            Assert.assertFalse(ttsEn.contains("コード省略"));
        } finally {
            I18n.setLanguageMode(I18n.LANG_AUTO);
        }
    }

    @Test
    public void testEmptyGzipErrorPreservesStatusCode() throws Exception {
        final ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        final int port = server.getLocalPort();

        Thread serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                Socket sock = null;
                try {
                    sock = server.accept();
                    sock.getInputStream().read(new byte[512]);
                    String resp = "HTTP/1.1 429 Too Many Requests\r\n"
                            + "Content-Encoding: gzip\r\n"
                            + "Content-Length: 0\r\n"
                            + "Connection: close\r\n\r\n";
                    OutputStream out = sock.getOutputStream();
                    out.write(resp.getBytes("UTF-8"));
                    out.flush();
                } catch (Exception ignored) {
                } finally {
                    try {
                        if (sock != null) sock.close();
                    } catch (IOException ignored) {
                    }
                    try {
                        server.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        });
        serverThread.start();

        RawHttpClient client = new RawHttpClient(null);
        RawHttpClient.HttpResponse response = client.executeJsonRequest(
                "GET",
                "http://127.0.0.1:" + port + "/v1/models",
                Collections.<String, String>emptyMap(),
                null);
        Assert.assertEquals(429, response.statusCode);
        Assert.assertEquals("", response.body);
    }

    @Test
    public void testBuiltInModelsAndProviderTypes() {
        for (ProviderType pt : ProviderType.values()) {
            Assert.assertEquals(pt, ProviderType.fromId(pt.id));
            List<ModelInfo> models = LlmDispatcher.getBuiltInModels(pt);
            Assert.assertNotNull(models);
            Assert.assertTrue("Built-in models should be empty for " + pt.id, models.isEmpty());
        }
    }

    @Test
    public void testSavedModelsJsonRoundTrip() {
        List<ModelInfo> input = new ArrayList<ModelInfo>();
        input.add(new ModelInfo("gemini-2.5-pro", "Gemini 2.5 Pro", ProviderType.GEMINI.id, true, true));
        input.add(new ModelInfo("gpt-4o-mini", "GPT-4o Mini", ProviderType.GEMINI.id, true, false));
        input.add(new ModelInfo("llama3.2", "Llama 3.2", ProviderType.GEMINI.id, false, false));

        String json = SecurePrefManager.serializeModelsJson(input);
        Assert.assertNotNull(json);

        List<ModelInfo> restored = SecurePrefManager.deserializeModelsJson(ProviderType.GEMINI.id, json);
        Assert.assertEquals(3, restored.size());

        Assert.assertEquals("gemini-2.5-pro", restored.get(0).id);
        Assert.assertEquals("Gemini 2.5 Pro", restored.get(0).displayName);
        Assert.assertEquals(ProviderType.GEMINI.id, restored.get(0).providerId);
        Assert.assertTrue(restored.get(0).supportsVision);
        Assert.assertTrue(restored.get(0).supportsThinking);

        Assert.assertEquals("gpt-4o-mini", restored.get(1).id);
        Assert.assertEquals("GPT-4o Mini", restored.get(1).displayName);
        Assert.assertTrue(restored.get(1).supportsVision);
        Assert.assertFalse(restored.get(1).supportsThinking);

        Assert.assertEquals("llama3.2", restored.get(2).id);
        Assert.assertEquals("Llama 3.2", restored.get(2).displayName);
        Assert.assertFalse(restored.get(2).supportsVision);
        Assert.assertFalse(restored.get(2).supportsThinking);
    }

    @Test
    public void testI18nLanguageSwitching() {
        Locale origLocale = Locale.getDefault();
        try {
            I18n.setLanguageMode(I18n.LANG_EN);
            Assert.assertEquals(I18n.LANG_EN, I18n.getLanguageMode());
            Assert.assertFalse(I18n.isJapanese());
            Assert.assertEquals("Hello", I18n.tr("Hello", "こんにちは"));
            Assert.assertEquals(Locale.US, I18n.getSpeechLocale());

            I18n.setLanguageMode(I18n.LANG_JA);
            Assert.assertEquals(I18n.LANG_JA, I18n.getLanguageMode());
            Assert.assertTrue(I18n.isJapanese());
            Assert.assertEquals("こんにちは", I18n.tr("Hello", "こんにちは"));
            Assert.assertEquals(Locale.JAPAN, I18n.getSpeechLocale());

            I18n.setLanguageMode(I18n.LANG_AUTO);
            Assert.assertEquals(I18n.LANG_AUTO, I18n.getLanguageMode());
            Locale.setDefault(Locale.JAPAN);
            Assert.assertTrue(I18n.isJapanese());
            Locale.setDefault(Locale.US);
            Assert.assertFalse(I18n.isJapanese());
        } finally {
            Locale.setDefault(origLocale);
            I18n.setLanguageMode(I18n.LANG_AUTO);
        }
    }

    @Test
    public void testStreamCallbackOnStatus() {
        Assert.assertEquals(1, LlmDispatcher.STATUS_CONNECTING);
        Assert.assertEquals(2, LlmDispatcher.STATUS_RETRYING);
        final List<String> statuses = new ArrayList<String>();
        LlmDispatcher.StreamCallback cb = new LlmDispatcher.StreamCallback() {
            @Override
            public void onStatus(int status, int attempt, int maxRetries, int httpStatus) {
                statuses.add(status + ":" + attempt + "/" + maxRetries + ":" + httpStatus);
            }

            @Override
            public void onThinkingDelta(String delta) {}

            @Override
            public void onContentDelta(String delta) {}

            @Override
            public void onComplete() {}

            @Override
            public void onError(String message, boolean partialPreserved) {}

            @Override
            public void onErrorDetails(int httpStatus, boolean viaProxy, String stage,
                                       String errorType, int elapsedSec) {}
        };
        cb.onStatus(LlmDispatcher.STATUS_CONNECTING, 0, 2, 0);
        cb.onStatus(LlmDispatcher.STATUS_RETRYING, 1, 2, 503);
        Assert.assertEquals(2, statuses.size());
        Assert.assertEquals("1:0/2:0", statuses.get(0));
        Assert.assertEquals("2:1/2:503", statuses.get(1));
    }

    @Test
    public void testNormalizeChatFontSizeSp() {
        Assert.assertEquals(SecurePrefManager.DEFAULT_CHAT_FONT_SIZE_SP, SecurePrefManager.normalizeChatFontSizeSp(0));
        Assert.assertEquals(SecurePrefManager.DEFAULT_CHAT_FONT_SIZE_SP, SecurePrefManager.normalizeChatFontSizeSp(8));
        Assert.assertEquals(13, SecurePrefManager.normalizeChatFontSizeSp(13));
        Assert.assertEquals(15, SecurePrefManager.normalizeChatFontSizeSp(15));
        Assert.assertEquals(18, SecurePrefManager.normalizeChatFontSizeSp(18));
        Assert.assertEquals(21, SecurePrefManager.normalizeChatFontSizeSp(21));
        Assert.assertEquals(26, SecurePrefManager.normalizeChatFontSizeSp(40));
    }

    // ---- Model handling: Claude thinking / max_tokens / capabilities, Gemini default, OpenAI names ----

    private static JSONObject claudeBody(String modelId, boolean stream) throws Exception {
        List<ChatMessage> history = new ArrayList<ChatMessage>();
        history.add(new ChatMessage(1L, ChatMessage.ROLE_USER, "hello", modelId, 0L));
        String body = ProviderAdapter.forProvider(ProviderType.ANTHROPIC)
                .buildChatBody(history, "sys", modelId, stream);
        return new JSONObject(body);
    }

    private static void assertAdaptive(String modelId) throws Exception {
        JSONObject body = claudeBody(modelId, true);
        JSONObject thinking = body.optJSONObject("thinking");
        Assert.assertNotNull("thinking missing for " + modelId, thinking);
        Assert.assertEquals(modelId, "adaptive", thinking.getString("type"));
        Assert.assertEquals(modelId, "summarized", thinking.getString("display"));
        Assert.assertFalse("budget_tokens must not be sent to " + modelId, thinking.has("budget_tokens"));
        Assert.assertEquals(modelId, 32000, body.getInt("max_tokens"));
    }

    private static void assertBudget(String modelId) throws Exception {
        JSONObject body = claudeBody(modelId, true);
        JSONObject thinking = body.optJSONObject("thinking");
        Assert.assertNotNull("thinking missing for " + modelId, thinking);
        Assert.assertEquals(modelId, "enabled", thinking.getString("type"));
        int budget = thinking.getInt("budget_tokens");
        Assert.assertTrue(modelId, budget >= 1024 && budget < body.getInt("max_tokens"));
        Assert.assertFalse(modelId, thinking.has("display"));
    }

    @Test
    public void testClaudeAdaptiveThinkingForCurrentModels() throws Exception {
        String[] adaptive = {
                "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5",
                "claude-opus-5", "claude-sonnet-5",
                "claude-fable-5", "claude-fable-5-1", "claude-fable-5-2", "claude-mythos-5-2",
                "claude-opus-4-8", "claude-opus-4-7", "claude-opus-4-6", "claude-sonnet-4-6",
                // unknown future names lean towards the current API
                "claude-opus-6", "claude-newmodel",
        };
        for (String id : adaptive) {
            assertAdaptive(id);
        }
    }

    @Test
    public void testClaudeBudgetThinkingOnlyForLegacyModels() throws Exception {
        String[] budget = {
                "claude-haiku-4-5", "claude-haiku-4-5-20251001",
                "claude-sonnet-4-5-20250929", "claude-opus-4-5-20251101",
                "claude-opus-4-1-20250805", "claude-sonnet-4-20250514", "claude-opus-4-20250514",
                "claude-3-7-sonnet-20250219", "claude-3-7-sonnet-latest",
        };
        for (String id : budget) {
            assertBudget(id);
        }
        Assert.assertEquals(32000, claudeBody("claude-haiku-4-5", true).getInt("max_tokens"));
    }

    @Test
    public void testClaudeNoThinkingAndLowerCapForClaude3() throws Exception {
        JSONObject haiku3 = claudeBody("claude-3-haiku-20240307", true);
        Assert.assertFalse(haiku3.has("thinking"));
        Assert.assertEquals(4096, haiku3.getInt("max_tokens"));
        JSONObject haiku35 = claudeBody("claude-3-5-haiku-20241022", true);
        Assert.assertFalse(haiku35.has("thinking"));
        Assert.assertEquals(8192, haiku35.getInt("max_tokens"));
    }

    @Test
    public void testClaudeNonStreamUsesSmallerCap() throws Exception {
        JSONObject body = claudeBody("claude-opus-5-5", false);
        Assert.assertEquals(16000, body.getInt("max_tokens"));
        Assert.assertFalse(body.getBoolean("stream"));
        Assert.assertEquals("sys", body.getString("system"));
    }

    @Test
    public void testClaudeEmptyThinkingDeltaIsHarmless() {
        ProviderAdapter adapter = ProviderAdapter.forProvider(ProviderType.ANTHROPIC);
        // display "omitted" streams a thinking_delta with an empty string, then a signature_delta.
        ProviderAdapter.ParseResult empty = adapter.parseStreamEvent("content_block_delta",
                "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"\"}}");
        Assert.assertNull(empty.errorMessage);
        Assert.assertFalse(empty.done);
        Assert.assertTrue(empty.thinkingDelta == null || empty.thinkingDelta.length() == 0);
        Assert.assertNull(empty.textDelta);
        ProviderAdapter.ParseResult sig = adapter.parseStreamEvent("content_block_delta",
                "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"signature_delta\",\"signature\":\"abc\"}}");
        Assert.assertNull(sig.textDelta);
        Assert.assertNull(sig.thinkingDelta);
        Assert.assertNull(sig.errorMessage);
        ProviderAdapter.ParseResult start = adapter.parseStreamEvent("content_block_start",
                "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"\"}}");
        Assert.assertNull(start.textDelta);
        Assert.assertNull(start.thinkingDelta);
        ProviderAdapter.ParseResult text = adapter.parseStreamEvent("content_block_delta",
                "{\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hi\"}}");
        Assert.assertEquals("Hi", text.textDelta);
        // Non-streamed responses with an empty thinking block still return only the text.
        Assert.assertEquals("Answer", adapter.parseNonStreamResponse(
                "{\"content\":[{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"x\"},"
                        + "{\"type\":\"text\",\"text\":\"Answer\"}]}"));
    }

    @Test
    public void testClaudeModelsUseCapabilities() {
        ProviderAdapter adapter = ProviderAdapter.forProvider(ProviderType.ANTHROPIC);
        Assert.assertTrue(adapter.buildModelsUrl(null).endsWith("/v1/models?limit=1000"));
        String json = "{\"data\":["
                + "{\"type\":\"model\",\"id\":\"claude-opus-5-5\",\"display_name\":\"Claude Opus 5.5\","
                + "\"capabilities\":{\"image_input\":{\"supported\":true},"
                + "\"thinking\":{\"supported\":true,\"types\":{\"adaptive\":{\"supported\":true},\"enabled\":{\"supported\":false}}}}},"
                // capabilities say no images: trust it over the name
                + "{\"type\":\"model\",\"id\":\"claude-sonnet-5-5\",\"display_name\":\"Claude Sonnet 5.5\","
                + "\"capabilities\":{\"image_input\":{\"supported\":false},\"thinking\":{\"supported\":false}}},"
                // no capabilities (older API / proxy): fall back to names, new ids count as capable
                + "{\"type\":\"model\",\"id\":\"claude-haiku-5-5\",\"display_name\":\"Claude Haiku 5.5\",\"capabilities\":null},"
                + "{\"type\":\"model\",\"id\":\"claude-3-5-haiku-20241022\",\"display_name\":\"Claude Haiku 3.5\"}"
                + "]}";
        List<ModelInfo> models = adapter.parseModelsResponse(json);
        Assert.assertEquals(4, models.size());
        Assert.assertEquals("Claude Opus 5.5", models.get(0).displayName);
        Assert.assertTrue(models.get(0).supportsVision);
        Assert.assertTrue(models.get(0).supportsThinking);
        Assert.assertFalse(models.get(1).supportsVision);
        Assert.assertFalse(models.get(1).supportsThinking);
        Assert.assertTrue(models.get(2).supportsVision);
        Assert.assertTrue(models.get(2).supportsThinking);
        Assert.assertTrue(models.get(3).supportsVision);
        Assert.assertFalse(models.get(3).supportsThinking);
    }

    @Test
    public void testInferModelInfoForHandTypedIds() {
        ProviderAdapter claude = ProviderAdapter.forProvider(ProviderType.ANTHROPIC);
        Assert.assertTrue(claude.inferModelInfo("claude-opus-5-5").supportsVision);
        Assert.assertTrue(claude.inferModelInfo("claude-sonnet-5-5").supportsVision);
        Assert.assertTrue(claude.inferModelInfo("claude-haiku-5-5").supportsThinking);
        Assert.assertTrue(claude.inferModelInfo("claude-fable-5-2").supportsVision);
        Assert.assertFalse(claude.inferModelInfo("claude-2.1").supportsVision);

        ProviderAdapter gemini = ProviderAdapter.forProvider(ProviderType.GEMINI);
        Assert.assertTrue(gemini.inferModelInfo("gemini-3.8-flash").supportsVision);
        Assert.assertTrue(gemini.inferModelInfo("gemini-3.8-flash").supportsThinking);
        Assert.assertTrue(gemini.inferModelInfo("gemini-4-pro").supportsThinking);
        Assert.assertTrue(gemini.inferModelInfo("gemini-flash-latest").supportsVision);
        Assert.assertFalse(gemini.inferModelInfo("gemini-2.0-flash").supportsThinking);
        Assert.assertFalse(gemini.inferModelInfo("gemini-embedding-001").supportsVision);

        ProviderAdapter openai = ProviderAdapter.forProvider(ProviderType.OPENAI);
        Assert.assertTrue(openai.inferModelInfo("gpt-5.2").supportsVision);
        Assert.assertTrue(openai.inferModelInfo("gpt-6-mini").supportsVision);
        Assert.assertTrue(openai.inferModelInfo("gpt-6-mini").supportsThinking);
        Assert.assertTrue(openai.inferModelInfo("o5").supportsThinking);
        Assert.assertTrue(openai.inferModelInfo("o4-mini").supportsVision);
        Assert.assertFalse(openai.inferModelInfo("o3-mini").supportsVision);
        Assert.assertFalse(openai.inferModelInfo("gpt-3.5-turbo").supportsVision);
        Assert.assertFalse(openai.inferModelInfo("gpt-4-0613").supportsVision);
        Assert.assertTrue(openai.inferModelInfo("gpt-4o-mini").supportsVision);
    }

    @Test
    public void testGeminiDefaultAndModelsList() throws Exception {
        Assert.assertEquals("gemini-3.8-flash", GeminiAdapter.DEFAULT_MODEL_ID);
        ProviderAdapter gemini = ProviderAdapter.forProvider(ProviderType.GEMINI);
        Assert.assertTrue(gemini.buildChatUrl(null, "", true)
                .endsWith("/v1beta/models/gemini-3.8-flash:streamGenerateContent?alt=sse"));
        Assert.assertTrue(gemini.buildChatUrl(null, null, false)
                .endsWith("/v1beta/models/gemini-3.8-flash:generateContent"));
        String json = "{\"models\":["
                + "{\"name\":\"models/gemini-3.8-flash\",\"displayName\":\"Gemini 3.8 Flash\",\"thinking\":true,"
                + "\"supportedGenerationMethods\":[\"generateContent\"]},"
                + "{\"name\":\"models/gemini-9-ultra\",\"supportedGenerationMethods\":[\"generateContent\"]},"
                + "{\"name\":\"models/gemini-2.0-flash\",\"thinking\":false,\"supportedGenerationMethods\":[\"generateContent\"]},"
                + "{\"name\":\"models/gemini-embedding-001\",\"supportedGenerationMethods\":[\"embedContent\"]}"
                + "]}";
        List<ModelInfo> models = gemini.parseModelsResponse(json);
        Assert.assertEquals(3, models.size());
        Assert.assertEquals("gemini-3.8-flash", models.get(0).id);
        Assert.assertTrue(models.get(0).supportsVision);
        Assert.assertTrue(models.get(0).supportsThinking);
        Assert.assertTrue(models.get(1).supportsVision);
        Assert.assertTrue(models.get(1).supportsThinking);
        Assert.assertTrue(models.get(2).supportsVision);
        Assert.assertFalse(models.get(2).supportsThinking);
    }

    @Test
    public void testOpenRouterMetadataIsAuthoritative() {
        ProviderAdapter router = ProviderAdapter.forProvider(ProviderType.OPENROUTER);
        String json = "{\"data\":["
                + "{\"id\":\"anthropic/claude-opus-5.5\",\"name\":\"Claude Opus 5.5\","
                + "\"architecture\":{\"input_modalities\":[\"text\",\"image\"]},"
                + "\"supported_parameters\":[\"max_tokens\",\"reasoning\"]},"
                + "{\"id\":\"vendor/gpt-5-text\",\"architecture\":{\"input_modalities\":[\"text\"]},"
                + "\"supported_parameters\":[\"max_tokens\"]},"
                + "{\"id\":\"vendor/claude-opus-6\"}"
                + "]}";
        List<ModelInfo> models = router.parseModelsResponse(json);
        Assert.assertEquals(3, models.size());
        Assert.assertTrue(models.get(0).supportsVision);
        Assert.assertTrue(models.get(0).supportsThinking);
        Assert.assertFalse(models.get(1).supportsVision);
        Assert.assertFalse(models.get(1).supportsThinking);
        Assert.assertTrue(models.get(2).supportsVision);
        Assert.assertTrue(models.get(2).supportsThinking);
    }

    // ---- Provider order, "Untested" marks, error report ----

    @Test
    public void testProviderOrder() {
        ProviderType[] expected = {
                ProviderType.GEMINI, ProviderType.OPENROUTER, ProviderType.OPENAI_COMPAT,
                ProviderType.OPENAI, ProviderType.ANTHROPIC, ProviderType.OLLAMA,
        };
        Assert.assertArrayEquals(expected, ProviderType.values());
        // ids are what gets persisted; they must not change with the order
        Assert.assertEquals("gemini", ProviderType.GEMINI.id);
        Assert.assertEquals("openrouter", ProviderType.OPENROUTER.id);
        Assert.assertEquals("openai_compat", ProviderType.OPENAI_COMPAT.id);
        Assert.assertEquals("openai", ProviderType.OPENAI.id);
        Assert.assertEquals("anthropic", ProviderType.ANTHROPIC.id);
        Assert.assertEquals("ollama", ProviderType.OLLAMA.id);
        Assert.assertEquals(ProviderType.GEMINI, ProviderType.fromId(null));
    }

    @Test
    public void testAuthorVerifiedMarks() {
        Assert.assertTrue(ProviderType.GEMINI.authorVerified);
        Assert.assertTrue(ProviderType.OPENROUTER.authorVerified);
        Assert.assertTrue(ProviderType.OPENAI_COMPAT.authorVerified);
        Assert.assertFalse(ProviderType.OPENAI.authorVerified);
        Assert.assertFalse(ProviderType.ANTHROPIC.authorVerified);
        Assert.assertFalse(ProviderType.OLLAMA.authorVerified);

        String saved = I18n.getLanguageMode();
        try {
            I18n.setLanguageMode(I18n.LANG_EN);
            Assert.assertEquals("Google Gemini", ProviderLabels.plainLabel(ProviderType.GEMINI));
            Assert.assertEquals("OpenAI (Untested)", ProviderLabels.plainLabel(ProviderType.OPENAI));
            Assert.assertTrue(ProviderLabels.untestedNoticeMessage(ProviderType.OLLAMA).contains("report"));
            I18n.setLanguageMode(I18n.LANG_JA);
            Assert.assertEquals("Anthropic Claude（未確認）", ProviderLabels.plainLabel(ProviderType.ANTHROPIC));
            Assert.assertTrue(ProviderLabels.untestedNoticeMessage(ProviderType.OPENAI).contains("報告"));
        } finally {
            I18n.setLanguageMode(saved);
        }
    }

    @Test
    public void testErrorReportHasNoSecrets() {
        String apiKey = "sk-proj-AbCdEfGhIjKlMnOpQrStUvWx1234";
        String proxyToken = "my-proxy-token-9876";
        String error = "HTTP 401: Invalid key " + apiKey
                + " sent to https://user:pass@relay.example.net:8443/v1/chat?key=AIzaSyA1234567890abcdefghijk"
                + " with Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig"
                + " x-goog-api-key=AIzaSyZZZZZZZZZZZZZZZZZZZZZZZZZ X-Proxy-Token: " + proxyToken
                + " password=hunter2";
        String report = ErrorReport.build("0.1.0 (1)", "4.4.2", 19, "Acme Phone",
                "OpenAI", "gpt-5.2", ErrorReport.MODE_PROXY, 401, error, apiKey, proxyToken);

        String[] mustNotAppear = {
                apiKey, proxyToken, "AbCdEfGhIjKlMnOp", "user:pass", "AIzaSy", "eyJhbGci",
                "hunter2", "/v1/chat", "key=AIza",
        };
        for (String secret : mustNotAppear) {
            Assert.assertFalse("report leaks " + secret + ": " + report, report.contains(secret));
        }
        Assert.assertTrue(report.contains("App: 0.1.0 (1)"));
        Assert.assertTrue(report.contains("Android: 4.4.2 (API 19)"));
        Assert.assertTrue(report.contains("Device: Acme Phone"));
        Assert.assertTrue(report.contains("Provider: OpenAI"));
        Assert.assertTrue(report.contains("Model: gpt-5.2"));
        Assert.assertTrue(report.contains("Connection: proxy"));
        Assert.assertTrue(report.contains("HTTP status: 401"));
        Assert.assertTrue(report.contains("https://relay.example.net:8443/"));
        Assert.assertTrue(report.contains("Invalid key"));

        // No status / unknown route still produces a complete report
        String minimal = ErrorReport.build(null, "2.3.6", 10, null, "Google Gemini",
                "gemini-3.8-flash", ErrorReport.MODE_UNKNOWN, 0, "Connection reset");
        Assert.assertTrue(minimal.contains("HTTP status: -"));
        Assert.assertTrue(minimal.contains("Connection: unknown"));
        Assert.assertTrue(minimal.contains("Error: Connection reset"));

        Assert.assertFalse(minimal.contains("Stage:"));

        // New form: three more lines after the HTTP status
        String staged = ErrorReport.build("0.1.2 (3)", "5.1", 22, "Acme Phone",
                "OpenAI", "gpt-5.2", ErrorReport.MODE_PROXY, 0, "waiting", "SSLException", 12,
                "boom " + apiKey + " https://h.example.net/v1/chat?key=zzzz", apiKey);
        Assert.assertTrue(staged.contains("HTTP status: -\nStage: waiting\nError type: SSLException\nElapsed: 12 s\nError: "));
        Assert.assertFalse(staged.contains(apiKey));
        Assert.assertFalse(staged.contains("/v1/chat"));
        String unknown = ErrorReport.build(null, "5.1", 22, null, "OpenAI", "m",
                ErrorReport.MODE_UNKNOWN, 0, null, null, -1, "x");
        Assert.assertTrue(unknown.contains("Stage: -\nError type: -\nElapsed: -\n"));

        // Very long errors are cut off
        StringBuilder longErr = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            longErr.append("err. ");
        }
        Assert.assertTrue(ErrorReport.sanitize(longErr.toString()).length() <= 1501);

        // Report URL is set: the UI shows "Report" (opens Issues) next to "Copy error report"
        Assert.assertEquals("https://github.com/drawerdev/hauntchat/issues", ErrorReport.REPORT_URL);
        Assert.assertTrue(ErrorReport.hasReportUrl());
    }

    @Test
    public void testJsonExportFormatId() throws Exception {
        JSONObject root = io.github.drawerdev.aichat.storage.ExportImportManager.newExportRoot();
        Assert.assertEquals("hauntchat-export", root.getString("format"));
        Assert.assertEquals("hauntchat-export",
                io.github.drawerdev.aichat.storage.ExportImportManager.EXPORT_FORMAT_ID);
        Assert.assertEquals(1, root.getInt("version"));
        Assert.assertTrue(root.getLong("exportedAt") > 0);
        // Markdown export without a thread title uses the app name
        String md = io.github.drawerdev.aichat.storage.ExportImportManager.buildMarkdownExport(
                null, new ArrayList<ChatMessage>());
        Assert.assertTrue(md.startsWith("# HauntChat Export"));
    }

    @Test
    public void testPublicIdentifiers() {
        Assert.assertEquals("io.github.drawerdev.aichat", BuildConfig.APPLICATION_ID);
        Assert.assertEquals("io.github.drawerdev.aichat.fileprovider",
                io.github.drawerdev.aichat.storage.ShareFileProvider.AUTHORITY);
        java.util.Map<String, String> headers =
                ProviderAdapter.forProvider(ProviderType.OPENROUTER).buildHeaders("k");
        Assert.assertEquals("https://github.com/drawerdev/hauntchat", headers.get("HTTP-Referer"));
        Assert.assertEquals("HauntChat", headers.get("X-Title"));
    }

    private static void writeChunk(OutputStream out, byte[] data, int off, int len) throws IOException {
        String sizeHex = Integer.toHexString(len) + "\r\n";
        out.write(sizeHex.getBytes("UTF-8"));
        out.write(data, off, len);
        out.write("\r\n".getBytes("UTF-8"));
        out.flush();
    }

    @Test
    public void testProxyHeadersDelegatedAuth() {
        String target = "https://api.anthropic.com/v1/messages";
        java.util.Map<String, String> h = LlmDispatcher.buildProxyHeaders(
                ProviderAdapter.forProvider(ProviderType.ANTHROPIC), ProviderType.ANTHROPIC,
                "sk-test-not-real", target, " tok ", true, true);
        Assert.assertEquals("1", h.get("X-Delegated-Auth"));
        Assert.assertNull(h.get("x-api-key"));
        Assert.assertEquals("2023-06-01", h.get("anthropic-version"));
        Assert.assertEquals("tok", h.get("X-Proxy-Token"));
        Assert.assertEquals("anthropic", h.get("X-Provider-Id"));
        Assert.assertEquals(target, h.get("X-Target-URL"));
        Assert.assertNotNull(h.get("Content-Type"));
        for (String v : h.values()) {
            Assert.assertFalse(v.contains("sk-test-not-real"));
        }

        // Pass-through: the key is sent and no delegation is asked for.
        h = LlmDispatcher.buildProxyHeaders(
                ProviderAdapter.forProvider(ProviderType.OPENAI), ProviderType.OPENAI,
                "sk-test-not-real", "https://api.openai.com/v1/models", "", false, false);
        Assert.assertNull(h.get("X-Delegated-Auth"));
        Assert.assertEquals("Bearer sk-test-not-real", h.get("Authorization"));
        Assert.assertNull(h.get("Content-Type"));
        Assert.assertNull(h.get("X-Proxy-Token"));

        // Keyless-capable provider: key withheld, but no explicit delegation (proxy may pass through).
        h = LlmDispatcher.buildProxyHeaders(
                ProviderAdapter.forProvider(ProviderType.OPENAI_COMPAT), ProviderType.OPENAI_COMPAT,
                "sk-test-not-real", "https://example.com/v1/chat/completions", "", true, true);
        Assert.assertNull(h.get("X-Delegated-Auth"));
        Assert.assertNull(h.get("Authorization"));
    }

    @Test
    public void testProxyHealthSummary() {
        try {
            I18n.setLanguageMode(I18n.LANG_EN);
            Assert.assertEquals("Connected · keys on the PC: 2 (gemini, openai)",
                    io.github.drawerdev.aichat.net.ProxyMessages.summarizeHealth(
                            "{\"ok\":true,\"delegated_providers\":[\"gemini\",\"openai\"],\"allow_local\":false}"));
            Assert.assertEquals("Connected · no API keys on the PC",
                    io.github.drawerdev.aichat.net.ProxyMessages.summarizeHealth(
                            "{\"ok\":true,\"delegated_providers\":[]}"));
            Assert.assertEquals("Connected",
                    io.github.drawerdev.aichat.net.ProxyMessages.summarizeHealth("not json"));
            I18n.setLanguageMode(I18n.LANG_JA);
            Assert.assertEquals("つながりました・PC のキー 1 個（openai）",
                    io.github.drawerdev.aichat.net.ProxyMessages.summarizeHealth(
                            "{\"ok\":true,\"delegated_providers\":[\"openai\"]}"));
        } finally {
            I18n.setLanguageMode(I18n.LANG_AUTO);
        }
    }

    @Test
    public void testProxyUnreachableHintAndKeyMissing() {
        try {
            I18n.setLanguageMode(I18n.LANG_EN);
            Assert.assertTrue(io.github.drawerdev.aichat.net.ProxyMessages.isUnreachable(
                    new java.net.ConnectException("failed to connect to /192.168.1.15 (port 8787): connect failed: ECONNREFUSED")));
            Assert.assertTrue(io.github.drawerdev.aichat.net.ProxyMessages.isUnreachable(
                    new java.net.SocketTimeoutException("connect timed out")));
            Assert.assertTrue(io.github.drawerdev.aichat.net.ProxyMessages.isUnreachable(
                    new IOException("wrapped", new java.net.ConnectException("x"))));
            Assert.assertFalse(io.github.drawerdev.aichat.net.ProxyMessages.isUnreachable(
                    new IOException("HTTP 500: boom")));
            Assert.assertFalse(io.github.drawerdev.aichat.net.ProxyMessages.isUnreachable(null));
            String msg = io.github.drawerdev.aichat.net.ProxyMessages.withUnreachableHint(
                    "Connection refused", new java.net.ConnectException("Connection refused"));
            Assert.assertTrue(msg.startsWith("Connection refused\n"));
            Assert.assertTrue(msg.contains("companion-proxy is running"));
            Assert.assertEquals("HTTP 500", io.github.drawerdev.aichat.net.ProxyMessages.withUnreachableHint(
                    "HTTP 500", new IOException("HTTP 500")));

            String body = "{\"ok\":false,\"error\":\"Delegated auth requested but no API key\","
                    + "\"code\":\"delegated_key_missing\",\"provider\":\"openai\",\"env\":\"OPENAI_API_KEY\"}";
            String explained = io.github.drawerdev.aichat.net.ProxyMessages.explainProxyError(401, body);
            Assert.assertNotNull(explained);
            Assert.assertTrue(explained.contains("OPENAI_API_KEY"));
            Assert.assertTrue(explained.contains("openai"));
            Assert.assertNull(io.github.drawerdev.aichat.net.ProxyMessages.explainProxyError(
                    401, "{\"error\":{\"message\":\"Invalid API key\"}}"));
            Assert.assertNull(io.github.drawerdev.aichat.net.ProxyMessages.explainProxyError(500, "oops"));
            I18n.setLanguageMode(I18n.LANG_JA);
            Assert.assertTrue(io.github.drawerdev.aichat.net.ProxyMessages.unreachableHint().contains("PC の中継"));
        } finally {
            I18n.setLanguageMode(I18n.LANG_AUTO);
        }
    }

    @Test
    public void testModelsLoadedPluralAndLocalizedProviderNames() {
        try {
            I18n.setLanguageMode(I18n.LANG_EN);
            Assert.assertEquals("1 model loaded",
                    io.github.drawerdev.aichat.ui.ModelPickerDialog.modelsLoadedText(1));
            Assert.assertEquals("3 models loaded",
                    io.github.drawerdev.aichat.ui.ModelPickerDialog.modelsLoadedText(3));
            Assert.assertEquals("OpenAI Compatible", ProviderLabels.name(ProviderType.OPENAI_COMPAT));
            I18n.setLanguageMode(I18n.LANG_JA);
            Assert.assertEquals("モデル 1 個を取得しました",
                    io.github.drawerdev.aichat.ui.ModelPickerDialog.modelsLoadedText(1));
            Assert.assertEquals("OpenAI 互換", ProviderLabels.name(ProviderType.OPENAI_COMPAT));
            Assert.assertEquals("Google Gemini", ProviderLabels.name(ProviderType.GEMINI));
            Assert.assertTrue(ProviderLabels.plainLabel(ProviderType.OPENAI_COMPAT).startsWith("OpenAI 互換"));
        } finally {
            I18n.setLanguageMode(I18n.LANG_AUTO);
        }
    }

    @Test
    public void testLocalTitleFromFirstMessage() {
        try {
            I18n.setLanguageMode(I18n.LANG_EN);
            Assert.assertEquals("New Chat", LlmDispatcher.buildLocalTitle("  \n\n "));
            Assert.assertEquals("New Chat", LlmDispatcher.buildLocalTitle(null));
            Assert.assertEquals("Write a ring buffer in Java",
                    LlmDispatcher.buildLocalTitle("\n## Write a ring buffer in Java\nwith tests please"));
            Assert.assertEquals("Explain TLS 1.2 on Android 4.1",
                    LlmDispatcher.buildLocalTitle("Explain TLS 1.2 on Android 4.1. Keep it short."));
            Assert.assertEquals("Hi. what is this", LlmDispatcher.buildLocalTitle("Hi. what is this"));
            Assert.assertEquals("Summarize the key design points\u2026",
                    LlmDispatcher.buildLocalTitle("Summarize the key design points for keeping compatibility"));
            Assert.assertEquals("\u3053\u3093\u306b\u3061\u306f",
                    LlmDispatcher.buildLocalTitle("\u3053\u3093\u306b\u3061\u306f\u3002\u4eca\u65e5\u306f"));
            StringBuilder jp = new StringBuilder();
            for (int i = 0; i < 40; i++) {
                jp.append('\u3042');
            }
            Assert.assertEquals(jp.substring(0, 32) + "\u2026", LlmDispatcher.buildLocalTitle(jp.toString()));
            // A surrogate pair (emoji) at the cut is never split.
            String emoji = "abcdefghijklmnopqrstuvwxyzabcde\uD83D\uDE00tail and more";
            String et = LlmDispatcher.buildLocalTitle(emoji);
            Assert.assertFalse(Character.isHighSurrogate(et.charAt(et.length() - 2)));
        } finally {
            I18n.setLanguageMode(I18n.LANG_AUTO);
        }
    }

    @Test
    public void testRetryableTitleStatus() {
        int[] retryable = new int[]{429, 500, 502, 503, 504, 599};
        for (int i = 0; i < retryable.length; i++) {
            Assert.assertTrue("Expected retryable: " + retryable[i],
                    LlmDispatcher.isRetryableTitleStatus(retryable[i]));
        }
        int[] nonRetryable = new int[]{0, -1, 200, 302, 400, 401, 403, 404, 408, 422, 600};
        for (int i = 0; i < nonRetryable.length; i++) {
            Assert.assertFalse("Expected non-retryable: " + nonRetryable[i],
                    LlmDispatcher.isRetryableTitleStatus(nonRetryable[i]));
        }
    }

    @Test
    public void testInterruptedStreamMessage() {
        try {
            I18n.setLanguageMode(I18n.LANG_JA);
            String ja = LlmDispatcher.interruptedMessage(
                    new java.net.SocketException("Connection timed out"), RawHttpClient.STAGE_RECEIVING, 7);
            Assert.assertTrue(ja.contains("返事の途中で、通信が切れました。"));
            Assert.assertTrue(ja.endsWith(" (SocketException, 7 s: Connection timed out)"));
            Assert.assertFalse(ja.contains("Wi-Fi"));
            Assert.assertFalse(ja.contains("200"));

            I18n.setLanguageMode(I18n.LANG_EN);
            String en = LlmDispatcher.interruptedMessage(
                    new java.net.SocketTimeoutException(), RawHttpClient.STAGE_RECEIVING, 120);
            Assert.assertEquals("The rest of the reply did not arrive in time. (SocketTimeoutException, 120 s)", en);
        } finally {
            I18n.setLanguageMode(I18n.LANG_AUTO);
        }
    }
}

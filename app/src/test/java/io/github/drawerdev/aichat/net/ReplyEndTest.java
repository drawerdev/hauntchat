package io.github.drawerdev.aichat.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.drawerdev.aichat.model.ProviderType;
import io.github.drawerdev.aichat.util.I18n;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** How a reply ends: the end signals, a body cut short, and what the dispatcher makes of them. */
public class ReplyEndTest {

    @Before
    public void english() {
        I18n.setLanguageMode(I18n.LANG_EN);
    }

    @After
    public void reset() {
        I18n.setLanguageMode(I18n.LANG_AUTO);
    }

    // ---- end signals ----

    private static void assertParsed(ProviderAdapter.ParseResult r, String text, boolean done) {
        assertEquals(text, r.textDelta);
        assertEquals(done, r.done);
        assertNull(r.errorMessage);
    }

    @Test
    public void openAiSignals() {
        ProviderType[] types = {ProviderType.OPENAI, ProviderType.OPENROUTER, ProviderType.OPENAI_COMPAT};
        for (ProviderType type : types) {
            ProviderAdapter a = new OpenAiAdapter(type);
            assertParsed(a.parseStreamEvent(null, "[DONE]"), null, true);
            assertParsed(a.parseStreamEvent(null,
                    "{\"choices\":[{\"delta\":{\"content\":\"a\"},\"finish_reason\":\"stop\"}]}"), "a", true);
            assertParsed(a.parseStreamEvent(null,
                    "{\"choices\":[{\"delta\":{\"content\":\"a\"}}]}"), "a", false);
            assertParsed(a.parseStreamEvent(null,
                    "{\"choices\":[{\"delta\":{\"content\":\"a\"},\"finish_reason\":null}]}"), "a", false);
            assertParsed(a.parseStreamEvent(null,
                    "{\"choices\":[{\"delta\":{\"content\":\"a\"},\"finish_reason\":\"\"}]}"), "a", false);
            assertParsed(a.parseStreamEvent(null,
                    "{\"choices\":[{\"delta\":{\"content\":\"a\"},\"finish_reason\":\"null\"}]}"), "a", false);
            assertParsed(a.parseStreamEvent(null,
                    "{\"choices\":[{\"finish_reason\":\"length\"}]}"), null, true);
            assertParsed(a.parseStreamEvent(null, "{\"choices\":[{\"index\":0}]}"), null, false);
        }
    }

    @Test
    public void geminiSignals() {
        ProviderAdapter a = new GeminiAdapter();
        assertParsed(a.parseStreamEvent(null, "[DONE]"), null, true);
        String head = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"a\"}]}";
        assertParsed(a.parseStreamEvent(null, head + ",\"finishReason\":\"STOP\"}]}"), "a", true);
        assertParsed(a.parseStreamEvent(null, head + "}]}"), "a", false);
        assertParsed(a.parseStreamEvent(null, head + ",\"finishReason\":\"\"}]}"), "a", false);
        assertParsed(a.parseStreamEvent(null,
                head + ",\"finishReason\":\"FINISH_REASON_UNSPECIFIED\"}]}"), "a", false);
        assertParsed(a.parseStreamEvent(null,
                "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}"), null, true);
        assertParsed(a.parseStreamEvent(null,
                "{\"candidates\":[],\"promptFeedback\":{\"blockReason\":\"OTHER\"}}"), null, true);
        assertParsed(a.parseStreamEvent(null, "{\"candidates\":[]}"), null, false);
        assertParsed(a.parseStreamEvent(null, "{\"promptFeedback\":{}}"), null, false);
    }

    @Test
    public void claudeSignals() {
        ProviderAdapter a = new ClaudeAdapter();
        assertParsed(a.parseStreamEvent("message_stop", "{\"type\":\"message_stop\"}"), null, true);
        assertParsed(a.parseStreamEvent("message_delta",
                "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}"), null, true);
        assertParsed(a.parseStreamEvent("message_delta",
                "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":null}}"), null, false);
        assertParsed(a.parseStreamEvent("message_delta", "{\"type\":\"message_delta\"}"), null, false);
        assertParsed(a.parseStreamEvent("content_block_delta",
                "{\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"a\"}}"),
                "a", false);
    }

    @Test
    public void ollamaSignals() {
        ProviderAdapter a = new OllamaAdapter();
        String head = "{\"model\":\"m\",\"message\":{\"role\":\"assistant\",\"content\":";
        assertParsed(a.parseStreamEvent(null, head + "\"a\"},\"done\":false}"), "a", false);
        assertParsed(a.parseStreamEvent(null, head + "\"a\"},\"done\":true}"), "a", true);
        assertParsed(a.parseStreamEvent(null,
                head + "\"\"},\"done_reason\":\"stop\",\"done\":true}"), "", true);
        ProviderAdapter.ParseResult thinking = a.parseStreamEvent(null,
                head + "\"\",\"thinking\":\"t\"},\"done\":false}");
        assertParsed(thinking, "", false);
        assertEquals("t", thinking.thinkingDelta);
    }

    @Test
    public void ollamaErrorsAreStillErrors() {
        ProviderAdapter a = new OllamaAdapter();
        assertEquals("model not found",
                a.parseStreamEvent(null, "{\"error\":\"model not found\"}").errorMessage);
        // A text "message" at the top stays an error, for every provider.
        assertEquals("boom", a.parseStreamEvent(null, "{\"message\":\"boom\"}").errorMessage);
        assertEquals("HTTP 500: boom",
                ProviderAdapter.extractErrorMessage(500, "{\"message\":\"boom\"}"));
    }

    @Test
    public void errorWinsOverFinishReason() {
        ProviderAdapter.ParseResult r = new OpenAiAdapter(ProviderType.OPENROUTER).parseStreamEvent(null,
                "{\"error\":{\"message\":\"boom\"},\"choices\":[{\"finish_reason\":\"error\"}]}");
        assertEquals("boom", r.errorMessage);
        assertFalse(r.done);
    }

    // ---- RawHttpClient against a local server ----

    private static final class Recorder implements RawHttpClient.SseListener {
        final List<String> events = new ArrayList<String>();
        int completes;
        int errors;
        int status;
        Exception error;

        @Override
        public void onStage(int stage) {
        }

        @Override
        public void onEvent(String event, String data) {
            events.add(data);
        }

        @Override
        public void onComplete() {
            completes++;
        }

        @Override
        public void onError(int statusCode, String body, Exception e) {
            errors++;
            status = statusCode;
            error = e;
        }
    }

    /** Answers one request with exactly {@code response}, then closes the connection. */
    private static Thread serveOnce(final ServerSocket server, final String response) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Socket s = server.accept();
                    try {
                        s.setSoTimeout(5000);
                        InputStream in = s.getInputStream();
                        // Read the whole request first: closing with unread data resets the line.
                        ByteArrayOutputStream head = new ByteArrayOutputStream();
                        while (!head.toString("UTF-8").endsWith("\r\n\r\n")) {
                            int b = in.read();
                            if (b == -1) {
                                return;
                            }
                            head.write(b);
                        }
                        int length = 0;
                        for (String line : head.toString("UTF-8").split("\r\n")) {
                            if (line.toLowerCase(Locale.US).startsWith("content-length:")) {
                                length = Integer.parseInt(line.substring(15).trim());
                            }
                        }
                        for (int i = 0; i < length; i++) {
                            if (in.read() == -1) {
                                return;
                            }
                        }
                        s.getOutputStream().write(response.getBytes("UTF-8"));
                        s.getOutputStream().flush();
                        s.shutdownOutput();
                        while (in.read() != -1) {
                            // Wait for the client to close.
                        }
                    } finally {
                        s.close();
                    }
                } catch (IOException ignored) {
                }
            }
        });
        thread.start();
        return thread;
    }

    private static ServerSocket localServer() throws IOException {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        server.setSoTimeout(5000);
        return server;
    }

    private static Recorder stream(String response, boolean ndjson) throws Exception {
        ServerSocket server = localServer();
        try {
            Thread thread = serveOnce(server, response);
            Recorder recorder = new Recorder();
            String url = "http://127.0.0.1:" + server.getLocalPort() + "/x";
            RawHttpClient client = new RawHttpClient(null);
            if (ndjson) {
                client.executeNdjsonRequest("POST", url, null, "{}", recorder, null);
            } else {
                client.executeSseRequest("POST", url, null, "{}", recorder, null);
            }
            thread.join(5000);
            return recorder;
        } finally {
            server.close();
        }
    }

    private static final String OK = "HTTP/1.1 200 OK\r\n";
    private static final String CHUNKED = OK + "Transfer-Encoding: chunked\r\n\r\n";
    private static final String LINE = "data: one\n\n";

    private static String chunk(String s) {
        return Integer.toHexString(s.length()) + "\r\n" + s + "\r\n";
    }

    private static void assertComplete(Recorder r, String... events) {
        assertEquals(Arrays.asList(events), r.events);
        assertEquals(String.valueOf(r.error), 0, r.errors);
        assertEquals(1, r.completes);
    }

    private static void assertCut(Recorder r, String... events) {
        assertEquals(Arrays.asList(events), r.events);
        assertEquals(0, r.completes);
        assertEquals(1, r.errors);
        assertEquals(200, r.status);
        assertTrue(String.valueOf(r.error), r.error instanceof EOFException);
    }

    @Test
    public void contentLength() throws Exception {
        assertCut(stream(OK + "Content-Length: 100\r\n\r\n" + LINE, false), "one");
        assertComplete(stream(OK + "Content-Length: " + LINE.length() + "\r\n\r\n" + LINE, false), "one");
    }

    @Test
    public void chunked() throws Exception {
        assertComplete(stream(CHUNKED + chunk(LINE) + "0\r\n\r\n", false), "one");
        // The blank line after the last size is not required.
        assertComplete(stream(CHUNKED + chunk(LINE) + "0\r\n", false), "one");
        // Closed inside a chunk.
        assertCut(stream(CHUNKED + "40\r\n" + LINE, false), "one");
        // Closed between chunks.
        assertCut(stream(CHUNKED + chunk(LINE), false), "one");
    }

    @Test
    public void noLengthEndsAtClose() throws Exception {
        assertComplete(stream(OK + "\r\n" + LINE, false), "one");
    }

    @Test
    public void ndjsonCut() throws Exception {
        assertCut(stream(CHUNKED + chunk("{\"a\":1}\n"), true), "{\"a\":1}");
    }

    @Test
    public void jsonRequestStillReturnsCutBody() throws Exception {
        ServerSocket server = localServer();
        try {
            Thread thread = serveOnce(server, CHUNKED + chunk("{\"a\":1}"));
            RawHttpClient.HttpResponse response = new RawHttpClient(null).executeJsonRequest(
                    "GET", "http://127.0.0.1:" + server.getLocalPort() + "/x", null, null);
            thread.join(5000);
            assertEquals(200, response.statusCode);
            assertEquals("{\"a\":1}", response.body);
        } finally {
            server.close();
        }
    }

    // ---- dispatcher decisions ----

    @Test
    public void endSignalExpectedFromTheProvidersOwnHost() {
        for (ProviderType type : ProviderType.values()) {
            assertTrue(type.id, LlmDispatcher.expectsEndSignal(type, null));
            assertTrue(type.id, LlmDispatcher.expectsEndSignal(type, "  "));
            assertTrue(type.id, LlmDispatcher.expectsEndSignal(type, type.defaultBaseUrl));
            assertEquals(type.id, type == ProviderType.OLLAMA,
                    LlmDispatcher.expectsEndSignal(type, "https://example.com/v1"));
        }
        assertFalse(LlmDispatcher.expectsEndSignal(ProviderType.OPENAI_COMPAT, "http://192.168.1.5:8080/v1"));
        assertTrue(LlmDispatcher.expectsEndSignal(ProviderType.OLLAMA, "http://10.0.0.2:11434"));
    }

    @Test
    public void completionDecision() {
        assertFalse(LlmDispatcher.endedWithoutSignal(true, true));
        assertFalse(LlmDispatcher.endedWithoutSignal(true, false));
        assertTrue(LlmDispatcher.endedWithoutSignal(false, true));
        assertFalse(LlmDispatcher.endedWithoutSignal(false, false));
    }

    @Test
    public void errorAfterTheEndSignal() {
        assertTrue(LlmDispatcher.droppedAfterEnd(200, new EOFException("x"), true));
        assertFalse(LlmDispatcher.droppedAfterEnd(200, new EOFException("x"), false));
        assertFalse(LlmDispatcher.droppedAfterEnd(200, new SocketException("x"), true));
        assertFalse(LlmDispatcher.droppedAfterEnd(-1, new EOFException("x"), true));
    }

    @Test
    public void cutReplyIsRetryableAndSaysItBroke() {
        Exception e = new EOFException("reply ended without its end signal");
        assertTrue(LlmDispatcher.isRetryableError(200, e, null, RawHttpClient.STAGE_RECEIVING));
        assertEquals("The connection broke while the reply was arriving. "
                        + "(EOFException, 3 s: reply ended without its end signal)",
                LlmDispatcher.buildFailureMessage(200, "", e, null, false, true,
                        RawHttpClient.STAGE_RECEIVING, 3));
    }
}

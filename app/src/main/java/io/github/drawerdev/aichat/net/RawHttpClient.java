package io.github.drawerdev.aichat.net;

import android.os.Build;
import android.os.Looper;

import io.github.drawerdev.aichat.compat.Api16Tls12SocketFactory;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;

/**
 * Lightweight Socket / SSLSocket HTTP/1.1 + SSE / NDJSON client for API 9-36.
 * Enforces non-local cleartext HTTP blocking, explicit HostnameVerifier checks,
 * SNI configuration, byte-level UTF-8 SSE line buffering, and 3-stage timeouts.
 */
public final class RawHttpClient {
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 10000;
    public static final int DEFAULT_INITIAL_READ_TIMEOUT_MS = 90000;
    public static final int DEFAULT_STREAM_IDLE_TIMEOUT_MS = 120000;

    private static final int IO_BUFFER_SIZE = 4096;
    private static final int MAX_LINE_BYTES = 1024 * 1024;
    private static final int MAX_ERROR_BODY_BYTES = 256 * 1024;
    private static final int MAX_JSON_RESPONSE_BYTES = 4 * 1024 * 1024;

    private final BundledTrustManager trustManager;
    private volatile boolean forceTls12OnApi16;
    private volatile String allowedProxyHost;

    public static final class HttpResponse {
        public final int statusCode;
        public final String body;
        public final Map<String, String> headers;

        public HttpResponse(int statusCode, String body, Map<String, String> headers) {
            this.statusCode = statusCode;
            this.body = body != null ? body : "";
            this.headers = headers != null
                    ? Collections.unmodifiableMap(headers)
                    : Collections.<String, String>emptyMap();
        }

        public boolean isSuccessful() {
            return statusCode >= 200 && statusCode < 300;
        }

        public String getHeader(String name) {
            if (name == null) {
                return null;
            }
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (name.equalsIgnoreCase(entry.getKey())) {
                    return entry.getValue();
                }
            }
            return null;
        }
    }

    /** Name resolution, connecting, TLS handshake and host name check. */
    public static final int STAGE_CONNECTING = 1;
    /** Connected; the request is being sent and the head of the reply is awaited. */
    public static final int STAGE_WAITING = 2;
    /** An HTTP status has arrived. */
    public static final int STAGE_RECEIVING = 3;

    public static String stageName(int stage) {
        switch (stage) {
            case STAGE_CONNECTING:
                return "connecting";
            case STAGE_WAITING:
                return "waiting";
            case STAGE_RECEIVING:
                return "receiving";
            default:
                return "-";
        }
    }

    public interface SseListener {
        /** One of the STAGE_ values; called when a stage is reached after connecting. */
        void onStage(int stage);
        void onEvent(String event, String data);
        void onComplete();
        void onError(int statusCode, String body, Exception e);
    }

    public static final class CancelToken {
        private volatile boolean cancelled;
        private volatile Socket activeSocket;

        public boolean isCancelled() {
            return cancelled;
        }

        void attachSocket(Socket socket) {
            this.activeSocket = socket;
            if (cancelled && socket != null) {
                closeSocketSafely(socket);
            }
        }

        void detachSocket(Socket socket) {
            if (this.activeSocket == socket) {
                this.activeSocket = null;
            }
        }

        public void cancel() {
            cancelled = true;
            final Socket socket = this.activeSocket;
            if (socket == null) {
                return;
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        closeSocketSafely(socket);
                    }
                }, "RawHttpCancel").start();
            } else {
                closeSocketSafely(socket);
            }
        }

        private static void closeSocketSafely(Socket socket) {
            if (socket == null) {
                return;
            }
            try {
                if (!(socket instanceof SSLSocket)) {
                    socket.shutdownInput();
                }
            } catch (Throwable ignored) {
            }
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }

    public RawHttpClient(BundledTrustManager trustManager) {
        this(trustManager, true);
    }

    public RawHttpClient(BundledTrustManager trustManager, boolean forceTls12OnApi16) {
        this.trustManager = trustManager;
        this.forceTls12OnApi16 = forceTls12OnApi16;
    }

    public void setForceTls12OnApi16(boolean forceTls12OnApi16) {
        this.forceTls12OnApi16 = forceTls12OnApi16;
    }

    public void setAllowedProxyHost(String allowedProxyHost) {
        this.allowedProxyHost = normalizeHost(allowedProxyHost);
    }

    public HttpResponse executeJsonRequest(String method,
                                           String url,
                                           Map<String, String> headers,
                                           String jsonBody) throws IOException {
        return executeJsonRequest(method, url, headers, jsonBody,
                DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_INITIAL_READ_TIMEOUT_MS);
    }

    public HttpResponse executeJsonRequest(String method,
                                           String url,
                                           Map<String, String> headers,
                                           String jsonBody,
                                           int connectTimeoutMs,
                                           int readTimeoutMs) throws IOException {
        Socket socket = null;
        try {
            ParsedUrl parsed = parseAndValidateUrl(url);
            socket = openConnectedSocket(parsed, connectTimeoutMs, readTimeoutMs);
            BufferedInputStream in = new BufferedInputStream(new RetryingInputStream(socket.getInputStream()), IO_BUFFER_SIZE);
            OutputStream out = socket.getOutputStream();

            writeHttpRequest(out, method, parsed, headers, jsonBody, "application/json");
            ResponseHead head = readResponseHead(in);
            InputStream bodyStream = wrapBodyStream(in, head, method);
            byte[] bodyBytes = readAllBytes(bodyStream, MAX_JSON_RESPONSE_BYTES);
            String body = new String(bodyBytes, "UTF-8");
            return new HttpResponse(head.statusCode, body, head.headers);
        } finally {
            closeQuietly(socket);
        }
    }

    public void executeSseRequest(String method,
                                  String url,
                                  Map<String, String> headers,
                                  String jsonBody,
                                  SseListener listener,
                                  CancelToken cancelToken) {
        executeStreamRequest(method, url, headers, jsonBody, false, listener, cancelToken);
    }

    public void executeNdjsonRequest(String method,
                                     String url,
                                     Map<String, String> headers,
                                     String jsonBody,
                                     SseListener listener,
                                     CancelToken cancelToken) {
        executeStreamRequest(method, url, headers, jsonBody, true, listener, cancelToken);
    }

    private void executeStreamRequest(String method,
                                      String url,
                                      Map<String, String> headers,
                                      String jsonBody,
                                      boolean ndjsonMode,
                                      SseListener listener,
                                      CancelToken cancelToken) {
        Socket socket = null;
        int statusCode = -1;
        String errorBody = "";
        try {
            if (cancelToken != null && cancelToken.isCancelled()) {
                listener.onError(-1, "", new IOException("Request cancelled"));
                return;
            }
            ParsedUrl parsed = parseAndValidateUrl(url);
            socket = openConnectedSocket(parsed, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_INITIAL_READ_TIMEOUT_MS);
            listener.onStage(STAGE_WAITING);
            if (cancelToken != null) {
                cancelToken.attachSocket(socket);
                if (cancelToken.isCancelled()) {
                    throw new IOException("Request cancelled");
                }
            }

            BufferedInputStream in = new BufferedInputStream(new RetryingInputStream(socket.getInputStream()), IO_BUFFER_SIZE);
            OutputStream out = socket.getOutputStream();

            String accept = ndjsonMode ? "application/x-ndjson, application/json" : "text/event-stream";
            writeHttpRequest(out, method, parsed, headers, jsonBody, accept);

            ResponseHead head = readResponseHead(in);
            statusCode = head.statusCode;
            listener.onStage(STAGE_RECEIVING);
            InputStream bodyStream = wrapBodyStream(in, head, method);

            if (statusCode < 200 || statusCode >= 300) {
                byte[] errBytes = readAllBytes(bodyStream, MAX_ERROR_BODY_BYTES);
                errorBody = new String(errBytes, "UTF-8");
                if (cancelToken != null && cancelToken.isCancelled()) {
                    listener.onError(statusCode, errorBody, new IOException("Request cancelled"));
                } else {
                    listener.onError(statusCode, errorBody, null);
                }
                return;
            }

            if (ndjsonMode) {
                parseNdjsonStream(bodyStream, socket, listener, cancelToken);
            } else {
                parseSseStream(bodyStream, socket, listener, cancelToken);
            }

            if (cancelToken != null && cancelToken.isCancelled()) {
                listener.onError(statusCode, "", new IOException("Request cancelled"));
            } else if (head.framing != null && head.framing.truncated) {
                listener.onError(statusCode, "", new EOFException("reply body ended early"));
            } else {
                listener.onComplete();
            }
        } catch (Exception e) {
            if (cancelToken != null && cancelToken.isCancelled()) {
                listener.onError(statusCode, errorBody, new IOException("Request cancelled"));
            } else {
                listener.onError(statusCode, errorBody, e);
            }
        } finally {
            if (cancelToken != null) {
                cancelToken.detachSocket(socket);
            }
            closeQuietly(socket);
        }
    }

    private void parseSseStream(InputStream bodyStream,
                                Socket socket,
                                SseListener listener,
                                CancelToken cancelToken) throws IOException {
        ByteArrayOutputStream lineBuf = new ByteArrayOutputStream(256);
        StringBuilder dataBuf = new StringBuilder();
        String currentEvent = null;
        boolean hasData = false;
        boolean firstLine = true;
        boolean idleTimeoutApplied = false;

        while (true) {
            if (cancelToken != null && cancelToken.isCancelled()) {
                return;
            }
            int b = bodyStream.read();
            if (!idleTimeoutApplied && b != -1) {
                idleTimeoutApplied = true;
                try {
                    socket.setSoTimeout(DEFAULT_STREAM_IDLE_TIMEOUT_MS);
                } catch (IOException ignored) {
                }
            }
            if (b == -1) {
                if (lineBuf.size() > 0) {
                    String line = decodeLine(lineBuf.toByteArray(), firstLine);
                    firstLine = false;
                    lineBuf.reset();
                    if (line.length() > 0) {
                        if (line.charAt(0) != ':') {
                            if (line.startsWith("event:")) {
                                currentEvent = line.substring(6).trim();
                            } else if (line.startsWith("data:")) {
                                String value = line.startsWith("data: ") ? line.substring(6) : line.substring(5);
                                if (hasData) {
                                    dataBuf.append('\n');
                                }
                                dataBuf.append(value);
                                hasData = true;
                            }
                        }
                    }
                }
                if (hasData) {
                    listener.onEvent(currentEvent, dataBuf.toString());
                }
                return;
            }
            if (b == '\n') {
                byte[] raw = lineBuf.toByteArray();
                lineBuf.reset();
                int len = raw.length;
                if (len > 0 && raw[len - 1] == '\r') {
                    len--;
                }
                if (len == 0) {
                    firstLine = false;
                    if (hasData) {
                        listener.onEvent(currentEvent, dataBuf.toString());
                        dataBuf.setLength(0);
                        hasData = false;
                    }
                    currentEvent = null;
                } else {
                    String line = decodeLine(raw, len, firstLine);
                    firstLine = false;
                    if (line.length() > 0 && line.charAt(0) != ':') {
                        if (line.startsWith("event:")) {
                            currentEvent = line.substring(6).trim();
                        } else if (line.startsWith("data:")) {
                            String value = line.startsWith("data: ") ? line.substring(6) : line.substring(5);
                            if (hasData) {
                                dataBuf.append('\n');
                            }
                            dataBuf.append(value);
                            hasData = true;
                        }
                    }
                }
            } else {
                if (lineBuf.size() < MAX_LINE_BYTES) {
                    lineBuf.write(b);
                }
            }
        }
    }

    private void parseNdjsonStream(InputStream bodyStream,
                                  Socket socket,
                                  SseListener listener,
                                  CancelToken cancelToken) throws IOException {
        ByteArrayOutputStream lineBuf = new ByteArrayOutputStream(256);
        boolean firstLine = true;
        boolean idleTimeoutApplied = false;

        while (true) {
            if (cancelToken != null && cancelToken.isCancelled()) {
                return;
            }
            int b = bodyStream.read();
            if (!idleTimeoutApplied && b != -1) {
                idleTimeoutApplied = true;
                try {
                    socket.setSoTimeout(DEFAULT_STREAM_IDLE_TIMEOUT_MS);
                } catch (IOException ignored) {
                }
            }
            if (b == -1) {
                if (lineBuf.size() > 0) {
                    String line = decodeLine(lineBuf.toByteArray(), firstLine).trim();
                    if (line.length() > 0) {
                        listener.onEvent(null, line);
                    }
                }
                return;
            }
            if (b == '\n') {
                byte[] raw = lineBuf.toByteArray();
                lineBuf.reset();
                int len = raw.length;
                if (len > 0 && raw[len - 1] == '\r') {
                    len--;
                }
                if (len > 0) {
                    String line = decodeLine(raw, len, firstLine).trim();
                    firstLine = false;
                    if (line.length() > 0) {
                        listener.onEvent(null, line);
                    }
                } else {
                    firstLine = false;
                }
            } else {
                if (lineBuf.size() < MAX_LINE_BYTES) {
                    lineBuf.write(b);
                }
            }
        }
    }

    private static String decodeLine(byte[] raw, boolean checkBom) throws IOException {
        return decodeLine(raw, raw.length, checkBom);
    }

    private static String decodeLine(byte[] raw, int len, boolean checkBom) throws IOException {
        int offset = 0;
        if (checkBom && len >= 3
                && (raw[0] & 0xFF) == 0xEF
                && (raw[1] & 0xFF) == 0xBB
                && (raw[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        return new String(raw, offset, len - offset, "UTF-8");
    }

    // Old Linux resends SYN after about 3 s, so a shorter wait is enough to move on.
    private static final int FIRST_ADDRESS_CONNECT_TIMEOUT_MS = 5000;

    /** Returns at most two addresses: the first, and the first of the other IP family. */
    static InetAddress[] pickAddresses(InetAddress[] all) {
        if (all.length <= 1) {
            return all;
        }
        InetAddress first = all[0];
        InetAddress second = null;
        for (int i = 1; i < all.length; i++) {
            if (first instanceof Inet4Address != all[i] instanceof Inet4Address) {
                second = all[i];
                break;
            }
        }
        if (second == null) {
            second = all[1];
        }
        return new InetAddress[]{first, second};
    }

    static Socket connectAny(InetAddress[] addresses, int port, int connectTimeoutMs) throws IOException {
        IOException last = null;
        for (int i = 0; i < addresses.length; i++) {
            boolean isLast = i == addresses.length - 1;
            int timeout = isLast
                    ? connectTimeoutMs
                    : Math.min(connectTimeoutMs, FIRST_ADDRESS_CONNECT_TIMEOUT_MS);
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(addresses[i], port), timeout);
                return socket;
            } catch (IOException e) {
                closeQuietly(socket);
                last = e;
            }
        }
        if (last == null) {
            last = new IOException("No address to connect to");
        }
        throw last;
    }

    private Socket openConnectedSocket(ParsedUrl parsed,
                                       int connectTimeoutMs,
                                       int readTimeoutMs) throws IOException {
        Socket rawSocket = null;
        boolean success = false;
        try {
            InetAddress[] candidates = pickAddresses(InetAddress.getAllByName(parsed.connectHost));
            rawSocket = connectAny(candidates, parsed.port, connectTimeoutMs);
            rawSocket.setSoTimeout(readTimeoutMs);

            if (!parsed.isHttps) {
                success = true;
                return rawSocket;
            }

            SSLSocketFactory factory = createSslSocketFactory();
            SSLSocket sslSocket = (SSLSocket) factory.createSocket(
                    rawSocket, parsed.connectHost, parsed.port, true);
            sslSocket.setSoTimeout(readTimeoutMs);
            configureSni(sslSocket, parsed.connectHost);
            sslSocket.startHandshake();

            SSLSession session = sslSocket.getSession();
            HostnameVerifier verifier = HttpsURLConnection.getDefaultHostnameVerifier();
            if (verifier == null || !verifier.verify(parsed.connectHost, session)) {
                closeQuietly(sslSocket);
                throw new SSLPeerUnverifiedException(
                        "Hostname verification failed for " + parsed.connectHost);
            }
            success = true;
            return sslSocket;
        } finally {
            if (!success) {
                closeQuietly(rawSocket);
            }
        }
    }

    private SSLSocketFactory createSslSocketFactory() throws IOException {
        try {
            if (Build.VERSION.SDK_INT >= 16
                    && Build.VERSION.SDK_INT < 20
                    && forceTls12OnApi16) {
                SSLSocketFactory api16Factory = Api16Tls12SocketFactory.create(trustManager);
                if (api16Factory != null) {
                    return api16Factory;
                }
            }
            SSLContext sslContext = SSLContext.getInstance("TLS");
            if (trustManager != null) {
                sslContext.init(null, new TrustManager[]{trustManager}, null);
            } else {
                sslContext.init(null, null, null);
            }
            return sslContext.getSocketFactory();
        } catch (Exception e) {
            throw new IOException("Failed to initialize SSLSocketFactory: " + e.getMessage());
        }
    }

    private static void configureSni(SSLSocket sslSocket, String host) {
        if (host == null || host.length() == 0 || isIpLiteral(host)) {
            return;
        }
        // API 24+: SSLParameters.setServerNames(List<SNIServerName>) via reflection
        // to avoid direct API 24 class linkage on API 9 Dalvik.
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Class<?> sniClass = Class.forName("javax.net.ssl.SNIHostName");
                Object sniHostName = sniClass.getConstructor(String.class).newInstance(host);
                List<?> serverNames = Collections.singletonList(sniHostName);
                SSLParameters params = sslSocket.getSSLParameters();
                Method setServerNames = SSLParameters.class.getMethod("setServerNames", List.class);
                setServerNames.invoke(params, serverNames);
                sslSocket.setSSLParameters(params);
                return;
            } catch (Throwable ignored) {
                // Fall through to setHostname reflection
            }
        }
        try {
            Method setHostname = sslSocket.getClass().getMethod("setHostname", String.class);
            setHostname.invoke(sslSocket, host);
        } catch (Throwable ignored) {
        }
    }

    private void writeHttpRequest(OutputStream out,
                                  String method,
                                  ParsedUrl parsed,
                                  Map<String, String> headers,
                                  String jsonBody,
                                  String defaultAccept) throws IOException {
        StringBuilder sb = new StringBuilder();
        String effectiveMethod = method != null ? method.toUpperCase(Locale.US) : "GET";
        sb.append(effectiveMethod).append(' ').append(parsed.pathAndQuery).append(" HTTP/1.1\r\n");
        sb.append("Host: ").append(parsed.hostHeader).append("\r\n");
        sb.append("Connection: close\r\n");

        boolean hasAcceptEncoding = false;
        boolean hasAccept = false;
        boolean hasContentType = false;
        boolean hasUserAgent = false;

        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String k = entry.getKey();
                String v = entry.getValue();
                if (k == null || v == null) {
                    continue;
                }
                String lower = k.toLowerCase(Locale.US);
                if ("host".equals(lower) || "connection".equals(lower) || "content-length".equals(lower)) {
                    continue;
                }
                if ("accept-encoding".equals(lower)) {
                    hasAcceptEncoding = true;
                } else if ("accept".equals(lower)) {
                    hasAccept = true;
                } else if ("content-type".equals(lower)) {
                    hasContentType = true;
                } else if ("user-agent".equals(lower)) {
                    hasUserAgent = true;
                }
                sb.append(sanitizeHeaderValue(k)).append(": ").append(sanitizeHeaderValue(v)).append("\r\n");
            }
        }

        if (!hasAcceptEncoding) {
            sb.append("Accept-Encoding: identity\r\n");
        }
        if (!hasAccept && defaultAccept != null) {
            sb.append("Accept: ").append(defaultAccept).append("\r\n");
        }
        if (!hasUserAgent) {
            sb.append("User-Agent: HauntChat/")
                    .append(io.github.drawerdev.aichat.BuildConfig.VERSION_NAME).append("\r\n");
        }

        byte[] bodyBytes = null;
        if (jsonBody != null) {
            bodyBytes = jsonBody.getBytes("UTF-8");
            if (!hasContentType) {
                sb.append("Content-Type: application/json; charset=UTF-8\r\n");
            }
            sb.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
        } else if ("POST".equals(effectiveMethod) || "PUT".equals(effectiveMethod)) {
            sb.append("Content-Length: 0\r\n");
        }

        sb.append("\r\n");
        out.write(sb.toString().getBytes("UTF-8"));
        if (bodyBytes != null && bodyBytes.length > 0) {
            out.write(bodyBytes);
        }
        out.flush();
    }

    private static String sanitizeHeaderValue(String s) {
        return s.replace("\r", "").replace("\n", "");
    }

    private ResponseHead readResponseHead(InputStream in) throws IOException {
        while (true) {
            String statusLine = readAsciiHeaderLine(in);
            if (statusLine == null) {
                throw new EOFException("Unexpected EOF while reading HTTP status line");
            }
            if (statusLine.length() == 0) {
                continue;
            }
            int statusCode = parseStatusCode(statusLine);
            Map<String, String> headers = new LinkedHashMap<String, String>();
            while (true) {
                String headerLine = readAsciiHeaderLine(in);
                if (headerLine == null || headerLine.length() == 0) {
                    break;
                }
                int colon = headerLine.indexOf(':');
                if (colon > 0) {
                    String name = headerLine.substring(0, colon).trim();
                    String value = headerLine.substring(colon + 1).trim();
                    String existing = null;
                    String existingKey = null;
                    for (String k : headers.keySet()) {
                        if (k.equalsIgnoreCase(name)) {
                            existingKey = k;
                            existing = headers.get(k);
                            break;
                        }
                    }
                    if (existingKey != null && existing != null) {
                        headers.put(existingKey, existing + ", " + value);
                    } else {
                        headers.put(name, value);
                    }
                }
            }
            if (statusCode == 100 || statusCode == 102 || statusCode == 103) {
                continue;
            }
            return new ResponseHead(statusCode, headers);
        }
    }

    private static int parseStatusCode(String statusLine) throws IOException {
        // Format: HTTP/1.1 200 OK
        int firstSpace = statusLine.indexOf(' ');
        if (firstSpace < 0) {
            throw new IOException("Malformed HTTP status line: " + statusLine);
        }
        int start = firstSpace + 1;
        while (start < statusLine.length() && statusLine.charAt(start) == ' ') {
            start++;
        }
        int end = statusLine.indexOf(' ', start);
        if (end < 0) {
            end = statusLine.length();
        }
        try {
            return Integer.parseInt(statusLine.substring(start, end));
        } catch (NumberFormatException e) {
            throw new IOException("Invalid HTTP status code in line: " + statusLine);
        }
    }

    private static String readAsciiHeaderLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        while (true) {
            int b = in.read();
            if (b == -1) {
                if (buf.size() == 0) {
                    return null;
                }
                break;
            }
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                if (buf.size() >= MAX_LINE_BYTES) {
                    throw new IOException("HTTP header line too long");
                }
                buf.write(b);
            }
        }
        return new String(buf.toByteArray(), "UTF-8");
    }

    private static InputStream wrapBodyStream(InputStream in, ResponseHead head, String method) throws IOException {
        if ("HEAD".equalsIgnoreCase(method) || head.statusCode == 204 || head.statusCode == 304) {
            return new FixedLengthInputStream(in, 0);
        }

        String transferEncoding = head.getHeader("Transfer-Encoding");
        InputStream stream = in;
        boolean knownEmpty = "HEAD".equalsIgnoreCase(method)
                || head.statusCode == 204
                || head.statusCode == 304;
        if (transferEncoding != null
                && transferEncoding.toLowerCase(Locale.US).contains("chunked")) {
            head.framing = new ChunkedInputStream(in);
            stream = head.framing;
        } else {
            String contentLengthStr = head.getHeader("Content-Length");
            if (contentLengthStr != null) {
                try {
                    long len = Long.parseLong(contentLengthStr.trim());
                    if (len == 0) {
                        knownEmpty = true;
                    }
                    if (len >= 0) {
                        head.framing = new FixedLengthInputStream(in, len);
                        stream = head.framing;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }

        if (knownEmpty) {
            return new ByteArrayInputStream(new byte[0]);
        }

        String contentEncoding = head.getHeader("Content-Encoding");
        if (contentEncoding != null
                && contentEncoding.toLowerCase(Locale.US).contains("gzip")) {
            PushbackInputStream pb = new PushbackInputStream(stream, 1);
            int first = pb.read();
            if (first == -1) {
                return new ByteArrayInputStream(new byte[0]);
            }
            pb.unread(first);
            stream = new GZIPInputStream(pb);
        }
        return stream;
    }

    private static byte[] readAllBytes(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1024);
        byte[] buf = new byte[IO_BUFFER_SIZE];
        int total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            int toWrite = Math.min(read, maxBytes - total);
            if (toWrite > 0) {
                out.write(buf, 0, toWrite);
                total += toWrite;
            }
            if (total >= maxBytes) {
                break;
            }
        }
        return out.toByteArray();
    }

    private ParsedUrl parseAndValidateUrl(String urlStr) throws IOException {
        if (urlStr == null || urlStr.trim().length() == 0) {
            throw new IOException("Empty URL");
        }
        URL url = new URL(urlStr.trim());
        if (url.getUserInfo() != null) {
            throw new IOException("User info in URL is not permitted");
        }
        String protocol = url.getProtocol() != null ? url.getProtocol().toLowerCase(Locale.US) : "";
        boolean isHttps;
        if ("https".equals(protocol)) {
            isHttps = true;
        } else if ("http".equals(protocol)) {
            isHttps = false;
        } else {
            throw new IOException("Unsupported URL scheme: " + protocol);
        }

        String rawHost = url.getHost();
        if (rawHost == null || rawHost.length() == 0) {
            throw new IOException("Missing host in URL");
        }
        String connectHost = normalizeHost(rawHost);

        if (!isHttps && !isLocalOrAllowedHttpHost(connectHost, allowedProxyHost)) {
            throw new IOException("Cleartext HTTP blocked for non-local host: " + connectHost);
        }

        int port = url.getPort();
        if (port == -1) {
            port = isHttps ? 443 : 80;
        }

        String hostHeader;
        if (connectHost.indexOf(':') >= 0) {
            hostHeader = "[" + connectHost + "]";
        } else {
            hostHeader = connectHost;
        }
        boolean defaultPort = (isHttps && port == 443) || (!isHttps && port == 80);
        if (!defaultPort) {
            hostHeader = hostHeader + ":" + port;
        }

        String file = url.getFile();
        if (file == null || file.length() == 0) {
            file = "/";
        }

        return new ParsedUrl(isHttps, connectHost, port, hostHeader, file);
    }

    public static String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String h = host.trim();
        if (h.startsWith("[") && h.endsWith("]") && h.length() >= 2) {
            h = h.substring(1, h.length() - 1);
        }
        return h;
    }

    public static boolean isLocalOrAllowedHttpHost(String host, String allowedProxyHost) {
        if (host == null || host.length() == 0) {
            return false;
        }
        String normalized = normalizeHost(host);
        if (isLocalAddress(normalized)) {
            return true;
        }
        return allowedProxyHost != null
                && allowedProxyHost.length() > 0
                && normalized.equalsIgnoreCase(normalizeHost(allowedProxyHost));
    }

    public static boolean isLocalAddress(String host) {
        if (host == null || host.length() == 0) {
            return false;
        }
        String h = normalizeHost(host).toLowerCase(Locale.US);
        if ("localhost".equals(h) || "::1".equals(h) || h.endsWith(".local")) {
            return true;
        }
        int[] octets = parseIpv4(h);
        if (octets == null) {
            return false;
        }
        int a = octets[0];
        int b = octets[1];
        if (a == 127) {
            return true;
        }
        if (a == 10) {
            return true;
        }
        if (a == 172 && b >= 16 && b <= 31) {
            return true;
        }
        if (a == 192 && b == 168) {
            return true;
        }
        return false;
    }

    private static boolean isIpLiteral(String host) {
        if (host == null) {
            return false;
        }
        return parseIpv4(host) != null || host.indexOf(':') >= 0;
    }

    private static int[] parseIpv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.length() == 0 || p.length() > 3) {
                return null;
            }
            for (int j = 0; j < p.length(); j++) {
                char c = p.charAt(j);
                if (c < '0' || c > '9') {
                    return null;
                }
            }
            int val = Integer.parseInt(p);
            if (val < 0 || val > 255) {
                return null;
            }
            out[i] = val;
        }
        return out;
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static final class ParsedUrl {
        final boolean isHttps;
        final String connectHost;
        final int port;
        final String hostHeader;
        final String pathAndQuery;

        ParsedUrl(boolean isHttps, String connectHost, int port, String hostHeader, String pathAndQuery) {
            this.isHttps = isHttps;
            this.connectHost = connectHost;
            this.port = port;
            this.hostHeader = hostHeader;
            this.pathAndQuery = pathAndQuery;
        }
    }

    private static final class ResponseHead {
        final int statusCode;
        final Map<String, String> headers;
        /** The body's length framing; null when the body ends only when the connection closes. */
        FramedInputStream framing;

        ResponseHead(int statusCode, Map<String, String> headers) {
            this.statusCode = statusCode;
            this.headers = headers;
        }

        String getHeader(String name) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (name.equalsIgnoreCase(entry.getKey())) {
                    return entry.getValue();
                }
            }
            return null;
        }
    }

    /** A body whose end is announced by the sender, so a connection closed early can be told apart. */
    private abstract static class FramedInputStream extends FilterInputStream {
        /** Set when the connection ended before the announced end; reads still return -1. */
        boolean truncated;

        FramedInputStream(InputStream in) {
            super(in);
        }
    }

    private static final class FixedLengthInputStream extends FramedInputStream {
        private long remaining;

        FixedLengthInputStream(InputStream in, long contentLength) {
            super(in);
            this.remaining = contentLength;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int b = in.read();
            if (b != -1) {
                remaining--;
            } else {
                truncated = true;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int toRead = (int) Math.min(len, remaining);
            int n = in.read(b, off, toRead);
            if (n > 0) {
                remaining -= n;
            } else if (n == -1) {
                truncated = true;
            }
            return n;
        }
    }

    private static final class ChunkedInputStream extends FramedInputStream {
        private int chunkRemaining = 0;
        private boolean eof = false;
        private boolean needCrLfAfterChunk = false;

        ChunkedInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            if (eof) {
                return -1;
            }
            if (chunkRemaining <= 0) {
                if (!readNextChunkSize()) {
                    return -1;
                }
            }
            int b = in.read();
            if (b == -1) {
                eof = true;
                truncated = true;
                return -1;
            }
            chunkRemaining--;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (eof) {
                return -1;
            }
            if (len == 0) {
                return 0;
            }
            if (chunkRemaining <= 0) {
                if (!readNextChunkSize()) {
                    return -1;
                }
            }
            int toRead = Math.min(len, chunkRemaining);
            int n = in.read(b, off, toRead);
            if (n == -1) {
                eof = true;
                truncated = true;
                return -1;
            }
            chunkRemaining -= n;
            return n;
        }

        private boolean readNextChunkSize() throws IOException {
            if (needCrLfAfterChunk) {
                readAsciiHeaderLine(in);
                needCrLfAfterChunk = false;
            }
            String line;
            while (true) {
                line = readAsciiHeaderLine(in);
                if (line == null) {
                    eof = true;
                    truncated = true;
                    return false;
                }
                if (line.length() > 0) {
                    break;
                }
            }
            int semi = line.indexOf(';');
            String hex = (semi >= 0 ? line.substring(0, semi) : line).trim();
            try {
                chunkRemaining = Integer.parseInt(hex, 16);
            } catch (NumberFormatException e) {
                throw new IOException("Invalid chunk size: " + line);
            }
            if (chunkRemaining <= 0) {
                // Consume trailing headers until blank line
                while (true) {
                    String trailer = readAsciiHeaderLine(in);
                    if (trailer == null || trailer.length() == 0) {
                        break;
                    }
                }
                eof = true;
                return false;
            }
            needCrLfAfterChunk = true;
            return true;
        }
    }
}

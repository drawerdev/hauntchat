package io.github.drawerdev.aichat.onboarding;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;

/**
 * A small loopback receiver for the OAuth redirect (http://localhost:PORT/callback?code=..&state=..).
 * Accepts exactly one matching request, then stops. Never logs or echoes the request.
 */
public final class CallbackServer {
    public interface Listener {
        /** Called on the server thread; the caller posts to the main thread. */
        void onCode(String code);

        /** Called on the server thread when nothing arrived before the timeout. */
        void onTimeout();
    }

    private static final int MAX_REQUEST_LINE = 8192;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int ACCEPT_SLICE_MS = 500;

    private final String expectedState;
    private final Listener listener;
    private volatile String returnPageHtml =
            "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>HauntChat</title></head>"
                    + "<body><p>You can go back to HauntChat now.</p></body></html>";
    private final Object lock = new Object();
    private ServerSocket serverSocket;
    private volatile boolean stopped = false;

    public CallbackServer(String expectedState, Listener listener) {
        this(expectedState, listener, null);
    }

    public CallbackServer(String expectedState, Listener listener, String returnPageHtml) {
        this.expectedState = expectedState;
        this.listener = listener;
        if (returnPageHtml != null) {
            this.returnPageHtml = returnPageHtml;
        }
    }

    public void setReturnPageHtml(String html) {
        if (html != null) {
            this.returnPageHtml = html;
        }
    }

    /** Starts listening with a 30 minute timeout. Returns the port. */
    public int start() throws IOException {
        return start(30L * 60L * 1000L);
    }

    /** Binds 127.0.0.1 on a free port, starts a daemon thread and returns the port. */
    public int start(long timeoutMs) throws IOException {
        return start(0, timeoutMs);
    }

    /** Like {@link #start(long)} on the given port; 0 means any free port. */
    public int start(int port, final long timeoutMs) throws IOException {
        final ServerSocket ss = new ServerSocket();
        try {
            // Lets the same port be bound again soon after the old process died.
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 1);
        } catch (IOException e) {
            try {
                ss.close();
            } catch (IOException ignored) {
                // nothing to do
            }
            throw e;
        }
        synchronized (lock) {
            serverSocket = ss;
        }
        final long deadline = System.currentTimeMillis() + timeoutMs;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                loop(ss, deadline);
            }
        }, "HauntChat-OAuthCallback");
        t.setDaemon(true);
        t.start();
        return ss.getLocalPort();
    }

    /** Closes everything; safe to call more than once. */
    public void stop() {
        stopped = true;
        ServerSocket ss;
        synchronized (lock) {
            ss = serverSocket;
            serverSocket = null;
        }
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
                // nothing to do
            }
        }
    }

    private void loop(ServerSocket ss, long deadline) {
        try {
            ss.setSoTimeout(ACCEPT_SLICE_MS);
        } catch (IOException e) {
            stop();
            return;
        }
        while (!stopped) {
            if (System.currentTimeMillis() >= deadline) {
                stop();
                if (listener != null) {
                    listener.onTimeout();
                }
                return;
            }
            Socket s;
            try {
                s = ss.accept();
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                return; // closed by stop()
            }
            String code = null;
            try {
                s.setSoTimeout(READ_TIMEOUT_MS);
                String line = readRequestLine(s.getInputStream());
                code = parseCallback(line, expectedState);
                OutputStream out = s.getOutputStream();
                if (code != null) {
                    byte[] body = returnPageHtml.getBytes("UTF-8");
                    String head = "HTTP/1.1 200 OK\r\n"
                            + "Content-Type: text/html; charset=utf-8\r\n"
                            + "Content-Length: " + body.length + "\r\n"
                            + "Connection: close\r\n\r\n";
                    out.write(head.getBytes("US-ASCII"));
                    out.write(body);
                } else {
                    out.write(("HTTP/1.1 404 Not Found\r\n"
                            + "Content-Length: 0\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
                }
                out.flush();
            } catch (IOException e) {
                // A broken or slow client. A code that was already read is still used: the
                // browser may have given up while the app was paused, after sending it.
            } finally {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // nothing to do
                }
            }
            if (code != null) {
                stop();
                if (listener != null) {
                    listener.onCode(code);
                }
                return;
            }
        }
    }

    private static String readRequestLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (buf.size() < MAX_REQUEST_LINE) {
            int b = in.read();
            if (b < 0 || b == '\n') {
                break;
            }
            buf.write(b);
        }
        return new String(buf.toByteArray(), "ISO-8859-1");
    }

    /**
     * Returns the code only for "GET /callback?...state=EXPECTED&code=CODE HTTP/1.x" with the
     * expected state and a non-empty code. Otherwise null.
     */
    public static String parseCallback(String requestLine, String expectedState) {
        if (requestLine == null || expectedState == null || expectedState.length() == 0) {
            return null;
        }
        String line = requestLine.trim();
        String[] parts = line.split(" +");
        if (parts.length < 2 || parts.length > 3 || !"GET".equals(parts[0])) {
            return null;
        }
        if (parts.length == 3 && !parts[2].startsWith("HTTP/")) {
            return null;
        }
        String target = parts[1];
        int q = target.indexOf('?');
        String path = q >= 0 ? target.substring(0, q) : target;
        String query = q >= 0 ? target.substring(q + 1) : "";
        if (!"/callback".equals(path)) {
            return null;
        }
        String state = null;
        String code = null;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = pair.substring(0, eq);
            String value;
            try {
                value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
            } catch (UnsupportedEncodingException e) {
                return null;
            } catch (IllegalArgumentException e) {
                return null;
            }
            if ("state".equals(name) && state == null) {
                state = value;
            } else if ("code".equals(name) && code == null) {
                code = value;
            }
        }
        if (state == null || !expectedState.equals(state) || code == null || code.length() == 0) {
            return null;
        }
        return code;
    }
}

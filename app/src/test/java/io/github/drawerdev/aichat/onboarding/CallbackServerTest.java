package io.github.drawerdev.aichat.onboarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class CallbackServerTest {
    @Test
    public void parseCorrect() {
        assertEquals("abc123", CallbackServer.parseCallback(
                "GET /callback?code=abc123&state=S1 HTTP/1.1", "S1"));
        assertEquals("a b", CallbackServer.parseCallback(
                "GET /callback?state=S1&code=a%20b HTTP/1.1\r", "S1"));
    }

    @Test
    public void parseExtraParamsAreIgnored() {
        assertEquals("c", CallbackServer.parseCallback(
                "GET /callback?x=1&code=c&state=S1&y=2 HTTP/1.1", "S1"));
    }

    @Test
    public void parseRejects() {
        assertNull(CallbackServer.parseCallback("GET /other?code=c&state=S1 HTTP/1.1", "S1"));
        assertNull(CallbackServer.parseCallback("GET /callback/x?code=c&state=S1 HTTP/1.1", "S1"));
        assertNull(CallbackServer.parseCallback("GET /callback?code=c&state=BAD HTTP/1.1", "S1"));
        assertNull(CallbackServer.parseCallback("GET /callback?state=S1 HTTP/1.1", "S1"));
        assertNull(CallbackServer.parseCallback("GET /callback?code=&state=S1 HTTP/1.1", "S1"));
        assertNull(CallbackServer.parseCallback("GET /callback?code=c HTTP/1.1", "S1"));
        assertNull(CallbackServer.parseCallback("GARBAGE", "S1"));
        assertNull(CallbackServer.parseCallback("", "S1"));
        assertNull(CallbackServer.parseCallback(null, "S1"));
        assertNull(CallbackServer.parseCallback("POST /callback?code=c&state=S1 HTTP/1.1", "S1"));
        assertNull(CallbackServer.parseCallback("GET /callback?code=c&state= HTTP/1.1", ""));
    }

    private static String request(int port, String line) throws Exception {
        Socket s = new Socket(InetAddress.getByName("127.0.0.1"), port);
        try {
            s.setSoTimeout(5000);
            OutputStream out = s.getOutputStream();
            out.write((line + "\r\nHost: localhost\r\n\r\n").getBytes("US-ASCII"));
            out.flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) >= 0) {
                buf.write(b);
            }
            return new String(buf.toByteArray(), "UTF-8");
        } finally {
            s.close();
        }
    }

    @Test
    public void serverIgnoresWrongRequestsThenAcceptsOnce() throws Exception {
        final CountDownLatch got = new CountDownLatch(1);
        final AtomicReference<String> code = new AtomicReference<String>();
        CallbackServer server = new CallbackServer("STATE", new CallbackServer.Listener() {
            @Override
            public void onCode(String c) {
                code.set(c);
                got.countDown();
            }

            @Override
            public void onTimeout() {
            }
        }, "<html>OK page</html>");
        int port = server.start();
        try {
            String r1 = request(port, "GET /nope?code=x&state=STATE HTTP/1.1");
            assertTrue(r1, r1.startsWith("HTTP/1.1 404"));
            String r2 = request(port, "GET /callback?code=x&state=WRONG HTTP/1.1");
            assertTrue(r2, r2.startsWith("HTTP/1.1 404"));
            String r3 = request(port, "GET /callback?code=thecode&state=STATE HTTP/1.1");
            assertTrue(r3, r3.startsWith("HTTP/1.1 200"));
            assertTrue(r3, r3.contains("text/html; charset=utf-8"));
            assertTrue(r3, r3.contains("<html>OK page</html>"));
            assertTrue(got.await(5, TimeUnit.SECONDS));
            assertEquals("thecode", code.get());
            Thread.sleep(200);
            try {
                new Socket(InetAddress.getByName("127.0.0.1"), port).close();
                throw new AssertionError("server should be closed");
            } catch (java.net.ConnectException expected) {
                // closed, as wanted
            }
        } finally {
            server.stop();
            server.stop();
        }
    }

    @Test
    public void timeoutIsReported() throws Exception {
        final CountDownLatch timedOut = new CountDownLatch(1);
        CallbackServer server = new CallbackServer("S", new CallbackServer.Listener() {
            @Override
            public void onCode(String c) {
            }

            @Override
            public void onTimeout() {
                timedOut.countDown();
            }
        });
        server.start(600);
        assertTrue(timedOut.await(5, TimeUnit.SECONDS));
        server.stop();
    }

    private static CallbackServer quietServer() {
        return new CallbackServer("S", new CallbackServer.Listener() {
            @Override
            public void onCode(String c) {
            }

            @Override
            public void onTimeout() {
            }
        });
    }

    @Test
    public void samePortCanBeBoundAgainAfterStop() throws Exception {
        CallbackServer first = quietServer();
        int port = first.start(0, 5000);
        first.stop();
        // Give the accept thread time to let go of the closed socket.
        Thread.sleep(700);
        CallbackServer second = quietServer();
        try {
            assertEquals(port, second.start(port, 5000));
        } finally {
            second.stop();
        }
    }

    @Test
    public void heldPortCannotBeBoundTwice() throws Exception {
        CallbackServer first = quietServer();
        CallbackServer second = quietServer();
        try {
            int port = first.start(0, 5000);
            try {
                second.start(port, 5000);
                throw new AssertionError("port is in use");
            } catch (java.io.IOException expected) {
                // as wanted
            }
        } finally {
            first.stop();
            second.stop();
        }
    }
}

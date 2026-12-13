package io.github.drawerdev.aichat.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.security.PublicKey;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;

import javax.net.ssl.X509TrustManager;

public class ConnectionSetupTest {

    /** Minimal X509Certificate; only identity matters. */
    private static final class FakeCert extends X509Certificate {
        final String name;

        FakeCert(String name) {
            this.name = name;
        }

        @Override public void checkValidity() { }
        @Override public void checkValidity(java.util.Date date) { }
        @Override public int getVersion() { return 3; }
        @Override public java.math.BigInteger getSerialNumber() { return java.math.BigInteger.ONE; }
        @Override public java.security.Principal getIssuerDN() { return null; }
        @Override public java.security.Principal getSubjectDN() { return null; }
        @Override public java.util.Date getNotBefore() { return null; }
        @Override public java.util.Date getNotAfter() { return null; }
        @Override public byte[] getTBSCertificate() throws CertificateEncodingException { return new byte[0]; }
        @Override public byte[] getSignature() { return new byte[0]; }
        @Override public String getSigAlgName() { return "none"; }
        @Override public String getSigAlgOID() { return "0"; }
        @Override public byte[] getSigAlgParams() { return null; }
        @Override public boolean[] getIssuerUniqueID() { return null; }
        @Override public boolean[] getSubjectUniqueID() { return null; }
        @Override public boolean[] getKeyUsage() { return null; }
        @Override public int getBasicConstraints() { return -1; }
        @Override public byte[] getEncoded() throws CertificateEncodingException { return new byte[0]; }
        @Override public void verify(PublicKey key) { }
        @Override public void verify(PublicKey key, String sigProvider) { }
        @Override public String toString() { return name; }
        @Override public PublicKey getPublicKey() { return null; }
        @Override public boolean hasUnsupportedCriticalExtension() { return false; }
        @Override public java.util.Set<String> getCriticalExtensionOIDs() { return null; }
        @Override public java.util.Set<String> getNonCriticalExtensionOIDs() { return null; }
        @Override public byte[] getExtensionValue(String oid) { return null; }
    }

    private static final class FakeTrustManager implements X509TrustManager {
        final X509Certificate[] issuers;
        final boolean trusts;
        int issuerCalls;

        FakeTrustManager(boolean trusts, X509Certificate... issuers) {
            this.trusts = trusts;
            this.issuers = issuers;
        }

        @Override public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            if (!trusts) {
                throw new CertificateException("fake: not trusted");
            }
        }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            if (!trusts) {
                throw new CertificateException("fake: not trusted");
            }
        }

        @Override public X509Certificate[] getAcceptedIssuers() {
            issuerCalls++;
            return issuers;
        }
    }

    @Test
    public void constructionDoesNotReadAcceptedIssuers() {
        FakeTrustManager sys = new FakeTrustManager(true, new FakeCert("s"));
        FakeTrustManager bundled = new FakeTrustManager(true, new FakeCert("b"));
        new BundledTrustManager(sys, bundled);
        assertEquals(0, sys.issuerCalls);
        assertEquals(0, bundled.issuerCalls);
    }

    @Test
    public void checkServerTrustedDoesNotReadAcceptedIssuers() throws Exception {
        FakeTrustManager sys = new FakeTrustManager(true, new FakeCert("s"));
        FakeTrustManager bundled = new FakeTrustManager(true, new FakeCert("b"));
        BundledTrustManager tm = new BundledTrustManager(sys, bundled);
        tm.checkServerTrusted(new X509Certificate[0], "RSA");
        assertEquals(0, sys.issuerCalls);
        assertEquals(0, bundled.issuerCalls);
    }

    @Test
    public void getAcceptedIssuersMergesOnceAndReturnsCopies() {
        X509Certificate s1 = new FakeCert("s1");
        X509Certificate b1 = new FakeCert("b1");
        X509Certificate b2 = new FakeCert("b2");
        FakeTrustManager sys = new FakeTrustManager(true, s1);
        FakeTrustManager bundled = new FakeTrustManager(true, b1, b2);
        BundledTrustManager tm = new BundledTrustManager(sys, bundled);

        X509Certificate[] first = tm.getAcceptedIssuers();
        assertArrayEquals(new X509Certificate[] {s1, b1, b2}, first);
        first[0] = null;
        X509Certificate[] second = tm.getAcceptedIssuers();
        assertArrayEquals(new X509Certificate[] {s1, b1, b2}, second);
        assertEquals(1, sys.issuerCalls);
        assertEquals(1, bundled.issuerCalls);
    }

    @Test
    public void bundledTrustsWhenSystemRejects() throws Exception {
        BundledTrustManager tm = new BundledTrustManager(
                new FakeTrustManager(false), new FakeTrustManager(true));
        tm.checkServerTrusted(new X509Certificate[0], "RSA");
        tm.checkClientTrusted(new X509Certificate[0], "RSA");
    }

    @Test
    public void rejectsWhenBothReject() {
        BundledTrustManager tm = new BundledTrustManager(
                new FakeTrustManager(false), new FakeTrustManager(false));
        try {
            tm.checkServerTrusted(new X509Certificate[0], "RSA");
            fail("expected CertificateException");
        } catch (CertificateException expected) {
            assertNotNull(expected.getMessage());
        }
        try {
            tm.checkClientTrusted(new X509Certificate[0], "RSA");
            fail("expected CertificateException");
        } catch (CertificateException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void autoRoutingByApiLevelAndProxyUrl() {
        String[] urls = {null, "", "   ", "http://192.168.0.2:8787"};
        boolean[] hasUrl = {false, false, false, true};
        for (int i = 0; i < urls.length; i++) {
            // API 21+ is always direct
            assertFalse(LlmDispatcher.autoUsesProxy(21, urls[i]));
            assertFalse(LlmDispatcher.autoUsesProxy(36, urls[i]));
            // API 20 and below: proxy only if a URL is set
            for (int sdk : new int[] {9, 10, 15, 16, 18, 20}) {
                assertEquals(hasUrl[i], LlmDispatcher.autoUsesProxy(sdk, urls[i]));
            }
        }
    }

    @Test
    public void handshakeRefusedDetection() {
        java.io.IOException a = new javax.net.ssl.SSLHandshakeException(
                "javax.net.ssl.SSLProtocolException: SSL handshake aborted: ssl=0x1: Failure in SSL library");
        assertTrue(ProxyMessages.isHandshakeRefused(a));
        assertTrue(ProxyMessages.isHandshakeRefused(new javax.net.ssl.SSLProtocolException(
                "SSL handshake aborted: ssl=0x1: Failure in SSL library, usually a protocol error")));
        assertTrue(ProxyMessages.isHandshakeRefused(new javax.net.ssl.SSLException(
                "SSL handshake terminated: ssl=0x1: Failure in SSL library; SSL_ERROR_ZERO_RETURN occurred")));
        assertFalse(ProxyMessages.isHandshakeRefused(new javax.net.ssl.SSLException(
                "Read error: ssl=0x1: I/O error during system call, Connection reset by peer")));
        javax.net.ssl.SSLHandshakeException c = new javax.net.ssl.SSLHandshakeException("bad");
        c.initCause(new CertificateException("expired"));
        assertFalse(ProxyMessages.isHandshakeRefused(c));
        javax.net.ssl.SSLHandshakeException d = new javax.net.ssl.SSLHandshakeException("bad");
        d.initCause(new java.security.cert.CertPathValidatorException("no anchor"));
        assertFalse(ProxyMessages.isHandshakeRefused(d));
        assertFalse(ProxyMessages.isHandshakeRefused(
                new javax.net.ssl.SSLPeerUnverifiedException("Hostname mismatch")));
        assertFalse(ProxyMessages.isHandshakeRefused(
                new java.net.SocketTimeoutException("SSL handshake timed out")));
        assertFalse(ProxyMessages.isHandshakeRefused(new java.net.ConnectException("refused")));
        assertFalse(ProxyMessages.isHandshakeRefused(null));
    }

    @Test
    public void relayNeededHintOnlyOnOldApiAndHandshake() {
        try {
            io.github.drawerdev.aichat.util.I18n.setLanguageMode(
                    io.github.drawerdev.aichat.util.I18n.LANG_EN);
            Throwable e = new javax.net.ssl.SSLHandshakeException("SSL handshake aborted");
            String hint = ProxyMessages.relayNeededHint();
            assertEquals(hint + "\nmsg", ProxyMessages.withRelayNeededHint("msg", e, 10));
            assertEquals(hint + "\nmsg", ProxyMessages.withRelayNeededHint("msg", e, 19));
            assertEquals("msg", ProxyMessages.withRelayNeededHint("msg", e, 21));
            assertEquals(hint, ProxyMessages.withRelayNeededHint(null, e, 10));
            assertEquals("msg", ProxyMessages.withRelayNeededHint(
                    "msg", new java.net.ConnectException("x"), 10));
        } finally {
            io.github.drawerdev.aichat.util.I18n.setLanguageMode(
                    io.github.drawerdev.aichat.util.I18n.LANG_AUTO);
        }
    }

    private static java.net.InetAddress v4(int last) throws java.io.IOException {
        return java.net.InetAddress.getByAddress(new byte[]{(byte) 192, 0, 2, (byte) last});
    }

    private static java.net.InetAddress v6(int last) throws java.io.IOException {
        byte[] b = new byte[16];
        b[0] = 0x20; b[1] = 0x01; b[2] = 0x0d; b[3] = (byte) 0xb8;
        b[15] = (byte) last;
        return java.net.InetAddress.getByAddress(b);
    }

    @Test
    public void pickAddresses_mixedOrders() throws Exception {
        java.net.InetAddress a6 = v6(1), b6 = v6(2), a4 = v4(1), b4 = v4(2);
        assertArrayEquals(new java.net.InetAddress[]{a6, a4},
                RawHttpClient.pickAddresses(new java.net.InetAddress[]{a6, b6, a4, b4}));
        assertArrayEquals(new java.net.InetAddress[]{a4, a6},
                RawHttpClient.pickAddresses(new java.net.InetAddress[]{a4, b4, a6}));
        assertArrayEquals(new java.net.InetAddress[]{a4, b4},
                RawHttpClient.pickAddresses(new java.net.InetAddress[]{a4, b4}));
        assertArrayEquals(new java.net.InetAddress[]{a4},
                RawHttpClient.pickAddresses(new java.net.InetAddress[]{a4}));
    }

    @Test
    public void connectAny_fallsBackToSecondAddress() throws Exception {
        java.net.ServerSocket server = new java.net.ServerSocket();
        java.net.Socket s = null;
        try {
            server.bind(new java.net.InetSocketAddress(
                    java.net.InetAddress.getByName("127.0.0.1"), 0));
            s = RawHttpClient.connectAny(new java.net.InetAddress[]{
                    java.net.InetAddress.getByName("127.0.0.2"),
                    java.net.InetAddress.getByName("127.0.0.1")}, server.getLocalPort(), 2000);
            assertEquals("127.0.0.1", s.getInetAddress().getHostAddress());
        } finally {
            if (s != null) s.close();
            server.close();
        }
    }

    @Test
    public void connectAny_allFailThrowsIOException() throws Exception {
        java.net.ServerSocket server = new java.net.ServerSocket();
        server.bind(new java.net.InetSocketAddress(java.net.InetAddress.getByName("127.0.0.1"), 0));
        int port = server.getLocalPort();
        server.close();
        try {
            RawHttpClient.connectAny(new java.net.InetAddress[]{
                    java.net.InetAddress.getByName("127.0.0.2"),
                    java.net.InetAddress.getByName("127.0.0.1")}, port, 2000).close();
            fail("expected IOException");
        } catch (java.io.IOException expected) {
            // ok
        }
    }
}

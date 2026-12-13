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
            // API 16-20: proxy only if a URL is set
            assertEquals(hasUrl[i], LlmDispatcher.autoUsesProxy(16, urls[i]));
            assertEquals(hasUrl[i], LlmDispatcher.autoUsesProxy(18, urls[i]));
            assertEquals(hasUrl[i], LlmDispatcher.autoUsesProxy(20, urls[i]));
            // API 15 and below: always proxy
            assertTrue(LlmDispatcher.autoUsesProxy(9, urls[i]));
            assertTrue(LlmDispatcher.autoUsesProxy(15, urls[i]));
        }
    }
}

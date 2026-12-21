package io.github.drawerdev.aichat.onboarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.security.SecureRandom;

public class PkceTest {
    private static final String RFC_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String RFC_CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    @Test
    public void rfc7636AppendixBChallenge() {
        assertEquals(RFC_CHALLENGE, Pkce.codeChallengeS256(RFC_VERIFIER));
    }

    @Test
    public void rfc7636AppendixBOctets() {
        int[] octets = {116, 24, 223, 180, 151, 153, 224, 37, 79, 250, 96, 125, 216, 173, 187, 186,
                22, 212, 37, 77, 105, 214, 191, 240, 91, 88, 5, 88, 83, 132, 141, 121};
        byte[] b = new byte[octets.length];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) octets[i];
        }
        assertEquals(RFC_VERIFIER, Pkce.base64Url(b));
    }

    @Test
    public void base64UrlHasNoPaddingAndUsesUrlAlphabet() {
        assertEquals("", Pkce.base64Url(new byte[0]));
        assertEquals("Zg", Pkce.base64Url("f".getBytes()));
        assertEquals("Zm8", Pkce.base64Url("fo".getBytes()));
        assertEquals("Zm9v", Pkce.base64Url("foo".getBytes()));
        assertEquals("-_8", Pkce.base64Url(new byte[] {(byte) 0xfb, (byte) 0xff}));
    }

    @Test
    public void verifierAndStateLengthsAndAlphabet() {
        SecureRandom rnd = new SecureRandom();
        String v = Pkce.newCodeVerifier(rnd);
        String s = Pkce.newState(rnd);
        assertEquals(43, v.length());
        assertEquals(22, s.length());
        assertTrue(v.matches("[A-Za-z0-9_-]+"));
        assertTrue(s.matches("[A-Za-z0-9_-]+"));
        assertFalse(v.equals(Pkce.newCodeVerifier(rnd)));
    }
}

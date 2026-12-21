package io.github.drawerdev.aichat.onboarding;

import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/** PKCE (RFC 7636) helpers: code verifier, state and the S256 code challenge. */
public final class Pkce {
    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    private Pkce() {}

    /** 32 random bytes as base64url without padding (43 characters). */
    public static String newCodeVerifier(SecureRandom rnd) {
        return randomBase64Url(rnd, 32);
    }

    /** 16 random bytes as base64url without padding. */
    public static String newState(SecureRandom rnd) {
        return randomBase64Url(rnd, 16);
    }

    /** BASE64URL(SHA-256(ASCII(verifier))) without padding. */
    public static String codeChallengeS256(String verifier) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return base64Url(md.digest(verifier.getBytes("US-ASCII")));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("US-ASCII is not available");
        }
    }

    /** Base64url (alphabet A-Z a-z 0-9 - _), no padding. */
    public static String base64Url(byte[] data) {
        StringBuilder sb = new StringBuilder((data.length * 4 + 2) / 3);
        int i = 0;
        while (i + 3 <= data.length) {
            int n = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8) | (data[i + 2] & 0xff);
            sb.append(ALPHABET[(n >> 18) & 63]).append(ALPHABET[(n >> 12) & 63])
                    .append(ALPHABET[(n >> 6) & 63]).append(ALPHABET[n & 63]);
            i += 3;
        }
        int rest = data.length - i;
        if (rest == 1) {
            int n = (data[i] & 0xff) << 16;
            sb.append(ALPHABET[(n >> 18) & 63]).append(ALPHABET[(n >> 12) & 63]);
        } else if (rest == 2) {
            int n = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8);
            sb.append(ALPHABET[(n >> 18) & 63]).append(ALPHABET[(n >> 12) & 63])
                    .append(ALPHABET[(n >> 6) & 63]);
        }
        return sb.toString();
    }

    private static String randomBase64Url(SecureRandom rnd, int bytes) {
        byte[] b = new byte[bytes];
        rnd.nextBytes(b);
        return base64Url(b);
    }
}

package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.Key;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

@TargetApi(23)
public final class Api23KeyStoreWrapper {
    private static final String ANDROID_KEY_STORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;

    private Api23KeyStoreWrapper() {}

    public static String encrypt(String alias, String plainText) {
        if (plainText == null) {
            return null;
        }
        if (alias == null || alias.length() == 0) {
            throw new IllegalArgumentException("alias must not be empty");
        }
        try {
            SecretKey secretKey = getOrCreateSecretKey(alias);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey);
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length == 0 || iv.length > 255) {
                throw new IllegalStateException("Unexpected GCM IV length");
            }
            byte[] encrypted = cipher.doFinal(plainText.getBytes("UTF-8"));
            byte[] combined = new byte[1 + iv.length + encrypted.length];
            combined[0] = (byte) iv.length;
            System.arraycopy(iv, 0, combined, 1, iv.length);
            System.arraycopy(encrypted, 0, combined, 1 + iv.length, encrypted.length);
            return Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("KeyStore encryption failed", e);
        }
    }

    public static String decrypt(String alias, String cipherText) {
        if (cipherText == null) {
            return null;
        }
        if (alias == null || alias.length() == 0) {
            throw new IllegalArgumentException("alias must not be empty");
        }
        try {
            byte[] combined = Base64.decode(cipherText, Base64.DEFAULT);
            if (combined.length < 3) {
                throw new IllegalArgumentException("Ciphertext too short");
            }
            int ivLen = combined[0] & 0xFF;
            if (ivLen == 0 || 1 + ivLen >= combined.length) {
                throw new IllegalArgumentException("Invalid IV length in ciphertext");
            }
            byte[] iv = new byte[ivLen];
            System.arraycopy(combined, 1, iv, 0, ivLen);
            int encLen = combined.length - 1 - ivLen;
            byte[] encrypted = new byte[encLen];
            System.arraycopy(combined, 1 + ivLen, encrypted, 0, encLen);

            SecretKey secretKey = getExistingSecretKey(alias);
            if (secretKey == null) {
                throw new IllegalStateException("KeyStore key missing for alias: " + alias);
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_BITS, iv);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec);
            byte[] plain = cipher.doFinal(encrypted);
            return new String(plain, "UTF-8");
        } catch (Exception e) {
            throw new IllegalStateException("KeyStore decryption failed", e);
        }
    }

    private static SecretKey getExistingSecretKey(String alias) throws Exception {
        KeyStore keyStore = KeyStore.getInstance(ANDROID_KEY_STORE);
        keyStore.load(null);
        Key key = keyStore.getKey(alias, null);
        if (key instanceof SecretKey) {
            return (SecretKey) key;
        }
        return null;
    }

    private static SecretKey getOrCreateSecretKey(String alias) throws Exception {
        SecretKey existing = getExistingSecretKey(alias);
        if (existing != null) {
            return existing;
        }
        KeyGenerator keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build();
        keyGenerator.init(spec);
        return keyGenerator.generateKey();
    }
}

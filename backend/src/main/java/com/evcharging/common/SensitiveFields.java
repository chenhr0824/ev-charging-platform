package com.evcharging.common;

import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

@Component
public final class SensitiveFields {
    private static final int KEY_LENGTH = 32;
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final String encryptionKey;
    private final String hmacKey;

    public SensitiveFields() {
        this.encryptionKey = System.getenv("EV_PII_ENCRYPTION_KEY");
        this.hmacKey = System.getenv("EV_PII_HMAC_KEY");
    }

    public void requireKeys() {
        decodeKey(encryptionKey, "EV_PII_ENCRYPTION_KEY");
        decodeKey(hmacKey, "EV_PII_HMAC_KEY");
    }

    public byte[] encrypt(String plaintext) {
        Objects.requireNonNull(plaintext, "plaintext");
        byte[] nonce = new byte[NONCE_LENGTH];
        random.nextBytes(nonce);
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(decodeKey(encryptionKey, "EV_PII_ENCRYPTION_KEY"), "AES"),
                    new GCMParameterSpec(TAG_BITS, nonce));
            byte[] ciphertextAndTag = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(NONCE_LENGTH + ciphertextAndTag.length)
                    .put(nonce).put(ciphertextAndTag).array();
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Unable to encrypt sensitive field", failure);
        }
    }

    public String decrypt(byte[] encryptedValue) {
        Objects.requireNonNull(encryptedValue, "encryptedValue");
        if (encryptedValue.length < NONCE_LENGTH + TAG_BITS / 8) {
            throw new IllegalArgumentException("Encrypted sensitive field is truncated");
        }
        try {
            var input = ByteBuffer.wrap(encryptedValue);
            byte[] nonce = new byte[NONCE_LENGTH];
            input.get(nonce);
            byte[] ciphertextAndTag = new byte[input.remaining()];
            input.get(ciphertextAndTag);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(decodeKey(encryptionKey, "EV_PII_ENCRYPTION_KEY"), "AES"),
                    new GCMParameterSpec(TAG_BITS, nonce));
            return new String(cipher.doFinal(ciphertextAndTag), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Unable to decrypt sensitive field", failure);
        }
    }

    public String hmac(String value) {
        Objects.requireNonNull(value, "value");
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(decodeKey(hmacKey, "EV_PII_HMAC_KEY"), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Unable to create sensitive field lookup value", failure);
        }
    }

    private static byte[] decodeKey(String configuredKey, String property) {
        if (configuredKey == null || configuredKey.isBlank()) {
            throw new IllegalStateException(property + " must be set to a Base64-encoded 32-byte key");
        }
        final byte[] key;
        try {
            key = Base64.getDecoder().decode(configuredKey.trim());
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException(property + " must be set to a Base64-encoded 32-byte key", failure);
        }
        if (key.length != KEY_LENGTH) {
            throw new IllegalStateException(property + " must decode to exactly 32 bytes");
        }
        return key;
    }
}

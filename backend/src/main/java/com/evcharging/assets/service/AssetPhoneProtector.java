package com.evcharging.assets.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AssetPhoneProtector {
    private final String encodedKey;
    private final SecureRandom random = new SecureRandom();

    public AssetPhoneProtector(@Value("${assets.phone-key:}") String encodedKey) {
        this.encodedKey = encodedKey;
    }

    /** Keeps ciphertext and display mask paired. Keys are configured outside source control. */
    public void apply(Map<String, Object> columns, Object phone) {
        if (phone == null) {
            columns.put("contact_phone_cipher", null);
            columns.put("contact_phone_mask", null);
            return;
        }
        if (!(phone instanceof String value) || value.length() > 32
                || !value.matches("[+0-9][0-9 ()-]{5,31}")) {
            throw new AssetException(400, "VALIDATION_ERROR", "联系电话格式不合法");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException failure) {
            throw new AssetException(503, "ENCRYPTION_UNAVAILABLE", "联系电话加密配置不可用");
        }
        if (key.length != 32) {
            throw new AssetException(503, "ENCRYPTION_UNAVAILABLE", "请配置联系电话加密密钥");
        }
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            columns.put("contact_phone_cipher", ByteBuffer.allocate(nonce.length + encrypted.length)
                    .put(nonce).put(encrypted).array());
            columns.put("contact_phone_mask", value.substring(0, 3) + "****" + value.substring(value.length() - 2));
        } catch (GeneralSecurityException failure) {
            throw new AssetException(503, "ENCRYPTION_UNAVAILABLE", "联系电话加密暂不可用");
        }
    }
}

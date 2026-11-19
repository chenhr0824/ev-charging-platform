package com.evcharging.assets;

import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssetPhoneProtectorTest {
    @Test
    void encryptsWithFreshNonceAndPairedMask() throws Exception {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        var protector = new AssetPhoneProtector(Base64.getEncoder().encodeToString(key));
        Map<String, Object> first = new LinkedHashMap<>();
        Map<String, Object> second = new LinkedHashMap<>();
        protector.apply(first, "13812345678");
        protector.apply(second, "13812345678");
        assertEquals("138****78", first.get("contact_phone_mask"));
        byte[] encrypted = (byte[]) first.get("contact_phone_cipher");
        assertFalse(Arrays.equals(encrypted, (byte[]) second.get("contact_phone_cipher")));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(encrypted, 0, 12)));
        assertEquals("13812345678", new String(cipher.doFinal(
                Arrays.copyOfRange(encrypted, 12, encrypted.length)), StandardCharsets.UTF_8));
    }

    @Test
    void missingKeyNeverStoresPlaintextAndNullClearsBothFields() {
        var protector = new AssetPhoneProtector("");
        Map<String, Object> values = new LinkedHashMap<>();
        assertThrows(AssetException.class, () -> protector.apply(values, "13812345678"));
        assertTrue(values.isEmpty());
        protector.apply(values, null);
        assertTrue(values.containsKey("contact_phone_cipher"));
        assertNull(values.get("contact_phone_mask"));
        assertThrows(AssetException.class, () -> protector.apply(values, "x"));
    }
}

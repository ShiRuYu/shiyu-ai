package com.shiyu.ai.common.foundation.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;

/**
 * 验证 AES-GCM 唯一实现的往返、AAD 绑定与存量布局兼容：
 * 存量密文是调用方用原始 Cipher 按 {@code nonce || ciphertext||tag}
 * 布局写下的，本类必须能直接解；本类写下的也必须能被原始 Cipher 解。
 */
class AesGcmCipherTest {

    private static final byte[] KEY =
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);

    @Test
    void roundTripsWithAndWithoutAad() throws Exception {
        AesGcmCipher cipher = new AesGcmCipher(KEY);
        byte[] plaintext = "temporary-test-secret".getBytes(StandardCharsets.UTF_8);
        byte[] aad = "tenant-7".getBytes(StandardCharsets.UTF_8);

        assertThat(cipher.decrypt(cipher.encrypt(plaintext, aad), aad)).isEqualTo(plaintext);
        assertThat(cipher.decrypt(cipher.encrypt(plaintext, null), null)).isEqualTo(plaintext);
        assertThat(cipher.decrypt(cipher.encrypt(plaintext, new byte[0]), null))
                .isEqualTo(plaintext);
    }

    @Test
    void encryptUsesRandomNonce() throws Exception {
        AesGcmCipher cipher = new AesGcmCipher(KEY);
        byte[] plaintext = "same".getBytes(StandardCharsets.UTF_8);

        assertThat(cipher.encrypt(plaintext, null)).isNotEqualTo(cipher.encrypt(plaintext, null));
    }

    @Test
    void decryptsLegacyLayoutWrittenByRawCipher() throws Exception {
        byte[] nonce = "legacy-nonce".getBytes(StandardCharsets.UTF_8);
        byte[] aad = ByteBuffer.allocate(Long.BYTES + 21)
                .putLong(7L)
                .put("model_ai_platform_key".getBytes(StandardCharsets.US_ASCII))
                .array();
        Cipher raw = Cipher.getInstance("AES/GCM/NoPadding");
        raw.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"),
                new GCMParameterSpec(128, nonce));
        raw.updateAAD(aad);
        byte[] encrypted = raw.doFinal("legacy-secret".getBytes(StandardCharsets.UTF_8));
        byte[] combined = ByteBuffer.allocate(nonce.length + encrypted.length)
                .put(nonce)
                .put(encrypted)
                .array();

        assertThat(new AesGcmCipher(KEY).decrypt(combined, aad))
                .isEqualTo("legacy-secret".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void ciphertextIsReadableByRawCipher() throws Exception {
        byte[] combined = new AesGcmCipher(KEY)
                .encrypt("new-secret".getBytes(StandardCharsets.UTF_8), null);

        Cipher raw = Cipher.getInstance("AES/GCM/NoPadding");
        raw.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"),
                new GCMParameterSpec(128, combined, 0, 12));

        assertThat(raw.doFinal(combined, 12, combined.length - 12))
                .isEqualTo("new-secret".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void rejectsTamperingWrongAadShortCiphertextAndBadKey() throws Exception {
        AesGcmCipher cipher = new AesGcmCipher(KEY);
        byte[] aad = "tenant-7".getBytes(StandardCharsets.UTF_8);
        byte[] combined = cipher.encrypt("secret".getBytes(StandardCharsets.UTF_8), aad);
        combined[combined.length - 1] ^= 1;

        assertThatThrownBy(() -> cipher.decrypt(combined, aad))
                .isInstanceOf(GeneralSecurityException.class);
        byte[] intact = cipher.encrypt("secret".getBytes(StandardCharsets.UTF_8), aad);
        assertThatThrownBy(() -> cipher.decrypt(intact, "tenant-8".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(GeneralSecurityException.class);
        assertThatThrownBy(() -> cipher.decrypt(new byte[12], null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AesGcmCipher(new byte[15]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

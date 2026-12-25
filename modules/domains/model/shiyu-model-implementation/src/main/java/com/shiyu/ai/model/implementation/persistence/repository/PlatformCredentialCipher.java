package com.shiyu.ai.model.implementation.persistence.repository;

import com.shiyu.ai.common.foundation.security.AesGcmCipher;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 使用部署环境提供的主密钥保护平台凭证，并把密文绑定到所属租户。
 *
 * <p>字节级 AES-GCM 委托 foundation {@link AesGcmCipher}；存量格式不变：
 * {@code enc:v1:} 前缀 + 无填充 Base64URL({@code nonce || ciphertext||tag})，
 * AAD 为租户 id 与固定标签的拼接，旧密文可直接解密。
 */
@Component
public final class PlatformCredentialCipher {
    private static final String PREFIX = "enc:v1:";
    private static final int MAX_SECRET_BYTES = 340;

    private final AesGcmCipher cipher;

    /**
     * 创建平台凭证加密器。
     *
     * @param encodedKey Base64 编码的 256 位主密钥；空值只允许无凭证平台运行。
     */
    public PlatformCredentialCipher(
            @Value("${shiyu.ai.platform-key-encryption-key:}") String encodedKey) {
        if (encodedKey == null || encodedKey.isBlank()) {
            this.cipher = null;
            return;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(encodedKey);
            if (raw.length != 32) {
                throw new IllegalArgumentException("master key must contain 32 bytes");
            }
            try {
                this.cipher = new AesGcmCipher(raw);
            } finally {
                Arrays.fill(raw, (byte) 0);
            }
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException("Invalid platform credential encryption key", failure);
        }
    }

    /**
     * 加密待写入数据库的凭证。
     *
     * @param tenantId 凭证所属租户。
     * @param plaintext 明文凭证。
     * @return 可持久化的密文；空凭证保持为空。
     */
    public String protect(long tenantId, String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) return "";
        requireKey();
        byte[] input = plaintext.getBytes(StandardCharsets.UTF_8);
        if (input.length > MAX_SECRET_BYTES) {
            throw new IllegalArgumentException("Platform credential is too long");
        }
        try {
            byte[] combined = cipher.encrypt(input, aad(tenantId));
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(combined);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Platform credential encryption failed", failure);
        } finally {
            Arrays.fill(input, (byte) 0);
        }
    }

    /**
     * 解密数据库凭证。旧明文仅在有主密钥时供迁移流程读取。
     *
     * @param tenantId 凭证所属租户。
     * @param stored 数据库原值。
     * @return 明文凭证。
     */
    public String unprotect(long tenantId, String stored) {
        if (stored == null || stored.isEmpty()) return "";
        requireKey();
        if (stored.startsWith("enc:") && !isProtected(stored)) {
            throw new IllegalStateException("Unsupported platform credential ciphertext version");
        }
        if (!isProtected(stored)) return stored;
        try {
            byte[] combined = Base64.getUrlDecoder().decode(stored.substring(PREFIX.length()));
            if (combined.length < AesGcmCipher.NONCE_BYTES + AesGcmCipher.TAG_BITS / 8) {
                throw new IllegalStateException("Invalid platform credential ciphertext");
            }
            byte[] plaintext = cipher.decrypt(combined, aad(tenantId));
            try {
                return new String(plaintext, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        } catch (GeneralSecurityException | IllegalArgumentException failure) {
            throw new IllegalStateException("Platform credential decryption failed", failure);
        }
    }

    /**
     * 判断数据库原值是否为当前版本密文。
     *
     * @param stored 数据库原值。
     * @return 当前版本密文时为真。
     */
    public boolean isProtected(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    private void requireKey() {
        if (cipher == null) {
            throw new IllegalStateException("Platform credential encryption key is not configured");
        }
    }

    private static byte[] aad(long tenantId) {
        if (tenantId <= 0) throw new IllegalArgumentException("tenantId must be positive");
        return ByteBuffer.allocate(Long.BYTES + 21)
                .putLong(tenantId)
                .put("model_ai_platform_key".getBytes(StandardCharsets.US_ASCII))
                .array();
    }
}

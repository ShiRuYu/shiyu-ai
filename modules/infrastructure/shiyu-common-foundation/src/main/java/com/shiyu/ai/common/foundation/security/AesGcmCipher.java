package com.shiyu.ai.common.foundation.security;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Objects;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-GCM 加解密的唯一实现：随机 12 字节 nonce、128 位认证标签，
 * 密文布局为 {@code nonce || ciphertext||tag}。
 *
 * <p>这是平台凭证密文（{@code enc:v1:} 前缀 + Base64URL）与 runtime-console
 * 本地密钥密文（{@code local-key-v1:} 前缀 + Base64）共同的底层布局：
 * 前缀、编码、AAD 绑定与密钥来源仍由各调用方负责，本类只做字节级
 * 加解密，因此存量密文格式不变、可直接解密。纯 JDK 实现、无框架依赖，
 * 早期启动路径（EnvironmentPostProcessor 等）也可直接使用。
 *
 * <p>失败口径：加解密的密码学失败抛 {@link GeneralSecurityException}
 * 原样上抛，由调用方翻译为各自的领域异常；密文长度不足
 * （小于 nonce + 标签）抛 {@link IllegalArgumentException}。
 * 实例只持有不可变密钥规格，线程安全。
 */
public final class AesGcmCipher {

    /** GCM nonce 字节数，密文布局的前缀长度。 */
    public static final int NONCE_BYTES = 12;

    /** GCM 认证标签位数。 */
    public static final int TAG_BITS = 128;

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    /**
     * 以原始 AES 密钥字节创建加密器（16/24/32 字节，即 AES-128/192/256）。
     * 密钥字节被复制进密钥规格，调用方可在构造后清零自己的数组；
     * 对密钥长度有更严要求（如只允许 256 位）的调用方应先自行校验。
     *
     * @param keyBytes 原始密钥字节
     */
    public AesGcmCipher(byte[] keyBytes) {
        Objects.requireNonNull(keyBytes, "keyBytes must not be null");
        if (keyBytes.length != 16 && keyBytes.length != 24 && keyBytes.length != 32) {
            throw new IllegalArgumentException(
                    "AES key must contain 16, 24 or 32 bytes: " + keyBytes.length);
        }
        this.key = new SecretKeySpec(keyBytes, "AES");
    }

    /**
     * 加密明文字节，返回 {@code nonce || ciphertext||tag} 布局的密文字节。
     *
     * @param plaintext 明文字节
     * @param aad 附加认证数据（绑定租户等上下文），为 null 或空表示不绑定；
     *     解密时必须传入相同 AAD
     * @return nonce 前缀的密文字节
     * @throws GeneralSecurityException 加密失败时抛出
     */
    public byte[] encrypt(byte[] plaintext, byte[] aad) throws GeneralSecurityException {
        Objects.requireNonNull(plaintext, "plaintext must not be null");
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        byte[] encrypted = cipher.doFinal(plaintext);
        return ByteBuffer.allocate(nonce.length + encrypted.length)
                .put(nonce)
                .put(encrypted)
                .array();
    }

    /**
     * 解密 {@link #encrypt} 布局的密文字节。
     *
     * @param combined {@code nonce || ciphertext||tag} 布局的密文字节
     * @param aad 加密时绑定的附加认证数据，为 null 或空表示未绑定
     * @return 明文字节
     * @throws IllegalArgumentException 密文长度不足 nonce + 标签时抛出
     * @throws GeneralSecurityException 认证失败（篡改、密钥或 AAD 不符）时抛出
     */
    public byte[] decrypt(byte[] combined, byte[] aad) throws GeneralSecurityException {
        Objects.requireNonNull(combined, "combined must not be null");
        if (combined.length < NONCE_BYTES + TAG_BITS / 8) {
            throw new IllegalArgumentException(
                    "AES-GCM ciphertext is too short: " + combined.length);
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                new GCMParameterSpec(TAG_BITS, combined, 0, NONCE_BYTES));
        if (aad != null && aad.length > 0) {
            cipher.updateAAD(aad);
        }
        return cipher.doFinal(combined, NONCE_BYTES, combined.length - NONCE_BYTES);
    }
}

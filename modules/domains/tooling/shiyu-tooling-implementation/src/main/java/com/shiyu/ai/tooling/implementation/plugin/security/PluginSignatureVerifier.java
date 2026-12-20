package com.shiyu.ai.tooling.implementation.plugin.security;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import lombok.extern.slf4j.Slf4j;

import java.util.Base64;

/**
 * 插件清单的 Ed25519 签名校验与 SHA-256 摘要工具（无状态静态方法）。
 */
@Slf4j
public final class PluginSignatureVerifier {
    private PluginSignatureVerifier() {}

    /**
     * 用 X.509 编码的 Ed25519 公钥校验清单签名的真实性（对 manifest 的 UTF-8 字节验签）。
     * 任一输入非法（Base64、密钥或签名格式错误）一律返回 false，不抛异常。
     *
     * @param manifest 被签名的插件清单文本
     * @param signatureBase64 Base64 编码的 Ed25519 签名
     * @param publicKeyBase64 Base64 编码的 X.509 公钥
     * @return 签名有效返回 true，否则返回 false
     */
    public static boolean verify(String manifest, String signatureBase64, String publicKeyBase64) {
        try {
            PublicKey key =
                    KeyFactory.getInstance("Ed25519")
                            .generatePublic(
                                    new X509EncodedKeySpec(
                                            Base64.getDecoder().decode(publicKeyBase64)));
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(manifest.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (Exception ex) {
            log.debug(
                    "Plugin signature verification failed: errorType={}, errorMessage={}",
                    ex.getClass().getSimpleName(),
                    ex.getMessage());
            return false;
        }
    }

    /**
     * 计算字符串 UTF-8 字节的 SHA-256 摘要，用作插件清单 checksum。
     *
     * @param value 待摘要的文本
     * @return 小写十六进制摘要；SHA-256 算法不可用时抛 IllegalStateException
     */
    public static String sha256(String value) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /**
     * 计算公钥指纹：对 Base64 解码后的公钥字节做 SHA-256，用作可信发布者比对标识。
     * 输入不是合法 Base64 时返回空串并打 debug 日志，不抛异常。
     *
     * @param publicKeyBase64 Base64 编码的 X.509 公钥
     * @return 小写十六进制指纹；解码失败返回空串
     */
    public static String fingerprint(String publicKeyBase64) {
        try {
            byte[] key = Base64.getDecoder().decode(publicKeyBase64);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception ex) {
            log.debug(
                    "Plugin fingerprint failed: errorType={}, errorMessage={}",
                    ex.getClass().getSimpleName(),
                    ex.getMessage());
            return "";
        }
    }
}

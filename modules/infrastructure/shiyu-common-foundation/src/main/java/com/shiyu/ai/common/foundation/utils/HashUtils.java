package com.shiyu.ai.common.foundation.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;

/**
 * SHA-256 摘要的唯一口径：hex、Base64URL 与流式/分段摘要都从这里取，
 * 各模块不要再复制 {@code MessageDigest.getInstance("SHA-256")} 样板。
 *
 * <p>纯 JDK 实现、无框架依赖，runtime-console 等早期启动路径也可直接使用。
 * SHA-256 是 JDK 必备算法，缺失说明运行环境损坏：统一抛
 * {@link IllegalStateException}，不退回可碰撞的弱哈希，与各复制点收敛前
 * 的失败口径一致。
 *
 * <p>注意：无盐 SHA-256 只适用于指纹、校验和、令牌摘要等非密码场景；
 * 密码哈希走 {@link PasswordUtils} 的 BCrypt，不要用本类存密码。
 */
public final class HashUtils {

    private HashUtils() {}

    /**
     * 新建一个 SHA-256 摘要器，供流式（DigestInputStream）或带帧格式的
     * 分段更新场景使用；一次性摘要优先用本类的静态方法。
     *
     * @return 新的 SHA-256 {@link MessageDigest}，非线程安全、不要共享
     */
    public static MessageDigest newSha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    /**
     * 计算字节的 SHA-256 摘要。
     *
     * @param data 待摘要字节
     * @return 32 字节摘要
     */
    public static byte[] sha256(byte[] data) {
        return newSha256Digest().digest(data);
    }

    /**
     * 依次更新多段字节后计算 SHA-256 摘要，等价于对拼接结果做摘要；
     * 需要区分段边界的调用方应自行加长度帧（见幂等指纹）。
     *
     * @param parts 待摘要的各段字节，按顺序更新
     * @return 32 字节摘要
     */
    public static byte[] sha256(byte[]... parts) {
        MessageDigest digest = newSha256Digest();
        for (byte[] part : parts) {
            digest.update(part);
        }
        return digest.digest();
    }

    /**
     * 计算字节的 SHA-256 小写十六进制摘要（64 字符）。
     *
     * @param data 待摘要字节
     * @return 小写 hex 摘要
     */
    public static String sha256Hex(byte[] data) {
        return HexFormat.of().formatHex(sha256(data));
    }

    /**
     * 计算文本 UTF-8 字节的 SHA-256 小写十六进制摘要（64 字符）。
     *
     * @param text 待摘要文本
     * @return 小写 hex 摘要
     */
    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 依次更新多段字节后计算 SHA-256 小写十六进制摘要。
     *
     * @param parts 待摘要的各段字节，按顺序更新
     * @return 小写 hex 摘要
     */
    public static String sha256Hex(byte[]... parts) {
        return HexFormat.of().formatHex(sha256(parts));
    }

    /**
     * 计算字节的 SHA-256 摘要并以无填充 Base64URL 编码（令牌摘要口径）。
     *
     * @param data 待摘要字节
     * @return 无填充 Base64URL 摘要
     */
    public static String sha256Base64Url(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sha256(data));
    }

    /**
     * 计算文本 UTF-8 字节的 SHA-256 摘要并以无填充 Base64URL 编码。
     *
     * @param text 待摘要文本
     * @return 无填充 Base64URL 摘要
     */
    public static String sha256Base64Url(String text) {
        return sha256Base64Url(text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 常量时间比较两段字节（令牌/CSRF/验证码摘要比对），避免时序侧信道；
     * 任一为 null 返回 false。
     *
     * @param expected 期望值
     * @param actual 实际值
     * @return 两者相等返回 true
     */
    public static boolean constantTimeEquals(byte[] expected, byte[] actual) {
        return expected != null && actual != null && MessageDigest.isEqual(expected, actual);
    }

    /**
     * 常量时间比较两段文本的 UTF-8 字节；任一为 null 返回 false。
     *
     * @param expected 期望文本
     * @param actual 实际文本
     * @return 两者相等返回 true
     */
    public static boolean constantTimeEquals(String expected, String actual) {
        return expected != null
                && actual != null
                && MessageDigest.isEqual(
                        expected.getBytes(StandardCharsets.UTF_8),
                        actual.getBytes(StandardCharsets.UTF_8));
    }
}

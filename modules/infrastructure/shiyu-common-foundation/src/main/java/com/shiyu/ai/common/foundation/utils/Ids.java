package com.shiyu.ai.common.foundation.utils;

import java.util.UUID;

/**
 * 随机 ID 生成的统一入口：方法名即格式契约，调用方按落库/对外协议
 * 已有的格式选方法，禁止再手写 {@code UUID.randomUUID().toString()
 * .replace("-", "")} 这类散落写法（格式意图不可见、改格式时无从排查）。
 *
 * <p>两种格式不可互换：已落库或已对外暴露的 ID 必须沿用原格式，
 * 迁移调用点时只换写法、不换格式。shared-kernel 位于 foundation
 * 下层、不能反向依赖本类，其内部 ID 生成保持原样。
 */
public final class Ids {

    private Ids() {}

    /**
     * 带连字符的标准 UUID 字符串（36 字符，如
     * {@code 550e8400-e29b-41d4-a716-446655440000}），与
     * {@code UUID.randomUUID().toString()} 完全等价。
     *
     * @return 带连字符的随机 UUID
     */
    public static String hyphenated() {
        return UUID.randomUUID().toString();
    }

    /**
     * 去连字符的紧凑 UUID 字符串（32 位十六进制），与
     * {@code UUID.randomUUID().toString().replace("-", "")} 完全等价。
     *
     * @return 无连字符的随机 UUID
     */
    public static String compact() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 带业务前缀的带连字符 UUID（如 {@code captcha_<uuid>}、
     * {@code chatcmpl_<uuid>}），与 {@code prefix + UUID.randomUUID()}
     * 完全等价；前缀原样拼接，不做校验。
     *
     * @param prefix 业务前缀，含分隔符（如 {@code "captcha_"})
     * @return 前缀加带连字符随机 UUID
     */
    public static String prefixed(String prefix) {
        return prefix + UUID.randomUUID();
    }
}

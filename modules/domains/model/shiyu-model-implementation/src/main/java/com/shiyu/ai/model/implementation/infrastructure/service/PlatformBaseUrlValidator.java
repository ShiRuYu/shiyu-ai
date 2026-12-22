package com.shiyu.ai.model.implementation.infrastructure.service;

import com.shiyu.ai.common.foundation.security.SsrfGuard;
import com.shiyu.ai.model.contract.model.PlatformAdapterType;
import com.shiyu.ai.model.contract.model.PlatformCode;

import org.apache.commons.lang3.StringUtils;

/**
 * 平台 baseUrl 的 SSRF 校验口径，保存侧（AiPlatformServiceImpl）与调用侧（ModelManager
 * 建适配器）共用，避免两处规则漂移：仅 http/https、无 userinfo、解析出的全部地址逐个
 * 分类。私有地址仅在 Ollama 本地部署场景放行——但平台编码为 DEEPSEEK 时即使
 * adapterType 写 OLLAMA 实际也走 DeepSeek 原生适配器（ModelManager 先判编码），
 * 故不放行；运维显式开启 {@code shiyu.ai.allow-private-base-urls} 时放行私有地址
 * （自托管 OpenAI 兼容端点），该开关只由部署配置控制，租户不可改。链路本地/元数据、
 * 组播、保留网段等恒拦截类在任何场景都拒绝。baseUrl 为空表示未配置（适配器按不可用
 * 处理），不校验。
 */
public final class PlatformBaseUrlValidator {

    private PlatformBaseUrlValidator() {}

    /**
     * 保存侧校验：主机无法解析即拒绝，避免无法校验的地址落库后再被调用侧解析到内网。
     *
     * @param code 平台编码
     * @param adapterType 已解析的协议适配器类型
     * @param baseUrl 待保存的 baseUrl，可为空
     * @param allowPrivateByConfig 运维开关是否放行私有地址
     * @throws IllegalArgumentException baseUrl 命中拦截规则时抛出
     */
    public static void validateForSave(
            String code,
            PlatformAdapterType adapterType,
            String baseUrl,
            boolean allowPrivateByConfig) {
        validate(code, adapterType, baseUrl, allowPrivateByConfig, true);
    }

    /**
     * 调用侧校验：覆盖直插数据库/历史数据与保存后 DNS 变更（rebinding）；
     * 主机暂时无法解析时放行，避免 DNS 抖动打挂已保存平台的适配器加载，
     * 但已解析出的私有/恒拦截地址仍拒绝，IP 字面量始终校验。
     *
     * @param code 平台编码
     * @param adapterType 已解析的协议适配器类型
     * @param baseUrl 待调用的 baseUrl，可为空
     * @param allowPrivateByConfig 运维开关是否放行私有地址
     * @throws IllegalArgumentException baseUrl 命中拦截规则时抛出
     */
    public static void validateForCall(
            String code,
            PlatformAdapterType adapterType,
            String baseUrl,
            boolean allowPrivateByConfig) {
        validate(code, adapterType, baseUrl, allowPrivateByConfig, false);
    }

    private static void validate(
            String code,
            PlatformAdapterType adapterType,
            String baseUrl,
            boolean allowPrivateByConfig,
            boolean failOnUnresolvableHost) {
        if (StringUtils.isBlank(baseUrl)) {
            return;
        }
        boolean allowPrivate =
                allowPrivateByConfig
                        || (adapterType == PlatformAdapterType.OLLAMA
                                && !PlatformCode.DEEPSEEK.matches(code));
        try {
            SsrfGuard.validateHttpUrl(
                    baseUrl, new SsrfGuard.Options(allowPrivate, false, failOnUnresolvableHost));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "平台 Base URL 不合法: " + exception.getMessage(), exception);
        }
    }
}

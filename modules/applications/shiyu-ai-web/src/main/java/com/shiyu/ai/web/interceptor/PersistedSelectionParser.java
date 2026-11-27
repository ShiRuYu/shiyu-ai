package com.shiyu.ai.web.interceptor;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;

import lombok.extern.slf4j.Slf4j;

import tools.jackson.core.type.TypeReference;

import java.util.Map;

/**
 * 解析用户 ext_info 中的持久化选择（当前租户 / 家租户 / 切换模式 / 当前角色）。
 *
 * <p>两种失败策略：严格解析失败返回 null，调用方按缓存失效处理；宽松解析失败记
 * warn 后按空选择处理，由调用方回退到第一个有效租户作用域。
 */
@Slf4j
public final class PersistedSelectionParser {

    private PersistedSelectionParser() {}

    /** 解析用户 ext_info 中的持久化选择；解析失败返回 null，调用方按缓存失效处理。 */
    public static Map<String, Object> parseStrict(AuthUserResponse user) {
        if (user.getExtInfo() == null || user.getExtInfo().isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed =
                    JSONUtils.parseObject(
                            user.getExtInfo(), new TypeReference<Map<String, Object>>() {});
            return parsed == null ? Map.of() : parsed;
        } catch (Exception e) {
            return null;
        }
    }

    /** 解析用户 ext_info 中的持久化选择；解析失败记 warn 后按空选择处理，由调用方回退。 */
    public static Map<String, Object> parseLenient(AuthUserResponse user) {
        if (user.getExtInfo() == null || user.getExtInfo().isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed =
                    JSONUtils.parseObject(
                            user.getExtInfo(), new TypeReference<Map<String, Object>>() {});
            return parsed == null ? Map.of() : parsed;
        } catch (Exception e) {
            log.warn(
                    "extInfo 解析失败: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
            return Map.of();
        }
    }

    private static int valueLength(String value) {
        return value == null ? 0 : value.length();
    }
}

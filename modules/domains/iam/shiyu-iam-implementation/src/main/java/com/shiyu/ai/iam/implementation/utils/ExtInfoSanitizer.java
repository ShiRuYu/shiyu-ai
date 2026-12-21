package com.shiyu.ai.iam.implementation.utils;

import com.shiyu.ai.common.foundation.utils.JSONUtils;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 用户 extInfo 对外脱敏：extInfo 内含 Sa-Token 的 tokens/sessions/tokenSessions
 * 分区（键即有效会话 token），绝不能随用户列表/详情下发。
 * 仅保留非敏感键（如最后登录信息、租户/角色选择）；解析失败时整体丢弃（fail-closed）。
 */
public final class ExtInfoSanitizer {

    /** Sa-Token 在 extInfo 中的敏感分区键。 */
    private static final Set<String> SENSITIVE_KEYS =
            Set.of("tokens", "sessions", "tokensessions", "token", "session", "password");

    private ExtInfoSanitizer() {}

    /**
     * 脱敏 extInfo JSON：移除敏感分区与含 token/session/password 字样的键。
     *
     * @param extInfo 原始 extInfo JSON，可为空
     * @return 脱敏后的 JSON；为空或解析失败返回 null
     */
    public static String sanitize(String extInfo) {
        if (extInfo == null || extInfo.isBlank()) {
            return null;
        }
        Map<String, Object> parsed = JSONUtils.parseMap(extInfo);
        if (parsed == null) {
            return null;
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        parsed.forEach(
                (key, value) -> {
                    String normalized = key.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
                    if (!SENSITIVE_KEYS.contains(normalized)
                            && !normalized.contains("token")
                            && !normalized.contains("session")
                            && !normalized.contains("password")) {
                        safe.put(key, value);
                    }
                });
        return safe.isEmpty() ? null : JSONUtils.toJsonString(safe);
    }
}

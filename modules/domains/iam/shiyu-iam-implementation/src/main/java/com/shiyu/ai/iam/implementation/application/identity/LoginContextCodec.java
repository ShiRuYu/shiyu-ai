package com.shiyu.ai.iam.implementation.application.identity;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext.CurrentRole;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext.SwitchMode;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 登录上下文与 {@code user.ext_info} JSON Map 之间的唯一编解码器。
 *
 * <p>落库格式与历史保持一致：键名不变，租户标识为数字，{@code switchMode} 为枚举名字符串， {@code currentRole} 为含
 * {@code roleId}/{@code roleName}/{@code roleKey} 的嵌套对象。 解码对老数据的兜底与历史 instanceof 读取链逐项对齐：键缺失或类型不符时该字段为
 * {@code null}，不抛异常；{@code switchMode} 不是已知枚举名时为 {@code null}（读取方一律按非委派处理）。
 *
 * <p>{@link #applyTo(LoginContext, Map)} 只写登录上下文的五个键，Map 中的其他键（如 Sa-Token 的
 * tokens/sessions、lastLoginTime）原样保留；字段为 {@code null} 时删除对应键，与历史显式 {@code remove}
 * 的写法一致。
 */
public final class LoginContextCodec {

    private static final String KEY_HOME_TENANT_ID = "homeTenantId";
    private static final String KEY_CURRENT_TENANT_ID = "currentTenantId";
    private static final String KEY_SWITCH_FROM_TENANT_ID = "switchFromTenantId";
    private static final String KEY_SWITCH_MODE = "switchMode";
    private static final String KEY_CURRENT_ROLE = "currentRole";
    private static final String KEY_ROLE_ID = "roleId";
    private static final String KEY_ROLE_NAME = "roleName";
    private static final String KEY_ROLE_KEY = "roleKey";

    private LoginContextCodec() {}

    /**
     * 从已解析的 ext_info Map 解码登录上下文。
     *
     * @param extInfo ext_info 解析后的 Map，可为 {@code null}
     * @return 解码后的登录上下文；Map 为 {@code null} 或键缺失/类型不符时对应字段为 {@code null}
     */
    public static LoginContext decode(Map<String, Object> extInfo) {
        if (extInfo == null) {
            return LoginContext.empty();
        }
        return new LoginContext(
                numberValue(extInfo.get(KEY_HOME_TENANT_ID)),
                numberValue(extInfo.get(KEY_CURRENT_TENANT_ID)),
                numberValue(extInfo.get(KEY_SWITCH_FROM_TENANT_ID)),
                switchModeValue(extInfo.get(KEY_SWITCH_MODE)),
                currentRoleValue(extInfo.get(KEY_CURRENT_ROLE)));
    }

    /**
     * 从 ext_info JSON 字符串解码登录上下文，空值语义与历史 {@code parseExtInfo} 一致。
     *
     * @param extInfoJson ext_info 原始 JSON，可为 {@code null} 或空串
     * @return 解码后的登录上下文；空输入返回空上下文
     * @throws RuntimeException ext_info 不是合法 JSON 时原样抛出，由调用方按历史路径兜底
     */
    public static LoginContext decode(String extInfoJson) {
        if (extInfoJson == null || extInfoJson.isEmpty()) {
            return LoginContext.empty();
        }
        Map<String, Object> map = JSONUtils.parseMap(extInfoJson);
        return map == null ? LoginContext.empty() : decode(map);
    }

    /**
     * 把登录上下文写入 ext_info Map：非空字段写入对应键，空字段删除对应键，其他键不动。
     *
     * @param context 要写入的登录上下文
     * @param extInfo 目标 ext_info Map，调用方负责随后序列化落库
     */
    public static void applyTo(LoginContext context, Map<String, Object> extInfo) {
        putOrRemove(extInfo, KEY_HOME_TENANT_ID, context.homeTenantId());
        putOrRemove(extInfo, KEY_CURRENT_TENANT_ID, context.currentTenantId());
        putOrRemove(extInfo, KEY_SWITCH_FROM_TENANT_ID, context.switchFromTenantId());
        putOrRemove(
                extInfo,
                KEY_SWITCH_MODE,
                context.switchMode() == null ? null : context.switchMode().name());
        putOrRemove(extInfo, KEY_CURRENT_ROLE, roleMap(context.currentRole()));
    }

    /**
     * 把登录上下文编码为只含五个上下文键的新 Map，供没有存量 ext_info 需要保留的写入路径使用。
     *
     * @param context 要编码的登录上下文
     * @return 仅包含非空上下文键的 Map
     */
    public static Map<String, Object> toMap(LoginContext context) {
        Map<String, Object> extInfo = new LinkedHashMap<>();
        applyTo(context, extInfo);
        return extInfo;
    }

    private static void putOrRemove(Map<String, Object> extInfo, String key, Object value) {
        if (value == null) {
            extInfo.remove(key);
        } else {
            extInfo.put(key, value);
        }
    }

    private static Map<String, Object> roleMap(CurrentRole currentRole) {
        if (currentRole == null) {
            return null;
        }
        Map<String, Object> roleMap = new LinkedHashMap<>();
        roleMap.put(KEY_ROLE_ID, currentRole.roleId());
        roleMap.put(KEY_ROLE_NAME, currentRole.roleName());
        roleMap.put(KEY_ROLE_KEY, currentRole.roleKey());
        return roleMap;
    }

    private static Long numberValue(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private static SwitchMode switchModeValue(Object value) {
        if (value instanceof String text) {
            for (SwitchMode mode : SwitchMode.values()) {
                if (mode.name().equals(text)) {
                    return mode;
                }
            }
        }
        return null;
    }

    private static CurrentRole currentRoleValue(Object value) {
        if (!(value instanceof Map<?, ?> roleMap)) {
            return null;
        }
        return new CurrentRole(
                numberValue(roleMap.get(KEY_ROLE_ID)),
                roleMap.get(KEY_ROLE_NAME) instanceof String name ? name : null,
                roleMap.get(KEY_ROLE_KEY) instanceof String key ? key : null);
    }
}

package com.shiyu.ai.common.foundation.context.model;

import com.shiyu.ai.common.foundation.enums.DeviceTypeEnum;
import com.shiyu.ai.common.foundation.enums.UserTypeEnum;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashMap;

/**
 * 一次登录会话的用户上下文：身份、Token 有效期、登录环境与当前租户/角色。
 *
 * <p>{@code homeTenantId} 是身份归属租户，{@code currentTenantId} 是当前操作租户，
 * 业务数据严格按后者过滤；两者在父租户超管切换子租户时不一致。
 */
@Data
@NoArgsConstructor
@SuppressWarnings("serial")
public class UserContext implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 用户 ID。 */
    private Long userId;
    /** 登录令牌。 */
    private String token;
    /** 用户类型。 */
    private UserTypeEnum userType;
    /** 登录时间戳。 */
    private Long loginTime;
    /** 令牌过期时间戳。 */
    private Long expireTime;
    /** 登录 IP 地址。 */
    private String ipaddr;
    /** 登录地点。 */
    private String loginLocation;
    /** 登录浏览器。 */
    private String browser;
    /** 登录设备/操作系统类型。 */
    private DeviceTypeEnum os;
    /** 用户名。 */
    private String username;
    /** 用户昵称。 */
    private String nickName;
    /** 头像地址。 */
    private String avatar;
    private java.util.Map<String, Object> extInfo = new HashMap<>();

    /** 用户默认/登录租户，代表用户身份归属。 */
    private Long homeTenantId;

    /** 当前操作租户，业务数据严格按此租户过滤。 */
    private Long currentTenantId;

    /** 当前租户下生效的角色。 */
    private Long currentRoleId;

    /** 当前操作租户下生效的角色编码。 */
    private String currentRoleCode;

    /**
     * 防御性拷贝：全部字段复制，extInfo 独立拷贝。跨线程传播用户上下文时
     * 必须拷贝，提交线程事后修改（或工作线程修改）不串扰另一侧。
     *
     * @return 与本对象字段相同的独立副本
     */
    public UserContext copy() {
        UserContext copy = new UserContext();
        copy.userId = userId;
        copy.token = token;
        copy.userType = userType;
        copy.loginTime = loginTime;
        copy.expireTime = expireTime;
        copy.ipaddr = ipaddr;
        copy.loginLocation = loginLocation;
        copy.browser = browser;
        copy.os = os;
        copy.username = username;
        copy.nickName = nickName;
        copy.avatar = avatar;
        copy.extInfo = extInfo == null ? null : new HashMap<>(extInfo);
        copy.homeTenantId = homeTenantId;
        copy.currentTenantId = currentTenantId;
        copy.currentRoleId = currentRoleId;
        copy.currentRoleCode = currentRoleCode;
        copy.switchMode = switchMode;
        copy.switchFromTenantId = switchFromTenantId;
        return copy;
    }

    /**
     * 当前角色是否为超级管理员。
     *
     * @return currentRoleCode 为 tenant_super 或 super 时为 true
     */
    public boolean isSuperAdmin() {
        return "tenant_super".equals(currentRoleCode) || "super".equals(currentRoleCode);
    }

    /** NORMAL 或 PARENT_SUPER_ADMIN。 */
    private String switchMode;

    /** 父租户超级管理员切换前的租户。 */
    private Long switchFromTenantId;

    /**
     * 是否处于父租户超级管理员切换到子租户的操作模式。
     *
     * @return switchMode 为 PARENT_SUPER_ADMIN 时为 true
     */
    public boolean isParentSuperAdminSwitch() {
        return "PARENT_SUPER_ADMIN".equals(switchMode);
    }
}

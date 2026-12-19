package com.shiyu.ai.iam.implementation.application.identity;

/**
 * 登录上下文值对象：用户持久化在 {@code user.ext_info} 中的租户选择状态。
 *
 * <p>字段与 ext_info JSON 的键一一对应，编解码统一走 {@link LoginContextCodec}， 业务代码不再直接读写字符串键。任一字段为
 * {@code null} 表示 ext_info 中没有对应键（老账号或未切换过租户）， 读取方按各自的兜底语义处理。
 *
 * @param homeTenantId 归属（主）租户标识，未记录时为 {@code null}
 * @param currentTenantId 当前生效租户标识，未记录时为 {@code null}
 * @param switchFromTenantId 委派切换的来源租户标识，仅父级超管切换时存在
 * @param switchMode 切换模式，未记录或存量值无法识别时为 {@code null}
 * @param currentRole 当前选中角色快照，未记录时为 {@code null}
 */
public record LoginContext(
        Long homeTenantId,
        Long currentTenantId,
        Long switchFromTenantId,
        SwitchMode switchMode,
        CurrentRole currentRole) {

    /** 租户切换模式，落库为同名字符串。 */
    public enum SwitchMode {
        /** 普通归属关系下进入当前租户。 */
        NORMAL,
        /** 以父级租户超级管理员身份委派进入子租户。 */
        PARENT_SUPER_ADMIN
    }

    /**
     * 当前选中角色的持久化快照。
     *
     * @param roleId 角色标识，存量值不是数字时为 {@code null}
     * @param roleName 角色名称，仅作展示快照
     * @param roleKey 角色编码，存量值不是字符串时为 {@code null}
     */
    public record CurrentRole(Long roleId, String roleName, String roleKey) {}

    /**
     * 返回全部字段缺失的空上下文，对应 ext_info 为空或没有登录上下文键的老数据。
     *
     * @return 空登录上下文
     */
    public static LoginContext empty() {
        return new LoginContext(null, null, null, null, null);
    }

    /**
     * 判断当前是否为父级超管委派切换状态。
     *
     * @return 切换模式为 {@link SwitchMode#PARENT_SUPER_ADMIN} 时返回 {@code true}
     */
    public boolean isParentSuperAdmin() {
        return switchMode == SwitchMode.PARENT_SUPER_ADMIN;
    }

    /**
     * 复制上下文并替换归属租户。
     *
     * @param homeTenantId 新的归属租户标识，传 {@code null} 表示清除该键
     * @return 替换后的新上下文
     */
    public LoginContext withHomeTenantId(Long homeTenantId) {
        return new LoginContext(
                homeTenantId, currentTenantId, switchFromTenantId, switchMode, currentRole);
    }

    /**
     * 复制上下文并替换当前租户。
     *
     * @param currentTenantId 新的当前租户标识，传 {@code null} 表示清除该键
     * @return 替换后的新上下文
     */
    public LoginContext withCurrentTenantId(Long currentTenantId) {
        return new LoginContext(
                homeTenantId, currentTenantId, switchFromTenantId, switchMode, currentRole);
    }

    /**
     * 复制上下文并替换委派切换来源租户。
     *
     * @param switchFromTenantId 新的来源租户标识，传 {@code null} 表示清除该键
     * @return 替换后的新上下文
     */
    public LoginContext withSwitchFromTenantId(Long switchFromTenantId) {
        return new LoginContext(
                homeTenantId, currentTenantId, switchFromTenantId, switchMode, currentRole);
    }

    /**
     * 复制上下文并替换切换模式。
     *
     * @param switchMode 新的切换模式，传 {@code null} 表示清除该键
     * @return 替换后的新上下文
     */
    public LoginContext withSwitchMode(SwitchMode switchMode) {
        return new LoginContext(
                homeTenantId, currentTenantId, switchFromTenantId, switchMode, currentRole);
    }

    /**
     * 复制上下文并替换当前角色快照。
     *
     * @param currentRole 新的角色快照，传 {@code null} 表示清除该键
     * @return 替换后的新上下文
     */
    public LoginContext withCurrentRole(CurrentRole currentRole) {
        return new LoginContext(
                homeTenantId, currentTenantId, switchFromTenantId, switchMode, currentRole);
    }
}

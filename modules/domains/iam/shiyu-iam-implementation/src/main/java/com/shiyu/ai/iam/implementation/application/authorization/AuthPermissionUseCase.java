package com.shiyu.ai.iam.implementation.application.authorization;

import com.shiyu.ai.iam.implementation.port.repository.AuthRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 当前租户下的权限码查询：按用户名或用户标识返回其有效权限码集合。
 * 查询范围始终限定在操作者当前租户内；越权查询他人返回空集合
 * （fail-closed），系统异常原样上抛，不再伪装成无权限——鉴权入口
 * 自行决定故障时如何降级，查询入口则把故障如实报给调用方。
 */
@Slf4j
public final class AuthPermissionUseCase {
    /**
     * 权限聚合仓储，查角色/租户的菜单与权限码授权。
     */
    private final AuthRepository authRepository;

    /**
     * 创建权限码查询用例。
     *
     * @param authRepository 按用户名、用户标识或角色码查询权限码的仓储
     */
    public AuthPermissionUseCase(AuthRepository authRepository) {
        this.authRepository = authRepository;
    }

    /**
     * 按用户名查询其在操作者当前租户下的权限码。仓储无结果时返回
     * 空集合；actor 或其租户为空、查询故障时抛异常。
     *
     * @param actor 当前操作主体上下文，取其租户作为查询范围
     * @param username 被查询用户的用户名
     * @return 该用户在当前租户下的权限码列表；无权限时为空集合
     */
    public List<String> getAuthCodes(ActorContext actor, String username) {
        log.info("获取权限编码, usernamePresent={}", username != null);
        Objects.requireNonNull(actor, "actor must not be null");
        TenantId tenantId =
                Objects.requireNonNull(actor.tenantId(), "actor tenantId must not be null");
        List<String> codes = authRepository.selectCodesByUsername(username, tenantId);
        return codes == null || codes.isEmpty() ? new ArrayList<>() : codes;
    }

    /**
     * 按用户标识查询其在当前租户下的权限码。非平台管理员、非父级超管
     * 委派切换状态的操作者只能查询自己，查他人直接返回空集合；委派
     * 切换时按当前角色码在目标租户取码，有当前角色码时按用户与角色
     * 取码，否则取该用户在当前租户的全部权限码。系统异常原样上抛。
     *
     * @param actor 当前操作主体上下文，提供当前租户、当前角色码与管理员标记
     * @param userId 被查询用户的标识
     * @return 权限码列表；越权或无权限时为空集合
     */
    public List<String> getAuthCodesByUserId(ActorContext actor, UserId userId) {
        log.info("获取权限编码, userId={}", userId == null ? null : userId.value());
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
        TenantId currentTenantId =
                Objects.requireNonNull(actor.tenantId(), "actor tenantId must not be null");
        if (!actor.platformAdmin()
                && !actor.parentSuperAdminSwitch()
                && !actor.userId().equals(userId)) {
            log.warn(
                    "拒绝查询其他用户权限, actorUserId={}, targetUserId={}, tenantId={}",
                    actor.userId().value(),
                    userId.value(),
                    actor.tenantId().value());
            return new ArrayList<>();
        }
        String currentRoleCode = actor.activeRoleCode();
        List<String> codes;
        if (actor.parentSuperAdminSwitch() && currentRoleCode != null) {
            codes =
                    authRepository.selectCodesByRoleCodeAndTenant(
                            currentRoleCode, currentTenantId);
        } else if (currentRoleCode != null) {
            codes =
                    authRepository.selectCodesByUserIdAndRoleCode(
                            userId, currentTenantId, currentRoleCode);
        } else {
            codes = authRepository.selectCodesByUserId(userId, currentTenantId);
        }
        return codes == null || codes.isEmpty() ? new ArrayList<>() : codes;
    }

}

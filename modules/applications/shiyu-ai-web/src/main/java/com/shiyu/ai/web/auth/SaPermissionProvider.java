package com.shiyu.ai.web.auth;

import cn.dev33.satoken.stp.StpInterface;

import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.port.repository.AuthRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.UserId;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * Sa-Token 权限/角色数据源：只回答当前请求 ActorContext 本人的权限，且只认其当前生效角色；
 * loginId 与当前用户不一致、角色为空或身份解析失败时返回空集（fail-closed，走 403）；
 * 仓储系统故障（DB 等）上抛走 500，不伪装成无权限。父级超级管理员切换态下按角色在
 * 租户内取全部权限码，否则按用户与角色取。
 */
@Component
@Slf4j
public class SaPermissionProvider implements StpInterface {

    /**
     * IAM 权限/角色码查询仓储。
     */
    private final AuthRepository authRepository;

    /**
     * 注入 IAM 权限仓储，供 Sa-Token 鉴权时回查权限码与角色码。
     *
     * @param authRepository 按用户、角色与租户查询权限码/角色码的仓储。
     */
    public SaPermissionProvider(AuthRepository authRepository) {
        this.authRepository = authRepository;
    }

    /**
     * 返回当前用户在生效角色下的权限码：loginId 须与请求上下文用户一致且角色非空；超级管理员
     * 切换态按角色加租户取全集，否则按用户加租户加角色取。身份不满足返回空集；
     * 仓储系统故障上抛。
     *
     * @param loginId Sa-Token 登录 id（用户 id 的字符串形式）。
     * @param loginType 登录体系标识，本实现不区分。
     * @return 权限码列表；身份不满足上述条件时为空列表。
     * @throws IllegalStateException 权限仓储系统故障时抛出，cause 为原始异常
     */
    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        if (loginId == null) return Collections.emptyList();
        UserId userId;
        ActorContext actor;
        String roleCode;
        try {
            userId = new UserId(Long.parseLong(loginId.toString()));
            actor = ActorContextHttpAdapter.currentActor();
            if (!actor.userId().equals(userId)) return Collections.emptyList();
            roleCode = actor.activeRoleCode();
            if (roleCode == null || roleCode.isBlank()) return Collections.emptyList();
        } catch (RuntimeException e) {
            // 身份解析失败（无请求上下文、loginId 非法）fail-closed 返回空集走 403。
            log.warn("权限查询身份解析失败，返回空集: loginId={}", loginId, e);
            return Collections.emptyList();
        }
        try {
            if (actor.parentSuperAdminSwitch()) {
                return authRepository.selectCodesByRoleCodeAndTenant(roleCode, actor.tenantId());
            }
            return authRepository.selectCodesByUserIdAndRoleCode(
                    userId, actor.tenantId(), roleCode);
        } catch (RuntimeException e) {
            // 仓储系统故障上抛走 500，不伪装成无权限（403）。
            log.error(
                    "权限查询系统故障: loginId={}, tenantId={}, roleCode={}",
                    loginId,
                    actor.tenantId(),
                    roleCode,
                    e);
            throw new IllegalStateException("权限查询失败", e);
        }
    }

    /**
     * 返回当前用户在当前租户下的全部角色码；loginId 与请求上下文用户不一致或身份解析
     * 失败时返回空集；仓储系统故障上抛。
     *
     * @param loginId Sa-Token 登录 id（用户 id 的字符串形式）。
     * @param loginType 登录体系标识，本实现不区分。
     * @return 角色码列表；身份不满足上述条件时为空列表。
     * @throws IllegalStateException 角色仓储系统故障时抛出，cause 为原始异常
     */
    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        if (loginId == null) return Collections.emptyList();
        UserId userId;
        ActorContext actor;
        try {
            actor = ActorContextHttpAdapter.currentActor();
            userId = new UserId(Long.parseLong(loginId.toString()));
            if (!actor.userId().equals(userId)) return Collections.emptyList();
        } catch (RuntimeException e) {
            log.warn("角色查询身份解析失败，返回空集: loginId={}", loginId, e);
            return Collections.emptyList();
        }
        try {
            return authRepository.selectRoleCodesByUserId(userId, actor.tenantId());
        } catch (RuntimeException e) {
            log.error(
                    "角色查询系统故障: loginId={}, tenantId={}",
                    loginId,
                    actor.tenantId(),
                    e);
            throw new IllegalStateException("角色查询失败", e);
        }
    }
}

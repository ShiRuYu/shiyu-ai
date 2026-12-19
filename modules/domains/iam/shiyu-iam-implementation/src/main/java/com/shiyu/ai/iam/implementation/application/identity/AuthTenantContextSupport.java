package com.shiyu.ai.iam.implementation.application.identity;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository;
import com.shiyu.ai.iam.implementation.vo.TenantContextVO;
import com.shiyu.ai.iam.implementation.vo.TenantInfoVO;
import com.shiyu.ai.kernel.context.TenantId;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 编排 认证 租户 Context Support 所属应用流程的输入、协作和业务结果。
 */
public final class AuthTenantContextSupport {
    /**
     * 租户仓储，表示当前对象中的对应属性。
     */
    private final TenantRepository tenantRepository;
    /**
     * 租户角色仓储，表示当前对象中的对应属性。
     */
    private final TenantRoleRepository tenantRoleRepository;

    /**
     * 执行 认证 租户 Context Support 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param tenantRepository 用于完成本次业务处理的 tenantRepository 参数。
     * @param tenantRoleRepository 用于完成本次业务处理的 tenantRoleRepository 参数。
     */
    public AuthTenantContextSupport(
            TenantRepository tenantRepository, TenantRoleRepository tenantRoleRepository) {
        this.tenantRepository = Objects.requireNonNull(tenantRepository, "tenantRepository");
        this.tenantRoleRepository =
                Objects.requireNonNull(tenantRoleRepository, "tenantRoleRepository");
    }

    /**
     * 执行 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param extInfo 用于完成本次业务处理的 extInfo 参数。
     * @return 返回 认证 租户 Context Support 相关操作生成的结果数据。
     */
    public Map<String, Object> parseExtInfo(String extInfo) {
        if (extInfo != null && !extInfo.isEmpty()) {
            Map<String, Object> map = JSONUtils.parseMap(extInfo);
            if (map != null) {
                return map;
            }
        }
        return new LinkedHashMap<>();
    }

    /**
     * 校验或判断 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param item 用于完成本次业务处理的 item 参数。
     * @return 返回本次条件判断是否成立。
     */
    public boolean isActiveAssignment(UserScopeRoleBO item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0)
                && item.getTenantId() != null
                && item.getRoleId() != null;
    }

    /**
     * 校验或判断 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param item 用于完成本次业务处理的 item 参数。
     * @return 返回本次条件判断是否成立。
     */
    public boolean isActiveTenant(TenantBO item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0);
    }

    /**
     * 校验或判断 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param role 用于完成本次业务处理的 role 参数。
     * @return 返回本次条件判断是否成立。
     */
    public boolean isTenantSuperRole(RoleBO role) {
        return role != null
                && ("tenant_super".equals(role.getCode()) || "super".equals(role.getCode()))
                && role.getStatus() != null
                && role.getStatus() == 1
                && (role.getDelFlag() == null || role.getDelFlag() == 0);
    }

    /**
     * 校验或判断 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param assignments 用于完成本次业务处理的 assignments 参数。
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回本次条件判断是否成立。
     */
    public boolean hasTenantAssignment(List<UserScopeRoleBO> assignments, Long tenantId) {
        return tenantId != null
                && assignments != null
                && assignments.stream()
                        .anyMatch(
                                item ->
                                        isActiveAssignment(item)
                                                && tenantId.equals(item.getTenantId())
                                                && hasLiveTenantRole(item));
    }

    /**
     * 判断登录上下文是否构成有效的父级超管委派进入目标租户。
     *
     * @param context 登录上下文，切换模式须为父级超管委派；为 {@code null} 时不成立
     * @param assignments 用户的角色分配，用于确认其在主租户仍持有有效的租户超管角色
     * @param targetTenantId 拟进入的目标租户标识，须不同于主租户且位于主租户后代范围内
     * @return 主、子租户均具备超管角色且范围校验通过时返回 {@code true}，否则返回 {@code false}
     */
    public boolean isDelegatedTenantContext(
            LoginContext context, List<UserScopeRoleBO> assignments, Long targetTenantId) {
        if (context == null || !context.isParentSuperAdmin()) {
            return false;
        }
        Long homeTenantId = context.homeTenantId();
        if (homeTenantId == null
                || targetTenantId == null
                || homeTenantId.equals(targetTenantId)
                || !isTenantInHomeScope(homeTenantId, targetTenantId)
                || assignments == null
                || assignments.stream()
                        .filter(
                                item ->
                                        homeTenantId.equals(item.getTenantId())
                                                && isActiveAssignment(item))
                        .map(UserScopeRoleBO::getRoleId)
                        .map(tenantRoleRepository::selectRoleById)
                        .noneMatch(
                                role ->
                                        role != null
                                                && homeTenantId.equals(role.getTenantId())
                                                && isTenantSuperRole(role))) {
            return false;
        }
        RoleBO childSuperRole = findTenantSuperRole(targetTenantId);
        return childSuperRole != null
                && targetTenantId.equals(childSuperRole.getTenantId())
                && isTenantSuperRole(childSuperRole);
    }

    /**
     * 判断目标租户是否属于主租户的后代范围。
     *
     * @param homeTenantId 主租户标识。
     * @param targetTenantId 目标租户标识。
     * @return 目标租户位于主租户后代范围内时返回 true。
     */
    public boolean isTenantInHomeScope(Long homeTenantId, Long targetTenantId) {
        return homeTenantId != null
                && targetTenantId != null
                && tenantRepository
                        .selectDescendantIds(new TenantId(homeTenantId))
                        .contains(targetTenantId);
    }

    /**
     * 解析或路由 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param extInfo 用于完成本次业务处理的 extInfo 参数。
     * @param assignments 用于完成本次业务处理的 assignments 参数。
     * @return 返回 认证 租户 Context Support 相关操作生成的结果数据。
     */
    public Long resolveCurrentTenantId(String extInfo, List<UserScopeRoleBO> assignments) {
        if (extInfo != null && !extInfo.isEmpty()) {
            try {
                LoginContext context = LoginContextCodec.decode(extInfo);
                Long currentTenantId = context.currentTenantId();
                if (currentTenantId != null
                        && (hasTenantAssignment(assignments, currentTenantId)
                                || isDelegatedTenantContext(
                                        context, assignments, currentTenantId))) {
                    return currentTenantId;
                }
            } catch (Exception ignored) {
            }
        }
        if (assignments == null || assignments.isEmpty()) {
            return null;
        }
        return assignments.stream()
                .filter(this::isActiveAssignment)
                .filter(this::hasLiveTenantRole)
                .map(UserScopeRoleBO::getTenantId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * 查询 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回 认证 租户 Context Support 相关操作生成的结果数据。
     */
    public RoleBO findTenantSuperRole(Long tenantId) {
        return tenantId == null
                ? null
                : tenantRoleRepository.selectTenantSuperRole(new TenantId(tenantId));
    }

    /**
     * 构建或转换 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param oldExtInfo 用于完成本次业务处理的 oldExtInfo 参数。
     * @param currentRole 用于完成本次业务处理的 currentRole 参数。
     * @param currentTenantId 当前操作涉及的租户标识。
     * @param now 用于完成本次业务处理的 now 参数。
     * @param loginIp 用于完成本次业务处理的 loginIp 参数。
     * @return 返回 认证 租户 Context Support 相关操作生成的结果数据。
     */
    public Map<String, Object> buildExtInfo(
            String oldExtInfo,
            RoleBO currentRole,
            Long currentTenantId,
            LocalDateTime now,
            String loginIp) {
        Map<String, Object> extInfoMap = parseExtInfo(oldExtInfo);
        extInfoMap.put("lastLoginTime", now.toString());
        extInfoMap.put("lastLoginIp", loginIp);
        LoginContext context = LoginContextCodec.decode(extInfoMap);
        if (currentRole != null) {
            context =
                    context.withCurrentRole(
                            new LoginContext.CurrentRole(
                                    currentRole.getId(),
                                    currentRole.getName(),
                                    currentRole.getCode()));
        }
        if (currentTenantId != null) {
            context = context.withCurrentTenantId(currentTenantId);
        }
        LoginContextCodec.applyTo(context, extInfoMap);
        return extInfoMap;
    }

    /**
     * 构建或转换 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param assignments 用于完成本次业务处理的 assignments 参数。
     * @param currentTenantId 当前操作涉及的租户标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<TenantContextVO> buildSubTenantList(
            List<UserScopeRoleBO> assignments, Long currentTenantId) {
        if (assignments == null || assignments.isEmpty()) {
            return new ArrayList<>();
        }
        List<UserScopeRoleBO> filtered =
                assignments.stream()
                        .filter(this::isActiveAssignment)
                        .filter(
                                item ->
                                        currentTenantId == null
                                                || currentTenantId.equals(item.getTenantId()))
                        .toList();
        List<TenantContextVO> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (UserScopeRoleBO assignment : filtered) {
            if (seen.contains(assignment.getTenantId())) {
                continue;
            }
            TenantBO tenant =
                    tenantRoleRepository.selectTenantById(new TenantId(assignment.getTenantId()));
            RoleBO role = tenantRoleRepository.selectRoleById(assignment.getRoleId());
            if (isActiveTenant(tenant)
                    && assignment.getTenantId().equals(tenant.getId())
                    && isActiveRole(role)
                    && assignment.getTenantId().equals(role.getTenantId())) {
                seen.add(assignment.getTenantId());
                result.add(
                        TenantContextVO.builder()
                                .tenantId(assignment.getTenantId())
                                .tenantName(tenant.getName())
                                .roleCode(role.getCode())
                                .build());
            }
        }
        return result;
    }

    /**
     * 构建或转换 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param assignments 用于完成本次业务处理的 assignments 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<TenantInfoVO> buildTenantList(List<UserScopeRoleBO> assignments) {
        if (assignments == null || assignments.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> tenantIds =
                assignments.stream()
                        .filter(this::isActiveAssignment)
                        .filter(this::hasLiveTenantRole)
                        .map(UserScopeRoleBO::getTenantId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        List<TenantInfoVO> result = new ArrayList<>();
        for (Long tenantId : tenantIds) {
            TenantBO tenant = tenantRoleRepository.selectTenantById(new TenantId(tenantId));
            if (isActiveTenant(tenant)) {
                TenantInfoVO vo = new TenantInfoVO();
                vo.setId(tenant.getId());
                vo.setCode(tenant.getCode());
                vo.setName(tenant.getName());
                vo.setPathName(tenant.getName());
                result.add(vo);
            }
        }
        return result;
    }

    /**
     * 构建或转换 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param scopeRootTenantId 当前操作涉及的租户标识。
     * @param returnTenantId 当前操作涉及的租户标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<TenantInfoVO> buildScopedTenantList(Long scopeRootTenantId, Long returnTenantId) {
        Map<Long, TenantInfoVO> result = new LinkedHashMap<>();
        Set<Long> visibleTenantIds =
                new LinkedHashSet<>(
                        tenantRepository.selectDescendantIds(new TenantId(scopeRootTenantId)));
        if (returnTenantId != null) {
            visibleTenantIds.add(returnTenantId);
        }
        for (TenantBO tenant : tenantRepository.selectAll()) {
            if (!isActiveTenant(tenant) || !visibleTenantIds.contains(tenant.getId())) {
                continue;
            }
            TenantInfoVO vo = new TenantInfoVO();
            vo.setId(tenant.getId());
            vo.setCode(tenant.getCode());
            vo.setName(tenant.getName());
            vo.setPathName(buildTenantPath(tenant.getId()));
            result.put(tenant.getId(), vo);
        }
        return new ArrayList<>(result.values());
    }

    /**
     * 构建或转换 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回 认证 租户 Context Support 相关操作生成的结果数据。
     */
    public String buildTenantPath(Long tenantId) {
        List<TenantBO> all = tenantRepository.selectAll();
        Map<Long, TenantBO> byId =
                all.stream()
                        .filter(item -> item.getId() != null)
                        .collect(
                                Collectors.toMap(
                                        TenantBO::getId, item -> item, (first, ignored) -> first));
        LinkedList<String> names = new LinkedList<>();
        TenantBO current = byId.get(tenantId);
        Set<Long> visited = new HashSet<>();
        while (current != null && visited.add(current.getId())) {
            names.addFirst(current.getName());
            current = current.getParentId() == null ? null : byId.get(current.getParentId());
        }
        return String.join(" / ", names);
    }

    /**
     * 解析或路由 认证 租户 Context Support 相关业务数据，并返回处理结果。
     *
     * @param roleId 用于定位role的标识。
     * @param roles 用于完成本次业务处理的 roles 参数。
     * @param assignments 用于完成本次业务处理的 assignments 参数。
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回 认证 租户 Context Support 相关操作生成的结果数据。
     */
    public RoleBO resolveCurrentRoleForTenant(
            Long roleId, List<RoleBO> roles, List<UserScopeRoleBO> assignments, Long tenantId) {
        if (roles == null || roles.isEmpty() || tenantId == null || assignments == null) {
            return null;
        }
        Set<Long> allowedRoleIds =
                assignments.stream()
                        .filter(
                                item ->
                                        tenantId.equals(item.getTenantId())
                                                && isActiveAssignment(item))
                        .map(UserScopeRoleBO::getRoleId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        return roles.stream()
                .filter(role -> allowedRoleIds.contains(role.getId()))
                .filter(role -> tenantId.equals(role.getTenantId()))
                .filter(this::isActiveRole)
                .filter(role -> roleId == null || roleId.equals(role.getId()))
                .findFirst()
                .orElseGet(
                        () ->
                                roles.stream()
                                        .filter(role -> allowedRoleIds.contains(role.getId()))
                                        .filter(role -> tenantId.equals(role.getTenantId()))
                                        .filter(this::isActiveRole)
                                        .findFirst()
                                        .orElse(null));
    }

    private boolean isActiveRole(RoleBO role) {
        return role != null
                && role.getStatus() != null
                && role.getStatus() == 1
                && (role.getDelFlag() == null || role.getDelFlag() == 0);
    }

    private boolean hasLiveTenantRole(UserScopeRoleBO assignment) {
        RoleBO role = tenantRoleRepository.selectRoleById(assignment.getRoleId());
        return isActiveRole(role) && assignment.getTenantId().equals(role.getTenantId());
    }
}

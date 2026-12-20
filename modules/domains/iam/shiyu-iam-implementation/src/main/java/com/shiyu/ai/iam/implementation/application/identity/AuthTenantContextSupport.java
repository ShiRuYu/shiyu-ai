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

import lombok.extern.slf4j.Slf4j;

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
 * 登录租户上下文的共享判定与组装：解析用户 ext_info 中的登录上下文，
 * 判定角色分配、租户、超级管理员角色是否有效，解析当前租户与当前
 * 角色，并构建登录响应中的租户列表。供登录、租户/角色切换等用例共用，
 * 本身不写库；所有有效性判定都以当前仓储数据为准，不信任 ext_info
 * 中保存的旧状态。
 */
@Slf4j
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
     * 创建租户上下文支持组件，两个仓储均不允许为 {@code null}。
     *
     * @param tenantRepository 租户仓储，用于后代范围与全量租户查询
     * @param tenantRoleRepository 租户与角色仓储，用于有效性复核
     */
    public AuthTenantContextSupport(
            TenantRepository tenantRepository, TenantRoleRepository tenantRoleRepository) {
        this.tenantRepository = Objects.requireNonNull(tenantRepository, "tenantRepository");
        this.tenantRoleRepository =
                Objects.requireNonNull(tenantRoleRepository, "tenantRoleRepository");
    }

    /**
     * 把用户 ext_info 的 JSON 文本解析为可修改的键值映射。
     *
     * @param extInfo ext_info 原始 JSON 文本，可为 {@code null} 或空串
     * @return 解析出的映射；文本为空或解析结果为空时返回空的 LinkedHashMap
     */
    public Map<String, Object> parseExtInfo(String extInfo) {
        return parseExtInfo(null, extInfo);
    }

    /**
     * 同 {@link #parseExtInfo(String)}，解析失败时记 warn 带 userId 后原样抛出：
     * 损坏的 ext_info 不能静默当空映射处理，否则随后写回会抹掉其中的
     * tokens/sessions；失败由调用方按系统异常口径处理，堆栈在调用方日志。
     *
     * @param userId ext_info 所属用户标识，可为 {@code null}（调用方无此上下文时）
     * @param extInfo ext_info 原始 JSON 文本，可为 {@code null} 或空串
     * @return 解析出的映射；文本为空或解析结果为空时返回空的 LinkedHashMap
     */
    public Map<String, Object> parseExtInfo(Long userId, String extInfo) {
        if (extInfo != null && !extInfo.isEmpty()) {
            Map<String, Object> map;
            try {
                map = JSONUtils.parseMap(extInfo);
            } catch (RuntimeException e) {
                log.warn(
                        "用户 ext_info 解析失败: userId={}, extInfoLength={}, errorType={},"
                                + " errorMessage={}",
                        userId,
                        extInfo.length(),
                        e.getClass().getSimpleName(),
                        e.getMessage());
                throw e;
            }
            if (map != null) {
                return map;
            }
        }
        return new LinkedHashMap<>();
    }

    /**
     * 判断一条用户作用域角色分配当前是否有效：状态启用、未删除，
     * 且租户与角色标识齐全。
     *
     * @param item 待判定的角色分配，可为 {@code null}
     * @return 分配有效返回 {@code true}，否则返回 {@code false}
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
     * 判断租户当前是否可用：状态启用且未删除。
     *
     * @param item 待判定的租户，可为 {@code null}
     * @return 租户启用且未删除返回 {@code true}，否则返回 {@code false}
     */
    public boolean isActiveTenant(TenantBO item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0);
    }

    /**
     * 判断角色是否为可用的租户超级管理员角色：编码为 tenant_super 或
     * super、状态启用且未删除。此判定不核对角色所属租户，调用方需
     * 另行确认租户归属。
     *
     * @param role 待判定的角色，可为 {@code null}
     * @return 是启用的超级管理员角色返回 {@code true}，否则返回 {@code false}
     */
    public boolean isTenantSuperRole(RoleBO role) {
        return role != null
                && ("tenant_super".equals(role.getCode()) || "super".equals(role.getCode()))
                && role.getStatus() != null
                && role.getStatus() == 1
                && (role.getDelFlag() == null || role.getDelFlag() == 0);
    }

    /**
     * 判断用户在指定租户是否仍有有效归属：存在一条该租户下的有效
     * 分配，且分配指向的角色仍启用、未删除并属于同一租户。
     *
     * @param assignments 用户的全部角色分配，可为 {@code null}
     * @param tenantId 要核对归属的租户标识
     * @return 有有效归属返回 {@code true}，否则返回 {@code false}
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
     * 解析用户当前应进入的租户：优先取 ext_info 保存的当前租户，但须
     * 仍有该租户的有效归属，或构成有效的主租户超管委派上下文；保存值
     * 失效、缺失或解析失败时，回退到第一条角色仍有效的有效分配所在
     * 租户。
     *
     * @param extInfo 用户 ext_info 原始 JSON 文本，可为 {@code null}
     * @param assignments 用户的全部角色分配
     * @return 当前租户标识；无任何有效归属时返回 {@code null}
     */
    public Long resolveCurrentTenantId(String extInfo, List<UserScopeRoleBO> assignments) {
        return resolveCurrentTenantId(null, extInfo, assignments);
    }

    /**
     * 同 {@link #resolveCurrentTenantId(String, List)}，ext_info 解析失败时记 warn
     * 带 userId 并回退到分配推导（只读路径，容错合理）；委派判定中的仓储
     * 系统故障不再被一并吞掉，原样向上抛由调用方区分。
     *
     * @param userId ext_info 所属用户标识，可为 {@code null}
     * @param extInfo 用户 ext_info 原始 JSON 文本，可为 {@code null}
     * @param assignments 用户的全部角色分配
     * @return 当前租户标识；无任何有效归属时返回 {@code null}
     */
    public Long resolveCurrentTenantId(
            Long userId, String extInfo, List<UserScopeRoleBO> assignments) {
        if (extInfo != null && !extInfo.isEmpty()) {
            LoginContext context = null;
            try {
                context = LoginContextCodec.decode(extInfo);
            } catch (RuntimeException e) {
                log.warn(
                        "用户 ext_info 解析失败，回退按角色分配推导当前租户: userId={},"
                                + " extInfoLength={}, errorType={}, errorMessage={}",
                        userId,
                        extInfo.length(),
                        e.getClass().getSimpleName(),
                        e.getMessage());
            }
            if (context != null) {
                Long currentTenantId = context.currentTenantId();
                if (currentTenantId != null
                        && (hasTenantAssignment(assignments, currentTenantId)
                                || isDelegatedTenantContext(
                                        context, assignments, currentTenantId))) {
                    return currentTenantId;
                }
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
     * 查询指定租户的超级管理员角色，供父级超管委派进入时借用。
     *
     * @param tenantId 目标租户标识，可为 {@code null}
     * @return 该租户的超级管理员角色；tenantId 为空或未配置时返回 {@code null}
     */
    public RoleBO findTenantSuperRole(Long tenantId) {
        return tenantId == null
                ? null
                : tenantRoleRepository.selectTenantSuperRole(new TenantId(tenantId));
    }

    /**
     * 在旧 ext_info 基础上组装登录后要持久化的新 ext_info：保留原有
     * 键值，更新最后登录时间与 IP，并写入当前角色与当前租户（为空时
     * 保留旧值）。返回的映射由调用方序列化后写回用户记录。
     *
     * @param oldExtInfo 登录前保存的 ext_info JSON 文本，可为 {@code null}
     * @param currentRole 本次登录确定的当前角色，可为 {@code null}
     * @param currentTenantId 本次登录确定的当前租户标识，可为 {@code null}
     * @param now 本次登录时间，不能为 {@code null}
     * @param loginIp 本次登录 IP
     * @return 更新后的 ext_info 键值映射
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
     * 构建登录响应中的租户上下文列表：取用户在当前租户下的有效分配
     * （currentTenantId 为空时取全部有效分配），按租户去重，只保留
     * 租户启用、角色启用且角色属于该租户的条目，角色码取该租户下
     * 第一条有效分配的角色。
     *
     * @param assignments 用户的全部角色分配，可为 {@code null}
     * @param currentTenantId 当前租户标识，为 {@code null} 时不按租户过滤
     * @return 租户标识、名称与角色码组成的列表；无有效分配时为空集合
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
     * 构建用户可切换的租户列表：取有效分配且角色仍有效的租户去重，
     * 只保留启用租户；路径名暂以租户名本身填充，不含上级层级。
     *
     * @param assignments 用户的全部角色分配，可为 {@code null}
     * @return 可切换租户列表；无有效分配时为空集合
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
     * 构建超级管理员可见范围内的租户列表：范围根租户的整棵子树
     * （含根自身）加上返回入口租户，只保留启用租户，路径名为从根
     * 到该租户的完整层级名。供主租户超管列出可委派切换的租户。
     *
     * @param scopeRootTenantId 可见范围的根租户标识，不能为 {@code null}
     * @param returnTenantId 额外附带的返回入口租户（如主租户），可为 {@code null}
     * @return 范围内启用租户列表，按租户去重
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
     * 拼出租户的层级路径名：沿 parentId 逐级上溯到根，名称以
     * " / " 连接；上溯时做环路保护，父级缺失即停止。
     *
     * @param tenantId 要拼路径的租户标识
     * @return 形如"根租户 / 子租户"的路径名；租户不存在时返回空串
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
     * 在指定租户内解析当前角色：候选限于用户在该租户有有效分配、
     * 角色属于该租户且启用的角色；优先取 roleId 指定的角色，指定
     * 角色不在候选内或未指定时取候选中的第一个。
     *
     * @param roleId 期望的当前角色标识，可为 {@code null}
     * @param roles 用户拥有的角色集合
     * @param assignments 用户的全部角色分配
     * @param tenantId 当前租户标识
     * @return 解析出的当前角色；无候选或入参为空时返回 {@code null}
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

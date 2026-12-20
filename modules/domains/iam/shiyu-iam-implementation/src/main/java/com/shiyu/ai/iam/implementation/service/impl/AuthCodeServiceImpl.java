package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.api.request.AuthCodeRequest;
import com.shiyu.ai.iam.implementation.api.response.AuthCodeResponse;
import com.shiyu.ai.iam.implementation.application.assembler.AuthCodeAssembler;
import com.shiyu.ai.iam.implementation.domain.model.AuthCodeBO;
import com.shiyu.ai.iam.implementation.domain.model.RoleScopeAuthCodeBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantAuthCodeBO;
import com.shiyu.ai.iam.implementation.port.repository.AuthCodeRepository;
import com.shiyu.ai.iam.implementation.port.repository.RoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.request.AuthCodePageRequest;
import com.shiyu.ai.iam.implementation.service.AuthCodeService;
import com.shiyu.ai.iam.implementation.vo.AuthCodeOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 权限码管理：维护全局唯一的权限编码、其在各租户的可用范围，以及角色在租户作用域内的授权。
 * 跨租户授权仅限当前租户的后代租户，且角色须归属目标租户、目标租户须启用未删除。
 */
@Service
public class AuthCodeServiceImpl implements AuthCodeService {
    /**
     * 权限码仓储，维护权限码及其角色/租户授权。
     */
    private final AuthCodeRepository authCodeRepository;
    /**
     * 角色仓储，维护角色及其菜单/权限码授权。
     */
    private final RoleRepository roleRepository;
    /**
     * 租户仓储，查租户及其菜单/权限码授权。
     */
    private final TenantRepository tenantRepository;

    /**
     * 注入权限码、角色与租户仓储。
     *
     * @param authCodeRepository 权限码及租户绑定、角色授权的仓储
     * @param roleRepository 校验角色归属租户的仓储
     * @param tenantRepository 校验目标租户状态与后代范围的仓储
     */
    public AuthCodeServiceImpl(
            AuthCodeRepository authCodeRepository,
            RoleRepository roleRepository,
            TenantRepository tenantRepository) {
        this.authCodeRepository = authCodeRepository;
        this.roleRepository = roleRepository;
        this.tenantRepository = tenantRepository;
    }

    /**
     * 列出当前租户可用的全部权限码选项，编码按冒号拆为 module / resource / action。
     *
     * @param actor 当前操作主体，决定查询的租户，不可为 null
     * @return 当前租户可用权限码选项，无数据时为空集合
     */
    @Override
    public List<AuthCodeOptionVO> list(ActorContext actor) {
        actor = requireActor(actor);
        return authCodeRepository.selectByTenantId(actor.tenantId()).stream()
                .map(this::toOption)
                .toList();
    }

    /**
     * 查询角色在指定租户下已授予的权限码字符串，去重且过滤空值。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param roleId 目标角色标识
     * @param tenantId 授权所在的租户
     * @return 已授权限码字符串集合
     * @throws IllegalArgumentException 角色不属于目标租户、目标租户停用/删除或不在当前租户后代范围内时
     */
    @Override
    public List<String> listRoleAuthCodes(ActorContext actor, Long roleId, TenantId tenantId) {
        actor = requireActor(actor);
        if (!isValidScope(actor, roleId, tenantId)) {
            throw new IllegalArgumentException("角色不属于当前租户作用域");
        }
        return authCodeRepository.selectByRoleIdAndTenantId(roleId, tenantId).stream()
                .map(AuthCodeBO::getCode)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * 权限码下拉选项入口，行为与 {@link #list(ActorContext)} 一致。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @return 当前租户可用权限码选项
     */
    @Override
    public List<AuthCodeOptionVO> options(ActorContext actor) {
        return list(actor);
    }

    /**
     * 新建权限码并绑定到当前租户：编码须非空、长度不超过 64，查重时去空白且须全局唯一；
     * 本体以启用、未删除状态落库后，再写入当前租户的可用绑定，整个过程在同一事务内。
     *
     * @param actor 当前操作主体，新权限码绑定其所在租户
     * @param request 权限码编码、名称等创建字段
     * @return 已保存的权限码
     * @throws IllegalArgumentException 编码为空、超长或已存在时
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthCodeResponse create(ActorContext actor, AuthCodeRequest request) {
        actor = requireActor(actor);
        AuthCodeBO authCode = AuthCodeAssembler.toBO(request);
        validateCode(authCode);
        if (authCodeRepository.existsByCode(authCode.getCode().trim(), null)) {
            throw new IllegalArgumentException("权限编码已存在");
        }
        TenantId tenantId = actor.tenantId();
        authCode.setStatus(1);
        authCode.setDelFlag(0);
        authCode.setCreateTime(LocalDateTime.now());
        AuthCodeBO saved = authCodeRepository.insert(authCode);
        TenantAuthCodeBO assignment = new TenantAuthCodeBO();
        assignment.setTenantId(tenantId.value());
        assignment.setAuthCodeId(saved.getId());
        assignment.setStatus(1);
        authCodeRepository.insertTenantCode(assignment);
        return AuthCodeAssembler.toResponse(saved);
    }

    /**
     * 更新当前租户可用的权限码：编码须合法且全局唯一（排除自身）；
     * 保留原状态、删除标记与创建时间，只刷新更新时间。
     *
     * @param actor 当前操作主体，决定可更新的租户范围
     * @param id 待更新权限码标识
     * @param request 更新后的编码、名称等字段
     * @return 更新成功为 true；权限码不存在或当前租户不可用为 false
     * @throws IllegalArgumentException 编码为空、超长或与他人重复时
     */
    @Override
    public boolean update(ActorContext actor, Long id, AuthCodeRequest request) {
        actor = requireActor(actor);
        AuthCodeBO incoming = AuthCodeAssembler.toBO(request);
        AuthCodeBO existing = authCodeRepository.selectById(id);
        TenantId tenantId = actor.tenantId();
        if (existing == null || !authCodeRepository.isAvailable(id, tenantId)) {
            return false;
        }
        validateCode(incoming);
        if (authCodeRepository.existsByCode(incoming.getCode().trim(), id)) {
            throw new IllegalArgumentException("权限编码已存在");
        }
        incoming.setId(id);
        incoming.setStatus(existing.getStatus());
        incoming.setDelFlag(existing.getDelFlag());
        incoming.setCreateTime(existing.getCreateTime());
        incoming.setUpdateTime(LocalDateTime.now());
        authCodeRepository.update(incoming);
        return true;
    }

    /**
     * 解除权限码与当前租户的绑定；若已无任何租户有效绑定，再逻辑删除权限码本体。
     *
     * @param actor 当前操作主体，决定解除绑定的租户
     * @param id 待删除权限码标识
     * @return 删除成功为 true；权限码不存在或当前租户不可用为 false
     * @throws IllegalStateException 权限码仍分配给角色、须先取消授权时
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean delete(ActorContext actor, Long id) {
        actor = requireActor(actor);
        AuthCodeBO existing = authCodeRepository.selectById(id);
        TenantId tenantId = actor.tenantId();
        if (existing == null || !authCodeRepository.isAvailable(id, tenantId)) {
            return false;
        }
        if (authCodeRepository.hasRoleAssignments(id)) {
            throw new IllegalStateException("权限码已分配给角色，请先取消授权");
        }
        authCodeRepository.deleteTenantCode(tenantId, id);
        if (authCodeRepository.countActiveTenantLinks(id) == 0) {
            existing.setDelFlag(1);
            existing.setUpdateTime(LocalDateTime.now());
            authCodeRepository.update(existing);
        }
        return true;
    }

    /**
     * 为角色增量授予权限码：入参去重后须全部是目标租户可用码，否则整体拒绝不写入；
     * 已授予的跳过，只插入新增授权。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param roleId 被授权角色标识
     * @param tenantId 授权所在的租户
     * @param authCodeIds 待授予的权限码标识集合，为空或含不可用码时拒绝
     * @return 授权成功为 true；作用域无效、入参为空或含不可用码为 false
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean grant(
            ActorContext actor, Long roleId, TenantId tenantId, List<Long> authCodeIds) {
        actor = requireActor(actor);
        if (!isValidScope(actor, roleId, tenantId)
                || authCodeIds == null
                || authCodeIds.isEmpty()) {
            return false;
        }
        List<Long> distinctIds = authCodeIds.stream().filter(Objects::nonNull).distinct().toList();
        List<AuthCodeBO> valid = authCodeRepository.selectAvailableByIds(distinctIds, tenantId);
        if (valid.size() != distinctIds.size()) {
            return false;
        }
        Set<Long> existing =
                new HashSet<>(
                        authCodeRepository.selectByRoleIdAndTenantId(roleId, tenantId).stream()
                                .map(AuthCodeBO::getId)
                                .toList());
        LocalDateTime now = LocalDateTime.now();
        List<RoleScopeAuthCodeBO> records =
                distinctIds.stream()
                        .filter(id -> !existing.contains(id))
                        .map(
                                id -> {
                                    RoleScopeAuthCodeBO item = new RoleScopeAuthCodeBO();
                                    item.setRoleId(roleId);
                                    item.setAuthCodeId(id);
                                    item.setTenantId(tenantId.value());
                                    item.setStatus(1);
                                    item.setDelFlag(0);
                                    item.setCreateTime(now);
                                    item.setUpdateTime(now);
                                    return item;
                                })
                        .toList();
        authCodeRepository.insertRoleAssignments(records);
        return true;
    }

    /**
     * 全量替换角色的权限码集合：按编码字符串匹配目标租户可用码，任一编码不存在则整体拒绝不改动；
     * 先删旧授权再插入新集合，空集合表示清空授权。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param roleId 被授权角色标识
     * @param tenantId 授权所在的租户
     * @param authCodes 目标权限码字符串集合，null 按空集合处理
     * @return 替换成功为 true；作用域无效或含不可用编码为 false
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean replace(
            ActorContext actor, Long roleId, TenantId tenantId, List<String> authCodes) {
        actor = requireActor(actor);
        if (!isValidScope(actor, roleId, tenantId)) {
            return false;
        }
        List<String> target =
                authCodes == null
                        ? List.of()
                        : authCodes.stream()
                                .filter(Objects::nonNull)
                                .map(String::trim)
                                .filter(s -> !s.isEmpty())
                                .distinct()
                                .toList();
        List<AuthCodeBO> valid =
                target.isEmpty()
                        ? List.of()
                        : authCodeRepository.selectByTenantId(tenantId).stream()
                                .filter(a -> target.contains(a.getCode()))
                                .toList();
        if (valid.size() != target.size()) {
            return false;
        }
        authCodeRepository.deleteRoleAssignments(roleId, tenantId, null);
        if (!valid.isEmpty()) {
            LocalDateTime now = LocalDateTime.now();
            authCodeRepository.insertRoleAssignments(
                    valid.stream()
                            .map(
                                    a -> {
                                        RoleScopeAuthCodeBO item = new RoleScopeAuthCodeBO();
                                        item.setRoleId(roleId);
                                        item.setAuthCodeId(a.getId());
                                        item.setTenantId(tenantId.value());
                                        item.setStatus(1);
                                        item.setDelFlag(0);
                                        item.setCreateTime(now);
                                        item.setUpdateTime(now);
                                        return item;
                                    })
                            .toList());
        }
        return true;
    }

    /**
     * 撤销角色在目标租户下的单个权限码授权；原本未授予时删除无记录，仍返回成功。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param roleId 被撤销授权的角色标识
     * @param tenantId 授权所在的租户
     * @param authCodeId 待撤销的权限码标识
     * @return 撤销成功为 true；作用域无效为 false
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean revoke(ActorContext actor, Long roleId, TenantId tenantId, Long authCodeId) {
        actor = requireActor(actor);
        if (!isValidScope(actor, roleId, tenantId)) {
            return false;
        }
        authCodeRepository.deleteRoleAssignments(roleId, tenantId, authCodeId);
        return true;
    }

    /**
     * 在当前租户可用权限码内按编码、名称子串过滤，按标识升序做内存分页；
     * 页码或页大小缺失/小于 1 时分别默认 1 和 10。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @param request 编码、名称过滤条件与分页参数
     * @return 当前页权限码选项及过滤后的总数
     */
    @Override
    public PageData<AuthCodeOptionVO> page(ActorContext actor, AuthCodePageRequest request) {
        actor = requireActor(actor);
        List<AuthCodeOptionVO> items =
                authCodeRepository.selectByTenantId(actor.tenantId()).stream()
                        .filter(
                                a ->
                                        request.getCode() == null
                                                || request.getCode().isBlank()
                                                || (a.getCode() != null
                                                        && a.getCode().contains(request.getCode())))
                        .filter(
                                a ->
                                        request.getName() == null
                                                || request.getName().isBlank()
                                                || (a.getName() != null
                                                        && a.getName().contains(request.getName())))
                        .sorted(
                                Comparator.comparing(
                                        AuthCodeBO::getId, Comparator.nullsLast(Long::compareTo)))
                        .map(this::toOption)
                        .toList();
        int page = request.getPageNum() == null || request.getPageNum() < 1
                ? 1 : request.getPageNum();
        int size = request.getPageSize() == null || request.getPageSize() < 1
                ? 10 : request.getPageSize();
        int from = (int) Math.min(((long) page - 1) * size, items.size());
        int to = (int) Math.min((long) from + size, items.size());
        return new PageData<>(items.subList(from, to), items.size());
    }

    private void validateCode(AuthCodeBO authCode) {
        if (authCode == null
                || authCode.getCode() == null
                || authCode.getCode().isBlank()
                || authCode.getCode().length() > 64) {
            throw new IllegalArgumentException("权限编码不能为空且长度不能超过64");
        }
    }

    private AuthCodeOptionVO toOption(AuthCodeBO authCode) {
        String[] parts = authCode.getCode() == null ? new String[0] : authCode.getCode().split(":");
        AuthCodeOptionVO option = new AuthCodeOptionVO();
        option.setId(authCode.getId());
        option.setName(authCode.getName());
        option.setCode(authCode.getCode());
        option.setModule(parts.length > 0 ? parts[0] : "");
        option.setAction(parts.length > 1 ? parts[parts.length - 1] : "");
        option.setResource(
                parts.length > 2
                        ? String.join(":", java.util.Arrays.copyOfRange(parts, 1, parts.length - 1))
                        : "");
        option.setStatus(authCode.getStatus());
        option.setCreateTime(authCode.getCreateTime());
        return option;
    }

    private boolean isValidScope(ActorContext actor, Long roleId, TenantId tenantId) {
        Long currentTenantId = actor.tenantId().value();
        if (tenantId == null) return false;
        Long requestedTenantId = tenantId.value();
        if (!roleRepository.isRoleOwnedByTenant(roleId, tenantId)) {
            return false;
        }
        var tenant = tenantRepository.selectById(requestedTenantId);
        return tenant != null
                && tenant.getStatus() != null
                && tenant.getStatus() == 1
                && (tenant.getDelFlag() == null || tenant.getDelFlag() == 0)
                && tenantRepository
                        .selectDescendantIds(new TenantId(currentTenantId))
                        .contains(requestedTenantId);
    }

    private static ActorContext requireActor(ActorContext actor) {
        return Objects.requireNonNull(actor, "actor context is required");
    }
}

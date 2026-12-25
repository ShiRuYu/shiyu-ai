package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.contract.module.TenantModuleAccessProvisioning;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.request.TenantRequest;
import com.shiyu.ai.iam.implementation.service.TenantService;
import com.shiyu.ai.iam.implementation.vo.TenantVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 租户管理服务实现：维护租户层级树并按可见范围隔离访问。
 *
 * <p>无归属租户的平台管理员可见全部租户；其余操作者只能访问当前租户及其后代。创建租户后在新租户作用域内
 * 初始化安全数据与模块默认状态，删除则级联清理该租户数据。
 */
@Slf4j
@Service
public class TenantServiceImpl implements TenantService {
    /**
     * 列出当前操作者可见的全部租户：无归属租户的平台管理员返回所有租户，其余仅返回当前租户及其后代。
     *
     * @param actor 当前操作者上下文，决定可见租户范围；为空时抛 {@link IllegalArgumentException}
     * @return 可见租户视图列表
     */
    @Override
    public List<TenantVO> allTenantsView(ActorContext actor) {
        return MapstructUtils.convert(getAllTenants(requireActor(actor)), TenantVO.class);
    }

    /**
     * 查询单个租户详情，目标必须在操作者可见范围内（当前租户及其后代，平台管理员不限）。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link IllegalArgumentException}
     * @param id 目标租户 ID
     * @return 租户视图；ID 无效、目标不可见或不存在时返回 {@code null}
     */
    @Override
    public TenantVO detailView(ActorContext actor, Long id) {
        ActorContext currentActor = requireActor(actor);
        TenantId targetTenantId = toTenantId(id);
        return MapstructUtils.convert(
                targetTenantId == null ? null : getTenantById(currentActor, targetTenantId),
                TenantVO.class);
    }

    /**
     * 创建租户（事务内）：编码须全局唯一，父租户缺省为当前租户、显式指定时必须在可见范围内，状态缺省为启用（1）。
     * 落库后切换到新租户作用域，初始化其安全数据与模块默认状态。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link IllegalArgumentException}
     * @param request 租户字段（编码、名称、父租户、状态等）
     * @return 创建成功返回 {@code true}；编码已被占用或父租户越界返回 {@code false}；落库未返回 ID 时抛
     *     {@link IllegalStateException}
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean createTenant(ActorContext actor, TenantRequest request) {
        return createTenant(requireActor(actor), MapstructUtils.convert(request, TenantBO.class));
    }

    /**
     * 更新租户：目标须在可见范围内；改父租户时新父级须可见且不能是目标自身或其后代（防层级成环）；
     * 改编码时新编码不能被其他租户占用。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link IllegalArgumentException}
     * @param id 目标租户 ID
     * @param request 待更新的租户字段
     * @return 更新成功返回 {@code true}；ID 无效、目标不存在或不可见、父级不合法、编码冲突时返回 {@code false}
     */
    @Override
    public boolean updateTenant(ActorContext actor, Long id, TenantRequest request) {
        ActorContext currentActor = requireActor(actor);
        TenantId targetTenantId = toTenantId(id);
        return targetTenantId != null
                && updateTenant(
                        currentActor,
                        targetTenantId,
                        MapstructUtils.convert(request, TenantBO.class));
    }

    /**
     * 租户仓储，表示当前对象中的对应属性。
     */
    private final TenantRepository tenantRepository;
    private final TenantModuleAccessProvisioning tenantModuleAccessProvisioning;

    /**
     * 仅注入租户仓储的构造器，模块默认状态初始化为空操作（供测试或无模块装配场景使用）。
     *
     * @param tenantRepository 租户数据仓储
     */
    public TenantServiceImpl(TenantRepository tenantRepository) {
        this(tenantRepository, tenantId -> {});
    }

    /**
     * 创建租户应用服务。
     *
     * @param tenantRepository 租户数据仓储
     * @param tenantModuleAccessProvisioning 模块默认状态初始化端口
     */
    @Autowired
    public TenantServiceImpl(
            TenantRepository tenantRepository,
            TenantModuleAccessProvisioning tenantModuleAccessProvisioning) {
        this.tenantRepository = tenantRepository;
        this.tenantModuleAccessProvisioning = tenantModuleAccessProvisioning;
    }

    /**
     * 分页查询当前租户作用域内的租户，可按名称、编码、状态筛选（匹配方式由仓储实现）。
     *
     * @param actor 当前操作者上下文，其租户作为查询作用域；为空时抛 {@link IllegalArgumentException}
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @param name 名称筛选条件，可为空
     * @param code 编码筛选条件，可为空
     * @param status 状态筛选条件，可为空
     * @return 当前页租户视图与总条数
     */
    @Override
    public PageData<TenantVO> getTenantPage(
            ActorContext actor,
            Number pageNo,
            Number pageSize,
            String name,
            String code,
            Integer status) {
        requireActor(actor);
        var page =
                tenantRepository.selectPage(
                        actor.tenantId(),
                        PageQuery.normalizePageNumOrNull(pageNo),
                        PageQuery.normalizePageSizeOrNull(pageSize),
                        name,
                        code,
                        status);
        return new PageData<>(
                MapstructUtils.convert(page.getItems(), TenantVO.class), page.getTotal());
    }

    private List<TenantBO> getAllTenants(ActorContext actor) {
        List<TenantBO> tenants = tenantRepository.selectAll();
        if (actor.platformAdmin() && actor.homeTenantId() == null) {
            return tenants;
        }
        Long currentTenantId = actor.tenantId().value();
        List<Long> visible = tenantRepository.selectDescendantIds(new TenantId(currentTenantId));
        return tenants.stream()
                .filter(item -> item.getId() != null && visible.contains(item.getId()))
                .toList();
    }

    private TenantBO getTenantById(ActorContext actor, TenantId id) {
        if (!canAccessTenant(actor, id)) {
            return null;
        }
        return tenantRepository.selectById(id.value());
    }

    private boolean createTenant(ActorContext actor, TenantBO tenantBO) {
        log.info(
                "新增租户，codePresent: {}, namePresent: {}",
                tenantBO.getCode() != null,
                tenantBO.getName() != null);

        if (tenantRepository.existsByCode(tenantBO.getCode(), null)) {
            log.warn("租户编码已存在，code={}", tenantBO.getCode());
            return false;
        }

        if (tenantBO.getStatus() == null) {
            tenantBO.setStatus(1);
        }

        Long currentTenantId = actor.tenantId().value();
        if (tenantBO.getParentId() == null) {
            tenantBO.setParentId(currentTenantId);
        } else if (!canAccessTenant(actor, toTenantId(tenantBO.getParentId()))) {
            log.warn(
                    "不能在当前作用域之外创建子租户，parentId={}, actorUserId={}, actorTenantId={}",
                    tenantBO.getParentId(),
                    actor.userId().value(),
                    actor.tenantId().value());
            return false;
        }

        TenantBO created = tenantRepository.insert(tenantBO, actor.tenantId());
        if (created == null || created.getId() == null) {
            throw new IllegalStateException("tenant insert did not return a persisted tenant");
        }
        TenantScope.withTenant(new TenantId(created.getId()), () -> {
            tenantRepository.initializeTenantSecurity(created, actor.tenantId());
            tenantModuleAccessProvisioning.initializeTenantDefaults(new TenantId(created.getId()));
            return null;
        });
        return true;
    }

    private boolean updateTenant(ActorContext actor, TenantId id, TenantBO tenantBO) {
        log.info("修改租户，tenantIdPresent: {}", id != null);

        TenantBO existing = tenantRepository.selectById(id.value());
        if (existing == null || !canAccessTenant(actor, id)) {
            return false;
        }

        if (tenantBO.getParentId() != null) {
            TenantId parentTenantId = toTenantId(tenantBO.getParentId());
            if (!canAccessTenant(actor, parentTenantId)
                    || tenantRepository.selectDescendantIds(id).contains(tenantBO.getParentId())) {
                return false;
            }
        }

        if (tenantBO.getCode() != null && !tenantBO.getCode().equals(existing.getCode())) {
            if (tenantRepository.existsByCode(tenantBO.getCode(), id.value())) {
                log.warn("租户编码已存在，code={}", tenantBO.getCode());
                return false;
            }
        }

        tenantBO.setId(id.value());
        return tenantRepository.update(tenantBO);
    }

    /**
     * 级联删除租户及其关联数据。禁止删除默认租户（ID 为 1）与操作者当前所在租户；
     * 超级管理员可删任意其他租户，普通管理员目标须在可见范围内。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link IllegalArgumentException}
     * @param id 目标租户 ID
     * @return 已级联删除返回 {@code true}；ID 无效、为默认/当前租户或不可见时返回 {@code false}
     */
    @Override
    public boolean deleteTenant(ActorContext actor, Long id) {
        log.info("删除租户，tenantIdPresent: {}", id != null);

        requireActor(actor);
        TenantId targetTenantId = toTenantId(id);
        if (targetTenantId == null
                || targetTenantId.value() == 1L
                || targetTenantId.equals(actor.tenantId())) {
            log.warn("禁止删除默认租户");
            return false;
        }

        // 超级管理员（platformAdmin）可删除任意非默认、非当前租户，不受后代可见范围限制；
        // 普通管理员仍只能删除当前租户后代范围内的租户。
        if (!actor.platformAdmin() && !canAccessTenant(actor, targetTenantId)) {
            return false;
        }
        tenantRepository.cascadeDelete(targetTenantId);
        return true;
    }

    private List<TenantBO> getTenantTree(ActorContext actor) {
        List<TenantBO> allTenants = getAllTenants(actor);
        if (allTenants == null || allTenants.isEmpty()) {
            return new ArrayList<>();
        }

        // 一次遍历建立 parentId → children 映射
        Map<Long, List<TenantBO>> childrenMap = new HashMap<>();
        List<TenantBO> roots = new ArrayList<>();

        for (TenantBO tenant : allTenants) {
            Long pid = tenant.getParentId();
            if (pid == null) {
                roots.add(tenant);
            } else {
                childrenMap.computeIfAbsent(pid, k -> new ArrayList<>()).add(tenant);
            }
        }

        // 递归挂载子节点
        for (TenantBO root : roots) {
            attachChildren(root, childrenMap);
        }
        return roots;
    }

    private void attachChildren(TenantBO parent, Map<Long, List<TenantBO>> childrenMap) {
        List<TenantBO> children = childrenMap.get(parent.getId());
        if (children != null && !children.isEmpty()) {
            parent.setChildren(children);
            for (TenantBO child : children) {
                attachChildren(child, childrenMap);
            }
        }
    }

    private boolean canAccessTenant(ActorContext actor, TenantId tenantId) {
        if (tenantId == null) {
            return false;
        }
        if (actor.platformAdmin() && actor.homeTenantId() == null) {
            return true;
        }
        return tenantRepository.selectDescendantIds(actor.tenantId()).contains(tenantId.value());
    }

    private TenantId toTenantId(Long value) {
        return value == null || value <= 0 ? null : new TenantId(value);
    }

    private ActorContext requireActor(ActorContext actor) {
        if (actor == null) {
            throw new IllegalArgumentException("actor context is required");
        }
        return actor;
    }
}

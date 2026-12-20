package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.common.mybatis.tenant.TenantQueryExecutor;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceMemberBO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeSpaceDO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeSpaceMemberDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeSpaceMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeSpaceMemberMapper;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 知识空间聚合的持久化操作（空间及其成员）。
 */
final class EnterpriseSpaceStore extends KnowledgeEnterpriseRepositorySupport {

    private final KnowledgeSpaceMapper spaceMapper;
    private final KnowledgeSpaceMemberMapper memberMapper;

    EnterpriseSpaceStore(KnowledgeSpaceMapper spaceMapper, KnowledgeSpaceMemberMapper memberMapper) {
        this.spaceMapper = spaceMapper;
        this.memberMapper = memberMapper;
    }

    public KnowledgeSpaceBO findSpace(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                spaceMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                                .eq(KnowledgeSpaceDO::getId, id)
                                .eq(KnowledgeSpaceDO::getDelFlag, 0)),
                KnowledgeSpaceBO.class);
    }

    public KnowledgeSpaceBO findSpaceByTenant(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        if (id == null) {
            return null;
        }
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                spaceMapper.selectOneByQuery(
                                        QueryWrapper.create()
                                                .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                                                .eq(KnowledgeSpaceDO::getId, id)
                                                .eq(KnowledgeSpaceDO::getDelFlag, 0))),
                KnowledgeSpaceBO.class);
    }

    public List<KnowledgeSpaceBO> findActiveSpacesByTenant(TenantId tenantId) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                spaceMapper.selectListByQuery(
                                        QueryWrapper.create()
                                                .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                                                .eq(KnowledgeSpaceDO::getStatus, 1)
                                                .eq(KnowledgeSpaceDO::getDelFlag, 0)
                                                .orderBy(KnowledgeSpaceDO::getId, true))),
                KnowledgeSpaceBO.class);
    }

    /**
     * 跨租户查询全部启用（status=1）且未删除的知识空间，按租户标识、空间标识升序。
     *
     * @return 全部租户的启用空间；无匹配时返回空列表
     */
    public List<KnowledgeSpaceBO> findAllActiveSpaces() {
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                spaceMapper.selectListByQuery(
                                        QueryWrapper.create()
                                                .eq(KnowledgeSpaceDO::getStatus, 1)
                                                .eq(KnowledgeSpaceDO::getDelFlag, 0)
                                                .orderBy(KnowledgeSpaceDO::getTenantId, true)
                                                .orderBy(KnowledgeSpaceDO::getId, true))),
                KnowledgeSpaceBO.class);
    }

    /**
     * 按租户与空间编码查询未删除的知识空间（经跨租户读通道执行，仍以 tenantId 精确过滤）。
     *
     * @param tenantId 空间所属租户标识
     * @param code 空间编码
     * @return 匹配的空间；不存在时返回 null
     */
    public KnowledgeSpaceBO findSpaceByTenantAndCode(TenantId tenantId, String code) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                spaceMapper.selectOneByQuery(
                                        QueryWrapper.create()
                                                .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                                                .eq(KnowledgeSpaceDO::getCode, code)
                                                .eq(KnowledgeSpaceDO::getDelFlag, 0))),
                KnowledgeSpaceBO.class);
    }

    public PageData<KnowledgeSpaceBO> pageSpaces(int pageNum, int pageSize, String keyword) {
        return pageSpaces(pageNum, pageSize, keyword, null);
    }

    public PageData<KnowledgeSpaceBO> pageSpaces(
            int pageNum, int pageSize, String keyword, String domainCode) {
        QueryWrapper query = QueryWrapper.create().eq(KnowledgeSpaceDO::getDelFlag, 0);
        if (keyword != null && !keyword.isBlank()) {
            query.like(KnowledgeSpaceDO::getName, keyword);
        }
        if (domainCode != null && !domainCode.isBlank()) {
            query.eq(KnowledgeSpaceDO::getDomainCode, domainCode);
        }
        Page<KnowledgeSpaceDO> page =
                spaceMapper.paginate(
                        pageNum, pageSize, query.orderBy(KnowledgeSpaceDO::getId, false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), KnowledgeSpaceBO.class),
                page.getTotalRow());
    }

    public PageData<KnowledgeSpaceBO> pageSpacesByTenant(
            TenantId tenantId, int pageNum, int pageSize, String keyword, String domainCode) {
        return pageSpacesByTenant(tenantId, pageNum, pageSize, keyword, domainCode, null);
    }

    /**
     * 分页查询租户下未删除空间，可按关键词、领域编码与空间标识集合过滤（集合为 null 不限定、
     * 为空直接返回空页），按标识降序；总条数为全部过滤条件生效后的计数。
     *
     * @param tenantId 空间所属租户标识
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 名称关键字，为空时不过滤
     * @param domainCode 领域编码，为空时不过滤
     * @param spaceIds 限定空间标识集合，为 null 时不限定
     * @return 当前页空间与过滤后总条数
     */
    public PageData<KnowledgeSpaceBO> pageSpacesByTenant(
            TenantId tenantId,
            int pageNum,
            int pageSize,
            String keyword,
            String domainCode,
            Collection<Long> spaceIds) {
        requireTenant(tenantId);
        if (spaceIds != null && spaceIds.isEmpty()) {
            return new PageData<>(List.of(), 0);
        }
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                        .eq(KnowledgeSpaceDO::getDelFlag, 0);
        if (spaceIds != null) {
            query.in(KnowledgeSpaceDO::getId, spaceIds);
        }
        if (keyword != null && !keyword.isBlank()) {
            query.like(KnowledgeSpaceDO::getName, keyword);
        }
        if (domainCode != null && !domainCode.isBlank()) {
            query.eq(KnowledgeSpaceDO::getDomainCode, domainCode);
        }
        Page<KnowledgeSpaceDO> page =
                spaceMapper.paginate(
                        pageNum, pageSize, query.orderBy(KnowledgeSpaceDO::getId, false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), KnowledgeSpaceBO.class),
                page.getTotalRow());
    }

    /**
     * 求用户在租户内可见的空间标识：TENANT 访问模式的未删除空间，加上用户或其当前角色
     * 以 acceptedRoles 内角色授权的未删除空间，两路在数据库层查询后取并集去重。
     *
     * @param tenantId 空间所属租户标识
     * @param userId 用户标识
     * @param roleId 当前角色标识，可为 null（此时只按用户主体授权）
     * @param acceptedRoles 可接受的空间角色编码集合
     * @return 可见空间标识列表，无可见空间时为空列表
     */
    public List<Long> findVisibleSpaceIds(
            TenantId tenantId, Long userId, Long roleId, List<String> acceptedRoles) {
        requireTenant(tenantId);
        Set<Long> ids = new LinkedHashSet<>();
        spaceMapper
                .selectListByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                                .eq(KnowledgeSpaceDO::getAccessMode, "TENANT")
                                .eq(KnowledgeSpaceDO::getDelFlag, 0))
                .forEach(space -> ids.add(space.getId()));
        collectMemberSpaceIds(ids, tenantId, "USER", userId, acceptedRoles);
        if (roleId != null) {
            collectMemberSpaceIds(ids, tenantId, "ROLE", roleId, acceptedRoles);
        }
        return List.copyOf(ids);
    }

    public KnowledgeSpaceBO insertSpace(TenantId tenantId, KnowledgeSpaceBO space) {
        requireTenant(tenantId);
        space.setTenantId(tenantId.value());
        KnowledgeSpaceDO data = MapstructUtils.convert(space, KnowledgeSpaceDO.class);
        requireAffected(spaceMapper.insert(data), "insert knowledge space");
        space.setId(data.getId());
        return space;
    }

    public void updateSpace(TenantId tenantId, KnowledgeSpaceBO space) {
        requireTenant(tenantId);
        space.setTenantId(tenantId.value());
        requireAffected(
                spaceMapper.updateByQuery(
                        MapstructUtils.convert(space, KnowledgeSpaceDO.class),
                        QueryWrapper.create()
                                .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                                .eq(KnowledgeSpaceDO::getId, space.getId())),
                "update knowledge space");
    }

    public void deleteSpace(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        requireAffected(
                spaceMapper.deleteByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                                .eq(KnowledgeSpaceDO::getId, id)),
                "delete knowledge space");
    }

    public List<KnowledgeSpaceMemberBO> findMembers(TenantId tenantId, Long spaceId) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                memberMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeSpaceMemberDO::getTenantId, tenantId.value())
                                .eq(KnowledgeSpaceMemberDO::getSpaceId, spaceId)
                                .eq(KnowledgeSpaceMemberDO::getDelFlag, 0)
                                .orderBy(KnowledgeSpaceMemberDO::getId, true)),
                KnowledgeSpaceMemberBO.class);
    }

    public void replaceMembers(
            TenantId tenantId, Long spaceId, List<KnowledgeSpaceMemberBO> members) {
        requireTenant(tenantId);
        memberMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq(KnowledgeSpaceMemberDO::getTenantId, tenantId.value())
                        .eq(KnowledgeSpaceMemberDO::getSpaceId, spaceId));
        if (!members.isEmpty()) {
            members.forEach(member -> member.setTenantId(tenantId.value()));
            requireAffected(
                    memberMapper.insertBatch(
                            MapstructUtils.convert(members, KnowledgeSpaceMemberDO.class)),
                    "replace knowledge space members");
        }
    }

    /**
     * 把某主体（USER/ROLE）以 acceptedRoles 内角色授权的空间标识并入 ids。
     *
     * @param ids 可见空间标识收集集，就地并入
     * @param tenantId 空间所属租户标识
     * @param principalType 主体类型编码：USER 或 ROLE
     * @param principalId 主体标识
     * @param acceptedRoles 可接受的空间角色编码集合
     */
    private void collectMemberSpaceIds(
            Set<Long> ids,
            TenantId tenantId,
            String principalType,
            Long principalId,
            List<String> acceptedRoles) {
        memberMapper
                .selectListByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeSpaceMemberDO::getTenantId, tenantId.value())
                                .eq(KnowledgeSpaceMemberDO::getPrincipalType, principalType)
                                .eq(KnowledgeSpaceMemberDO::getPrincipalId, principalId)
                                .in(KnowledgeSpaceMemberDO::getSpaceRole, acceptedRoles)
                                .eq(KnowledgeSpaceMemberDO::getDelFlag, 0))
                .forEach(member -> ids.add(member.getSpaceId()));
    }

    public boolean hasMember(
            TenantId tenantId,
            Long spaceId,
            String principalType,
            Long principalId,
            List<String> acceptedRoles) {
        requireTenant(tenantId);
        if (principalId == null) {
            return false;
        }
        return memberMapper.selectCountByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeSpaceMemberDO::getTenantId, tenantId.value())
                                .eq(KnowledgeSpaceMemberDO::getSpaceId, spaceId)
                                .eq(KnowledgeSpaceMemberDO::getPrincipalType, principalType)
                                .eq(KnowledgeSpaceMemberDO::getPrincipalId, principalId)
                                .in(KnowledgeSpaceMemberDO::getSpaceRole, acceptedRoles)
                                .eq(KnowledgeSpaceMemberDO::getDelFlag, 0))
                > 0;
    }
}

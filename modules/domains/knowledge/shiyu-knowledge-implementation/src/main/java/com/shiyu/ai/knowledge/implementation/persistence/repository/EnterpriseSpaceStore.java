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
import java.util.List;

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
     * 查询 知识 Enterprise 相关业务数据，并返回处理结果。
     *
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
     * 查询知识空间by租户编码。
     *
     * @param tenantId 租户标识。
     * @param code code 参数。
     *
     * @return 处理结果。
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
        requireTenant(tenantId);
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(KnowledgeSpaceDO::getTenantId, tenantId.value())
                        .eq(KnowledgeSpaceDO::getDelFlag, 0);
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

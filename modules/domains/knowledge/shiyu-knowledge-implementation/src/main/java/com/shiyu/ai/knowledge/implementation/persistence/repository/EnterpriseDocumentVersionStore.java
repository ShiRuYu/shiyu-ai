package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentVersionDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocumentVersionMapper;
import java.util.List;

/**
 * 文档版本聚合的持久化操作。
 */
final class EnterpriseDocumentVersionStore extends KnowledgeEnterpriseRepositorySupport {

    private final KnowledgeDocumentVersionMapper versionMapper;

    EnterpriseDocumentVersionStore(KnowledgeDocumentVersionMapper versionMapper) {
        this.versionMapper = versionMapper;
    }

    public KnowledgeDocumentVersionBO findVersion(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                versionMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeDocumentVersionDO::getTenantId, tenantId.value())
                                .eq(KnowledgeDocumentVersionDO::getId, id)
                                .eq(KnowledgeDocumentVersionDO::getDelFlag, 0)),
                KnowledgeDocumentVersionBO.class);
    }

    public List<KnowledgeDocumentVersionBO> findVersions(TenantId tenantId, Long documentId) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                versionMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeDocumentVersionDO::getTenantId, tenantId.value())
                                .eq(KnowledgeDocumentVersionDO::getDocumentId, documentId)
                                .eq(KnowledgeDocumentVersionDO::getDelFlag, 0)
                                .orderBy(KnowledgeDocumentVersionDO::getVersionNo, false)),
                KnowledgeDocumentVersionBO.class);
    }

    public int nextVersionNo(TenantId tenantId, Long documentId) {
        requireTenant(tenantId);
        KnowledgeDocumentVersionDO latest =
                versionMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeDocumentVersionDO::getTenantId, tenantId.value())
                                .eq(KnowledgeDocumentVersionDO::getDocumentId, documentId)
                                .orderBy(KnowledgeDocumentVersionDO::getVersionNo, false)
                                .limit(1));
        return latest == null ? 1 : latest.getVersionNo() + 1;
    }

    public KnowledgeDocumentVersionBO insertVersion(
            TenantId tenantId, KnowledgeDocumentVersionBO version) {
        requireTenant(tenantId);
        if (version == null) throw new IllegalArgumentException("version must not be null");
        version.setTenantId(tenantId.value());
        KnowledgeDocumentVersionDO data =
                MapstructUtils.convert(version, KnowledgeDocumentVersionDO.class);
        requireAffected(versionMapper.insert(data), "insert knowledge document version");
        version.setId(data.getId());
        return version;
    }

    public void updateVersion(TenantId tenantId, KnowledgeDocumentVersionBO version) {
        requireTenant(tenantId);
        if (version == null || version.getId() == null) {
            throw new IllegalArgumentException("version and id are required");
        }
        version.setTenantId(tenantId.value());
        requireAffected(
                versionMapper.updateByQuery(
                        MapstructUtils.convert(version, KnowledgeDocumentVersionDO.class),
                        QueryWrapper.create()
                                .eq(KnowledgeDocumentVersionDO::getTenantId, tenantId.value())
                                .eq(KnowledgeDocumentVersionDO::getId, version.getId())),
                "update knowledge document version");
    }
}

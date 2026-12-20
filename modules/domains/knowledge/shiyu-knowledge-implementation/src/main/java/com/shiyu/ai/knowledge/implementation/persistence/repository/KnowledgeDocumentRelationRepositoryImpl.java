package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRelationRepository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentRelationBO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentRelationDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocumentRelationMapper;

import jakarta.annotation.Resource;


import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 文档间关联仓储实现：按租户与空间查询源/目标文档的未删除关联，整体替换某源文档的出边，或删除文档的全部入边与出边。
 */
@Component
public class KnowledgeDocumentRelationRepositoryImpl
        implements com.shiyu.ai.knowledge.implementation.domain.port.repository
                .KnowledgeDocumentRelationRepository {
    /**
     * knowledge_document_relation 映射器。
     */
    @Resource private KnowledgeDocumentRelationMapper mapper;

    public List<KnowledgeDocumentRelationBO> selectBySource(
            TenantId tenantId, Long spaceId, Long documentId) {
        requireTenant(tenantId);
        return convert(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("space_id", spaceId)
                        .eq("source_document_id", documentId)
                        .eq("del_flag", 0));
    }

    public List<KnowledgeDocumentRelationBO> selectByTarget(
            TenantId tenantId, Long spaceId, Long documentId) {
        requireTenant(tenantId);
        return convert(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("space_id", spaceId)
                        .eq("target_document_id", documentId)
                        .eq("del_flag", 0));
    }

    public void replace(
            TenantId tenantId,
            Long spaceId,
            Long sourceId,
            List<KnowledgeDocumentRelationBO> relations) {
        requireTenant(tenantId);
        mapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("space_id", spaceId)
                        .eq("source_document_id", sourceId));
        if (!relations.isEmpty()) {
            relations.forEach(relation -> relation.setTenantId(tenantId.value()));
            mapper.insertBatch(
                    MapstructUtils.convert(relations, KnowledgeDocumentRelationDO.class));
        }
    }

    public void deleteByDocument(TenantId tenantId, Long documentId) {
        requireTenant(tenantId);
        mapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("source_document_id", documentId));
        mapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("target_document_id", documentId));
    }

    private List<KnowledgeDocumentRelationBO> convert(QueryWrapper wrapper) {
        List<KnowledgeDocumentRelationDO> records = mapper.selectListByQuery(wrapper);
        return MapstructUtils.convert(records, KnowledgeDocumentRelationBO.class);
    }

    private static void requireTenant(TenantId tenantId) {
        if (tenantId == null || tenantId.value() <= 0) {
            throw new IllegalArgumentException("tenantId is required");
        }
        TenantScope.requireMatches(tenantId);
    }
}

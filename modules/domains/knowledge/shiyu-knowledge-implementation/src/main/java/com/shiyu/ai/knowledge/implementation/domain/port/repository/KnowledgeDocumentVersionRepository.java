package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;

import java.util.List;

/**
 * 知识文档版本的持久化端口。
 */
public interface KnowledgeDocumentVersionRepository {
    /** 按标识查询文档版本，不存在时返回 null。 */
    KnowledgeDocumentVersionBO findVersion(TenantId tenantId, Long id);

    /** 查询文档的全部版本。 */
    List<KnowledgeDocumentVersionBO> findVersions(TenantId tenantId, Long documentId);

    /** 计算文档的下一个版本号。 */
    int nextVersionNo(TenantId tenantId, Long documentId);

    /** 插入文档版本并返回带生成标识的版本。 */
    KnowledgeDocumentVersionBO insertVersion(TenantId tenantId, KnowledgeDocumentVersionBO version);

    /** 更新文档版本。 */
    void updateVersion(TenantId tenantId, KnowledgeDocumentVersionBO version);
}

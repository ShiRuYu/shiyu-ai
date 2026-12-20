package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentRelationBO;

import java.util.List;

/**
 * 文档—文档关系仓储端口：按源端或目标端查询关系，
 * 整体替换某源文档的出边，或删除某文档参与的全部关系。
 */
public interface KnowledgeDocumentRelationRepository {
    /**
     * 查询指定空间内以某文档为源端的全部未删除文档关系（出边）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param documentId 源文档标识
     * @return 关系列表；无出边时返回空列表
     */
    List<KnowledgeDocumentRelationBO> selectBySource(
            TenantId tenantId, Long spaceId, Long documentId);

    /**
     * 查询指定空间内以某文档为目标端的全部未删除文档关系（入边）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param documentId 目标文档标识
     * @return 关系列表；无入边时返回空列表
     */
    List<KnowledgeDocumentRelationBO> selectByTarget(
            TenantId tenantId, Long spaceId, Long documentId);

    /**
     * 整体替换指定空间内某源文档的出边：先删除其原有出边，再批量插入新关系；
     * relations 为空时只删除、不插入。每条新关系的租户以 tenantId 为准覆盖。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param sourceId 源文档标识
     * @param relations 替换后的出边列表，可为空列表
     */
    void replace(
            TenantId tenantId,
            Long spaceId,
            Long sourceId,
            List<KnowledgeDocumentRelationBO> relations);

    /**
     * 删除租户内某文档参与的全部文档关系，包括以其为源端和为目标端的行（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param documentId 文档标识
     */
    void deleteByDocument(TenantId tenantId, Long documentId);
}

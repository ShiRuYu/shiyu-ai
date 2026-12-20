package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocRelationBO;

import java.util.List;

/**
 * 文档—知识点关联仓储端口：批量写入关联，并按文档或知识点
 * 在指定空间内查询、删除关联；全部操作限定在传入租户内。
 */
public interface KnowledgeDocRelationRepository {
    /**
     * 批量插入文档—知识点关联，每条的租户以 tenantId 为准覆盖。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param relations 待插入的关联列表，含空间、文档、知识点与关联类型
     */
    void insertBatch(TenantId tenantId, List<KnowledgeDocRelationBO> relations);

    /**
     * 删除指定空间内某知识点的全部文档关联。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param id 知识点标识
     */
    void deleteByKnowledgeId(TenantId tenantId, Long spaceId, Long id);

    /**
     * 查询指定空间内某文档的全部知识点关联（未删除行）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param id 文档标识
     * @return 关联列表；无关联时返回空列表
     */
    List<KnowledgeDocRelationBO> selectByDocId(TenantId tenantId, Long spaceId, Long id);

    /**
     * 查询指定空间内某知识点的全部文档关联（未删除行）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param id 知识点标识
     * @return 关联列表；无关联时返回空列表
     */
    List<KnowledgeDocRelationBO> selectByKnowledgeId(TenantId tenantId, Long spaceId, Long id);

    /**
     * 删除指定空间内某文档的全部知识点关联。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param id 文档标识
     */
    void deleteByDocId(TenantId tenantId, Long spaceId, Long id);

    /**
     * 把租户内 spaceId 为空的历史文档关联批量归入指定默认空间，已有空间的关联不受影响。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 默认知识空间标识
     */
    void assignDefaultSpace(TenantId tenantId, Long spaceId);
}

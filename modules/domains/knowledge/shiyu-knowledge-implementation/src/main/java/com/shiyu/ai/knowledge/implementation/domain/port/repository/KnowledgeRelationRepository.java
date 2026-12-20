package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeRelationBO;

import java.util.List;

/**
 * 知识点关系（图谱边）仓储端口：按源端、目标端或空间查询关系，
 * 插入关系，删除某知识点参与的全部关系，并做默认空间归位。
 */
public interface KnowledgeRelationRepository {
    /**
     * 查询指定空间内以某知识点为源端的全部未删除关系（出边，不限类型）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param sourceId 源知识点标识
     * @return 关系列表；无出边时返回空列表
     */
    List<KnowledgeRelationBO> findBySourceId(TenantId tenantId, Long spaceId, Long sourceId);

    /**
     * 查询指定空间内以某知识点为目标端的全部未删除关系（入边，不限类型）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param targetId 目标知识点标识
     * @return 关系列表；无入边时返回空列表
     */
    List<KnowledgeRelationBO> findByTargetId(TenantId tenantId, Long spaceId, Long targetId);

    /**
     * 查询指定知识空间内以某知识点为源端、且为指定类型的全部关系。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param sourceId 源知识点标识
     * @param type 关系类型枚举，按其持久化编码匹配
     * @return 未删除的关系列表；没有匹配项时返回空列表
     */
    List<KnowledgeRelationBO> findBySourceIdAndType(
            TenantId tenantId, Long spaceId, Long sourceId, RelationType type);

    /**
     * 查询指定知识空间内以某知识点为目标端、且为指定类型的全部关系。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param targetId 目标知识点标识
     * @param type 关系类型枚举，按其持久化编码匹配
     * @return 未删除的关系列表；没有匹配项时返回空列表
     */
    List<KnowledgeRelationBO> findByTargetIdAndType(
            TenantId tenantId, Long spaceId, Long targetId, RelationType type);

    /**
     * 插入一条知识点关系，租户以 tenantId 为准覆盖 bo 中的租户字段。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param bo 待插入的关系，含空间、源/目标知识点、类型与权重
     * @return 插入行数，成功为 1
     */
    int insert(TenantId tenantId, KnowledgeRelationBO bo);

    /**
     * 删除指定知识空间内源、目标知识点之间指定类型的关系。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 要删除的关系类型枚举
     * @return 实际删除的关系行数；关系不存在时返回 0
     */
    int deleteBySourceAndTargetAndType(
            TenantId tenantId, Long spaceId, Long sourceId, Long targetId, RelationType type);

    /**
     * 删除指定空间内某知识点参与的全部关系，包括以其为源端和为目标端的行。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param knowledgeId 知识点标识
     * @return 实际删除的关系行数；无关系时返回 0
     */
    int deleteBySourceIdOrTargetId(TenantId tenantId, Long spaceId, Long knowledgeId);

    /**
     * 读取某空间内全部未删除的知识点关系，供图谱整体加载。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @return 关系列表；空间内无关系时返回空列表
     */
    List<KnowledgeRelationBO> findBySpace(TenantId tenantId, Long spaceId);

    /**
     * 判断指定知识空间内源、目标知识点之间是否已存在指定类型的关系。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 关系类型枚举，按其持久化编码匹配
     * @return 存在未删除的同类型关系时返回 {@code true}，否则返回 {@code false}
     */
    boolean exists(TenantId tenantId, Long spaceId, Long sourceId, Long targetId, RelationType type);

    /**
     * 把租户内 spaceId 为空的历史知识点关系批量归入指定默认空间，已有空间的关系不受影响。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 默认知识空间标识
     */
    void assignDefaultSpace(TenantId tenantId, Long spaceId);
}

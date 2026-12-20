package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;

import java.util.List;

/**
 * 知识文档仓储端口：文档的增删改查、标题/正文关键词检索、按知识点反查、
 * 按空间与校验和查重，以及历史无空间文档的默认空间归位。
 */
public interface KnowledgeDocumentRepository {
    /**
     * 按主键读取租户内一篇未删除文档。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param id 文档标识
     * @return 文档；不存在或已删除时返回 null
     */
    KnowledgeDocumentBO selectById(TenantId tenantId, Long id);

    /**
     * 读取租户内全部未删除文档（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @return 文档列表；无文档时返回空列表
     */
    List<KnowledgeDocumentBO> selectAll(TenantId tenantId);

    /**
     * 插入一篇文档，租户以 tenantId 为准覆盖 bo 中的租户字段，生成的主键回填到 bo。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param bo 待插入的文档
     * @return 插入行数，成功为 1
     */
    int insert(TenantId tenantId, KnowledgeDocumentBO bo);

    /**
     * 按 bo 的主键更新租户内一篇未删除文档，租户以 tenantId 为准覆盖。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param bo 待更新的文档，主键决定更新哪一行
     * @return 更新行数；文档不存在或已删除时返回 0
     */
    int update(TenantId tenantId, KnowledgeDocumentBO bo);

    /**
     * 删除租户内一篇文档（逻辑删除）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param id 文档标识
     * @return 删除行数；文档不存在时返回 0
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 在租户全部未删除文档中按关键词检索标题或正文包含该词的文档（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param keyword 关键词，子串匹配标题或正文
     * @param topK 最多返回的文档数
     * @return 命中的文档列表；无命中时返回空列表
     */
    List<KnowledgeDocumentBO> searchByKeyword(TenantId tenantId, String keyword, int topK);

    /**
     * 经文档—知识点关联反查关联到某知识点的全部未删除文档（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param knowledgeId 知识点标识
     * @return 文档列表；无关联文档时返回空列表
     */
    List<KnowledgeDocumentBO> selectByKnowledgeId(TenantId tenantId, Long knowledgeId);

    /**
     * 经文档—知识点关联反查指定空间内关联到某知识点的未删除文档，
     * 关联与文档本身都限定在该空间。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param knowledgeId 知识点标识
     * @return 文档列表；无关联文档时返回空列表
     */
    List<KnowledgeDocumentBO> selectByKnowledgeId(
            TenantId tenantId, Long spaceId, Long knowledgeId);

    /**
     * 按空间分页查询未删除的知识文档，按文档标识倒序（新文档在前）。
     *
     * @param tenantId 租户标识，限定查询范围
     * @param spaceId 知识空间标识，只返回该空间下的文档
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 标题关键词模糊匹配，为 null 或空白时不过滤
     * @param lifecycleStatus 生命周期状态过滤，为 null 时不过滤
     * @param parseStatus 解析状态过滤，为 null 时不过滤
     * @return 当前页文档列表与满足条件的总条数
     */
    PageData<KnowledgeDocumentBO> pageBySpace(
            TenantId tenantId,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            DocumentLifecycleStatus lifecycleStatus,
            DocumentParseStatus parseStatus);

    /**
     * 按空间与内容校验和查找未删除文档，用于识别同一空间内的重复上传。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param checksum 原文件内容校验和
     * @return 命中的文档；无相同校验和时返回 null
     */
    KnowledgeDocumentBO findBySpaceAndChecksum(TenantId tenantId, Long spaceId, String checksum);

    /**
     * 读取某空间内全部未删除文档，按文档标识升序。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @return 文档列表；空间内无文档时返回空列表
     */
    List<KnowledgeDocumentBO> findBySpace(TenantId tenantId, Long spaceId);

    /**
     * 把租户内 spaceId 为空的历史文档批量归入指定默认空间，已有空间的文档不受影响。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 默认知识空间标识
     */
    void assignDefaultSpace(TenantId tenantId, Long spaceId);
}

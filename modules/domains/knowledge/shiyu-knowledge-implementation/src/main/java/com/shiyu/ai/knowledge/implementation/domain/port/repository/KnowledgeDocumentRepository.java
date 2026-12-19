package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;

import java.util.List;

/**
 * 负责 知识 文档 的持久化查询、保存和删除，并维护数据访问边界。
 */
public interface KnowledgeDocumentRepository {
    /**
     * 查询 知识 文档 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param id 用于定位目标业务对象的标识。
     * @return 返回 知识 文档 相关操作生成的结果数据。
     */
    KnowledgeDocumentBO selectById(TenantId tenantId, Long id);

    /**
     * 根据条件查询并返回所需数据。
     *
     * @param tenantId 租户标识。
     *
     * @return 符合条件的结果集合。
     */
    List<KnowledgeDocumentBO> selectAll(TenantId tenantId);

    /**
     * 创建或保存 知识 文档 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param bo 用于完成本次业务处理的 bo 参数。
     * @return 返回 知识 文档 相关操作生成的结果数据。
     */
    int insert(TenantId tenantId, KnowledgeDocumentBO bo);

    /**
     * 更新或设置 知识 文档 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param bo 用于完成本次业务处理的 bo 参数。
     * @return 返回 知识 文档 相关操作生成的结果数据。
     */
    int update(TenantId tenantId, KnowledgeDocumentBO bo);

    /**
     * 删除指定业务对象或关联数据。
     *
     * @param tenantId 租户标识。
     * @param id 目标对象标识。
     *
     * @return 操作影响的记录数或状态码。
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 查询 知识 文档 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param keyword 用于完成本次业务处理的 keyword 参数。
     * @param topK 用于完成本次业务处理的 topK 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    List<KnowledgeDocumentBO> searchByKeyword(TenantId tenantId, String keyword, int topK);

    /**
     * 根据条件查询并返回所需数据。
     *
     * @param tenantId 租户标识。
     * @param knowledgeId 知识点标识。
     *
     * @return 符合条件的结果集合。
     */
    List<KnowledgeDocumentBO> selectByKnowledgeId(TenantId tenantId, Long knowledgeId);

    /**
     * 查询 知识 文档 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param spaceId 用于定位space的标识。
     * @param knowledgeId 用于定位knowledge的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
     * 查询 知识 文档 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param spaceId 用于定位space的标识。
     * @param checksum 用于完成本次业务处理的 checksum 参数。
     * @return 返回 知识 文档 相关操作生成的结果数据。
     */
    KnowledgeDocumentBO findBySpaceAndChecksum(TenantId tenantId, Long spaceId, String checksum);

    /**
     * 查询 知识 文档 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param spaceId 用于定位space的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    List<KnowledgeDocumentBO> findBySpace(TenantId tenantId, Long spaceId);

    /**
     * 更新或设置 知识 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param spaceId 用于定位space的标识。
     */
    void assignDefaultSpace(TenantId tenantId, Long spaceId);
}

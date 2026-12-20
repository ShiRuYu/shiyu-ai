package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;

import java.util.List;

/**
 * 知识点仓储端口：按标识/编码读取、名称与关键词检索、分页与计数、增删改、
 * 编码查重，以及历史无空间知识点的默认空间归位；查询默认只看启用行。
 */
public interface KnowledgeRepository {
    /**
     * 按主键读取租户内一个未删除知识点。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param id 知识点标识
     * @return 知识点；不存在或已删除时返回 null
     */
    KnowledgeBO findById(TenantId tenantId, Long id);

    /**
     * 按编码读取租户内一个未删除知识点（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param code 知识点编码
     * @return 知识点；编码不存在时返回 null
     */
    KnowledgeBO findByCode(TenantId tenantId, String code);

    /**
     * 读取租户内全部启用且未删除的知识点（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @return 知识点列表；无知识点时返回空列表
     */
    List<KnowledgeBO> findAll(TenantId tenantId);

    /**
     * 按名称模糊检索租户内启用且未删除的知识点（不限空间），按标识升序。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param keyword 名称关键词，模糊匹配
     * @param topK 最多返回的知识点数
     * @return 命中的知识点列表；无命中时返回空列表
     */
    List<KnowledgeBO> searchByName(TenantId tenantId, String keyword, int topK);

    /**
     * 分页读取租户内启用且未删除的知识点（不限空间），按标识升序。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param offset 跳过的行数
     * @param limit 本页最多返回的行数
     * @return 本页知识点列表；超出范围时返回空列表
     */
    List<KnowledgeBO> page(TenantId tenantId, int offset, int limit);

    /**
     * 分页读取租户内启用且未删除的知识点，可按分类精确过滤、按名称关键词模糊过滤，
     * 按标识升序。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param offset 跳过的行数
     * @param limit 本页最多返回的行数
     * @param category 分类编码，为 null 或空白时不过滤
     * @param keyword 名称关键词，为 null 或空白时不过滤
     * @return 本页知识点列表；无命中时返回空列表
     */
    List<KnowledgeBO> page(
            TenantId tenantId, int offset, int limit, String category, String keyword);

    /**
     * 统计租户内启用且未删除的知识点总数（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @return 知识点总数
     */
    long count(TenantId tenantId);

    /**
     * 统计租户内启用且未删除、且满足分类与名称关键词过滤的知识点数，
     * 与带过滤的 page 口径一致。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param category 分类编码，为 null 或空白时不过滤
     * @param keyword 名称关键词，为 null 或空白时不过滤
     * @return 符合条件的知识点数
     */
    long count(TenantId tenantId, String category, String keyword);

    /**
     * 插入一个知识点，租户以 tenantId 为准覆盖 bo 中的租户字段，生成的主键回填到 bo。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param bo 待插入的知识点
     * @return 插入行数，成功为 1
     */
    int insert(TenantId tenantId, KnowledgeBO bo);

    /**
     * 按 bo 的主键更新租户内一个未删除知识点，租户以 tenantId 为准覆盖。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param bo 待更新的知识点，主键决定更新哪一行
     * @return 更新行数；知识点不存在或已删除时返回 0
     */
    int update(TenantId tenantId, KnowledgeBO bo);

    /**
     * 删除租户内一个知识点（逻辑删除）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param id 知识点标识
     * @return 删除行数；知识点不存在时返回 0
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 判断租户内是否已有使用该编码的未删除知识点（不限空间）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param code 知识点编码
     * @return 存在时返回 {{@code true}}，否则返回 {{@code false}}
     */
    boolean existsByCode(TenantId tenantId, String code);

    /**
     * 判断指定空间内是否已有使用该编码的未删除知识点，用于空间内编码查重。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param code 知识点编码
     * @return 存在时返回 {{@code true}}，否则返回 {{@code false}}
     */
    boolean existsBySpaceAndCode(TenantId tenantId, Long spaceId, String code);

    /**
     * 在数据库层按空间与关键词检索知识点：仅返回启用且名称或描述包含关键词的行，
     * 不再全量拉回内存过滤；按标识升序，返回行数不超过 limit。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param keyword 匹配名称或描述的关键词，为空时直接返回空列表
     * @param limit 最多返回的行数，小于 1 时直接返回空列表
     * @return 命中的知识点列表；无命中时返回空列表
     */
    List<KnowledgeBO> searchBySpaceAndKeyword(
            TenantId tenantId, Long spaceId, String keyword, int limit);

    /**
     * 读取某空间内全部启用且未删除的知识点，供图谱整体加载。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @return 知识点列表；空间内无知识点时返回空列表
     */
    List<KnowledgeBO> findBySpace(TenantId tenantId, Long spaceId);

    /**
     * 按空间分页查询启用且未删除的知识点，按标识倒序（新知识点在前），
     * 可按名称关键词模糊过滤、按分类精确过滤。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 名称关键词，为 null 或空白时不过滤
     * @param category 分类编码，为 null 或空白时不过滤
     * @return 当前页知识点列表与满足条件的总条数
     */
    PageData<KnowledgeBO> pageBySpace(
            TenantId tenantId,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            String category);

    /**
     * 删除指定空间内的一个知识点，空间不匹配时不删除（逻辑删除）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param id 知识点标识
     * @param spaceId 知识空间标识，知识点必须属于该空间
     * @return 删除行数；知识点不存在或不属于该空间时返回 0
     */
    int deleteByIdAndSpace(TenantId tenantId, Long id, Long spaceId);

    /**
     * 把租户内 spaceId 为空的历史知识点批量归入指定默认空间，已有空间的知识点不受影响。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 默认知识空间标识
     */
    void assignDefaultSpace(TenantId tenantId, Long spaceId);
}

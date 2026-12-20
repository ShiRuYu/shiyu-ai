package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;

import java.util.List;

/**
 * 文档切片仓储端口：切片的新增、按文档删除、按空间读取，
 * 以及历史无空间切片的默认空间归位；全部操作限定在传入租户内。
 */
public interface KnowledgeChunkRepository {
    /**
     * 插入一条切片，租户以 tenantId 为准覆盖 bo 中的租户字段，生成的主键回填到 bo。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param bo 待插入的切片，含所属文档、版本与空间
     */
    void insert(TenantId tenantId, KnowledgeChunkBO bo);

    /**
     * 按主键读取租户内一条未删除的切片。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param id 切片标识
     * @return 切片；不存在或已删除时返回 null
     */
    KnowledgeChunkBO getById(TenantId tenantId, Long id);

    /**
     * 删除租户内某文档的全部切片（不限版本）。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param documentId 文档标识
     */
    void deleteByDocumentId(TenantId tenantId, Long documentId);

    /** 查询指定不可变文档版本的切片。 */
    List<KnowledgeChunkBO> findByDocumentVersion(
            TenantId tenantId, Long documentId, Long versionId);

    /** 替换指定不可变文档版本的分块集合。 */
    boolean replaceByDocumentVersion(
            TenantId tenantId, Long documentId, Long versionId, List<KnowledgeChunkBO> chunks);

    /** 仅在持久化入库任务的领取凭据仍有效时替换分块。 */
    boolean replaceByDocumentVersionIfClaimed(
            TenantId tenantId,
            Long documentId,
            Long versionId,
            Long jobId,
            Long lockVersion,
            List<KnowledgeChunkBO> chunks);

    /** 将一个不可变版本的可用分块复制到新建版本。 */
    boolean copyByDocumentVersion(
            TenantId tenantId, Long documentId, Long sourceVersionId, Long targetVersionId);

    /**
     * 读取某空间内全部未删除切片，按文档标识、切片顺序号升序。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 知识空间标识
     * @return 切片列表；空间内无切片时返回空列表
     */
    List<KnowledgeChunkBO> findBySpace(TenantId tenantId, Long spaceId);

    /** 按租户、知识空间和候选切片标识批量读取切片。 */
    List<KnowledgeChunkBO> findByIds(TenantId tenantId, Long spaceId, List<Long> ids);

    /**
     * 把租户内 spaceId 为空的历史切片批量归入指定默认空间，已有空间的切片不受影响。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param spaceId 默认知识空间标识
     */
    void assignDefaultSpace(TenantId tenantId, Long spaceId);
}

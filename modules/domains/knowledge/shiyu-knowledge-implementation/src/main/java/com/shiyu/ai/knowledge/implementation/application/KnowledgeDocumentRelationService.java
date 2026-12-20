package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 文档关联契约：维护知识点与文档的绑定关系，以及文档之间的有向关系；两端必须同租户同空间，读需
 * VIEWER、写需 EDITOR 权限。
 */
public interface KnowledgeDocumentRelationService {

    /**
     * 列出知识点绑定的文档摘要，要求对知识点所属空间有 VIEWER 权限；已删除或跨空间的文档会被过滤掉。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pointId 知识点标识
     * @return 绑定文档的摘要列表，无绑定时为空列表
     */
    List<DocumentSummary> listDocuments(ActorContext actor, Long pointId);

    /**
     * 以 RELATED 类型全量替换知识点绑定的文档集合，等价于带默认关系类型的四参重载；空集合表示解绑全
     * 部。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pointId 知识点标识
     * @param documentIds 替换后的文档标识集合，重复与空值会被去除
     */
    default void replaceDocuments(ActorContext actor, Long pointId, List<Long> documentIds) {
        replaceDocuments(actor, pointId, documentIds, "RELATED");
    }

    /**
     * 全量替换知识点绑定的文档：EDITOR 权限，事务内先删旧绑定再批量插入新绑定；文档须与知识点同空间
     * ，空集合表示解绑全部。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pointId 知识点标识
     * @param documentIds 替换后的文档标识集合，重复与空值会被去除
     * @param relationType 绑定关系类型编码，为空时取 RELATED，未知编码抛业务异常
     */
    void replaceDocuments(
            ActorContext actor, Long pointId, List<Long> documentIds, String relationType);

    /**
     * 列出文档绑定的知识点标识，要求对文档所属空间有 VIEWER 权限（文档未绑空间时跳过权限校验）。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 绑定的知识点标识列表，无绑定时为空列表
     */
    List<Long> listPointIds(ActorContext actor, Long documentId);

    /**
     * 以 RELATED 类型全量替换文档绑定的知识点集合，等价于带默认关系类型的四参重载；空集合表示解绑全
     * 部。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param pointIds 替换后的知识点标识集合，重复与空值会被去除
     */
    default void replacePoints(ActorContext actor, Long documentId, List<Long> pointIds) {
        replacePoints(actor, documentId, pointIds, "RELATED");
    }

    /**
     * 全量替换文档绑定的知识点：EDITOR 权限，事务内先删旧绑定再批量插入新绑定；知识点须与文档同空间
     * ，空集合表示解绑全部。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param pointIds 替换后的知识点标识集合，重复与空值会被去除
     * @param relationType 绑定关系类型编码，为空时取 RELATED，未知编码抛业务异常
     */
    void replacePoints(
            ActorContext actor, Long documentId, List<Long> pointIds, String relationType);

    /**
     * 清除文档的全部关联：EDITOR 权限下删除其知识点绑定与文档间关系（作为源与目标两端），供文档删除
     * 流程调用。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     */
    void removeDocumentRelations(ActorContext actor, Long documentId);

    /**
     * 列出以该文档为源的文档间关系，要求 VIEWER 权限；文档未绑定空间时返回空列表。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 关系视图列表，含目标文档标识、关系类型与目标标题
     */
    List<DocumentRelationView> listDocumentRelations(ActorContext actor, Long documentId);

    /**
     * 全量替换以该文档为源的文档间关系：EDITOR 权限，事务内整体替换；禁止自关联，目标须与源同租户同
     * 空间。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param relations 替换后的关系列表，每项含目标文档标识与关系类型编码（为空取 RELATED_TO，未知编
     * 码抛业务异常）
     */
    void replaceDocumentRelations(
            ActorContext actor, Long documentId, List<DocumentRelationRequest> relations);

    /**
     * 文档间关系请求项：目标文档标识与关系类型编码（为空时按 RELATED_TO 处理）。
     */
    record DocumentRelationRequest(Long documentId, String relationType) {}

    /**
     * 文档间关系视图：关系标识、源/目标文档标识、关系类型编码与目标文档标题（目标已删除时标题为空）。
     */
    record DocumentRelationView(
            Long id,
            Long sourceDocumentId,
            Long targetDocumentId,
            String relationType,
            String targetTitle) {}

    /**
     * 绑定文档摘要：文档标识、所属空间、标题、类型、生命周期与解析状态。
     */
    record DocumentSummary(
            Long id,
            Long spaceId,
            String title,
            String docType,
            String lifecycleStatus,
            String parseStatus) {}
}

package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.ActorContext;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 企业文档生命周期契约：按空间查询文档与版本，并驱动草稿、审核、发布、归档、回滚与删除流转；各操作先
 * 校验操作者在文档所属空间的角色，状态不合规时抛业务异常。
 */
public interface EnterpriseDocumentService {

    /**
     * 分页列出指定空间内的文档，要求 VIEWER 权限；可按标题关键字、生命周期状态与解析状态过滤，结果按
     * 文档标识倒序。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param spaceId 知识空间标识，须对该空间有查看权限
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 标题模糊匹配关键字，为空时不过滤
     * @param lifecycleStatus 生命周期状态编码（如 DRAFT/REVIEWING/PUBLISHED/ARCHIVED），为空或未知时
     * 不过滤
     * @param parseStatus 解析状态编码（如 READY），为空或未知时不过滤
     * @return 当前页文档视图与总条数
     */
    PageData<DocumentView> page(
            ActorContext actor,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            String lifecycleStatus,
            String parseStatus);

    /**
     * 读取单个文档视图，要求对文档所属空间有 VIEWER 权限；文档不存在或无权时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 文档当前视图，含当前版本、生命周期与解析状态、对象存储键与校验和
     */
    DocumentView get(ActorContext actor, Long documentId);

    /**
     * 列出文档的全部版本，要求对文档所属空间有 VIEWER 权限。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 版本视图列表，含版本号、状态、文件信息与发布时间；无版本时为空列表
     */
    List<VersionView> versions(ActorContext actor, Long documentId);

    /**
     * 提交审核：EDITOR 将草稿（DRAFT）文档转入审核中（REVIEWING），同步当前版本状态并写入审核记录与
     * 审计日志。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 提交备注，写入审核记录与审计日志，可为空
     * @return 流转后的文档视图
     */
    DocumentView submit(ActorContext actor, Long documentId, String comment);

    /**
     * 审核通过：REVIEWER 将审核中（REVIEWING）文档发布（PUBLISHED）；解析未就绪（非 READY）或空间要
     * 求绑定知识点而文档未关联时拒绝，发布后记录发布时间并触发空间索引重建。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 审核意见，写入审核记录与审计日志，可为空
     * @return 发布后的文档视图
     */
    DocumentView approve(ActorContext actor, Long documentId, String comment);

    /**
     * 审核驳回：REVIEWER 将审核中（REVIEWING）文档退回草稿（DRAFT），写入审核记录与审计日志。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 驳回意见，写入审核记录与审计日志，可为空
     * @return 退回草稿后的文档视图
     */
    DocumentView reject(ActorContext actor, Long documentId, String comment);

    /**
     * 直接发布：EDITOR 将文档置为已发布（PUBLISHED），不校验当前生命周期状态；空间审核模式为
     * REQUIRED 时拒绝并要求走审核，解析未就绪或必绑知识点未关联时同样拒绝，发布后触发索引重建。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 发布备注，写入审核记录与审计日志，可为空
     * @return 发布后的文档视图
     */
    DocumentView publish(ActorContext actor, Long documentId, String comment);

    /**
     * 归档：EDITOR 将已发布（PUBLISHED）文档转入已归档（ARCHIVED），同步当前版本状态并触发索引重建，
     * 使其退出检索。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 归档备注，写入审核记录与审计日志，可为空
     * @return 归档后的文档视图
     */
    DocumentView archive(ActorContext actor, Long documentId, String comment);

    /**
     * 回滚到历史版本：EDITOR 以目标版本复制出一个新版本（新版本号、复制其切片）并设为当前版本；原文
     * 档已发布且空间不强制审核时新版本直接发布并重建索引，否则落为草稿。目标版本须属于该文档、解析就
     * 绪且有切片。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param versionId 回滚目标版本标识
     * @return 回滚后的文档视图
     */
    DocumentView rollback(ActorContext actor, Long documentId, Long versionId);

    /**
     * 删除文档：EDITOR 权限下在事务内清除知识点与文档间关系、切片与文档记录，写审计并触发索引重建；
     * 事务提交后再删对象存储中的物理文件，物理删除失败仅告警、等待存储一致性任务清理。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     */
    void delete(ActorContext actor, Long documentId);

    /**
     * 文档视图：文档标识、所属空间与当前版本、标题/类型/来源、生命周期与解析状态、对象存储键、文件信
     * 息与时间戳。
     */
    record DocumentView(
            Long id,
            Long spaceId,
            Long currentVersionId,
            String title,
            String docType,
            String source,
            String lifecycleStatus,
            String parseStatus,
            String objectKey,
            String mimeType,
            Long fileSize,
            String checksum,
            LocalDateTime createTime,
            LocalDateTime updateTime) {}

    /**
     * 文档版本视图：版本与文档/空间标识、版本号、标题、生命周期与解析状态、对象存储键、文件信息、模
     * 型配置与发布时间。
     */
    record VersionView(
            Long id,
            Long documentId,
            Long spaceId,
            Integer versionNo,
            String title,
            String lifecycleStatus,
            String parseStatus,
            String objectKey,
            String mimeType,
            Long fileSize,
            String checksum,
            String modelProfile,
            LocalDateTime publishedAt,
            LocalDateTime createTime) {}
}

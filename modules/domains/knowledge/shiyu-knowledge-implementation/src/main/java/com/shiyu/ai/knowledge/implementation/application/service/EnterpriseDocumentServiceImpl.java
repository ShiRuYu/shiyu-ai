package com.shiyu.ai.knowledge.implementation.application.service;


import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService.DocumentView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService.VersionView;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeAuditService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.application.service.rag.DocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeReviewRecordBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentVersionRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRecordRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 企业文档生命周期服务实现：文档查询、提交/审核/发布/归档流转、版本回滚与删除。
 *
 * <p>上传文件登记与摄取任务编排在 {@link EnterpriseDocumentIngestionServiceImpl}；
 * 两服务共享的校验、视图转换与索引重建入队在 {@link EnterpriseDocumentSupport}。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EnterpriseDocumentServiceImpl implements EnterpriseDocumentService {

    /**
     * 文档仓储，分页查询与生命周期状态落库。
     */
    private final KnowledgeDocumentRepository documentRepository;
    /**
     * 空间仓储，读取审核/绑定模式判定发布路径。
     */
    private final KnowledgeSpaceRepository spaceRepository;
    private final KnowledgeDocumentVersionRepository versionRepository;
    private final KnowledgeRecordRepository recordRepository;
    /**
     * 空间服务，做 VIEWER/EDITOR/REVIEWER 权限校验。
     */
    private final KnowledgeSpaceService spaceService;
    /**
     * 审计服务，记录生命周期流转与删除动作。
     */
    private final KnowledgeAuditService auditService;
    /**
     * 文档关联服务，校验必绑知识点并在删除时清关系。
     */
    private final KnowledgeDocumentRelationService documentRelationService;
    /**
     * 摄取服务，回滚时查/复制版本切片，删除时清切片。
     */
    private final DocumentIngestionService ingestionService;
    /**
     * 编程式事务执行器，删除流程的事务边界。
     */
    private final TransactionTemplateExecutor transactionTemplateExecutor;
    /**
     * 存储元数据，物理对象删除后标记已删除。
     */
    private final StorageMetadataStore storageMetadataStore;
    /**
     * 对象存储，事务外删除文档物理文件。
     */
    private final ObjectStorage objectStorage;
    /** 共享助手，提供文档校验、视图转换与索引重建入队。 */
    private final EnterpriseDocumentSupport support;

    /**
     * 校验 VIEWER 权限后按标题关键字、生命周期与解析状态分页查空间内文档（标识倒序），逐条转视图。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param spaceId 知识空间标识，须有查看权限
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword 标题模糊匹配关键字，为空时不过滤
     * @param lifecycleStatus 生命周期状态编码，解析为枚举过滤，未知时不过滤
     * @param parseStatus 解析状态编码，解析为枚举过滤，未知时不过滤
     * @return 当前页文档视图与总条数
     */
    @Override
    public PageData<DocumentView> page(
            ActorContext actor,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            String lifecycleStatus,
            String parseStatus) {
        support.requireActor(actor);
        spaceService.requireAccess(spaceId, KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        PageData<KnowledgeDocumentBO> result =
                documentRepository.pageBySpace(
                        actor.tenantId(),
                        spaceId,
                        PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize),
                        keyword,
                        DocumentLifecycleStatus.fromCode(lifecycleStatus),
                        DocumentParseStatus.fromCode(parseStatus));
        return new PageData<>(
                result.getItems().stream().map(support::toView).toList(), result.getTotal());
    }

    /**
     * 先按租户定位文档，再校验其所属空间 VIEWER 权限，返回文档视图。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 文档当前视图
     */
    @Override
    public DocumentView get(ActorContext actor, Long documentId) {
        KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
        spaceService.requireAccess(
                document.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return support.toView(document);
    }

    /**
     * 校验所属空间 VIEWER 权限后，列出文档全部版本并逐条转版本视图。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @return 版本视图列表，无版本时为空列表
     */
    @Override
    public List<VersionView> versions(ActorContext actor, Long documentId) {
        KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
        spaceService.requireAccess(
                document.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return versionRepository.findVersions(actor.tenantId(), documentId).stream()
                .map(support::toVersionView)
                .toList();
    }

    /**
     * 事务内走通用流转：EDITOR 把 DRAFT 文档提交为 REVIEWING，同步当前版本状态，写审核记录与审计日志
     * 。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 提交备注，随审核记录与审计日志保存，可为空
     * @return 流转后的文档视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DocumentView submit(ActorContext actor, Long documentId, String comment) {
        return transition(
                actor,
                documentId,
                DocumentLifecycleStatus.DRAFT,
                DocumentLifecycleStatus.REVIEWING,
                "SUBMIT",
                KnowledgeSpaceService.SpaceRole.EDITOR,
                comment);
    }

    /**
     * 事务内审核通过：先校验必绑知识点要求，再由 REVIEWER 把 REVIEWING 文档发布为 PUBLISHED；解析非
     * READY 时拒绝，发布后记发布时间、写审核与审计并触发索引重建。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 审核意见，随审核记录与审计日志保存，可为空
     * @return 发布后的文档视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DocumentView approve(ActorContext actor, Long documentId, String comment) {
        KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
        requireRequiredBindings(actor, document);
        return transition(
                actor,
                documentId,
                DocumentLifecycleStatus.REVIEWING,
                DocumentLifecycleStatus.PUBLISHED,
                "APPROVE",
                KnowledgeSpaceService.SpaceRole.REVIEWER,
                comment);
    }

    /**
     * 事务内审核驳回：REVIEWER 把 REVIEWING 文档退回 DRAFT，同步当前版本状态，写审核记录与审计日志。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 驳回意见，随审核记录与审计日志保存，可为空
     * @return 退回草稿后的文档视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DocumentView reject(ActorContext actor, Long documentId, String comment) {
        return transition(
                actor,
                documentId,
                DocumentLifecycleStatus.REVIEWING,
                DocumentLifecycleStatus.DRAFT,
                "REJECT",
                KnowledgeSpaceService.SpaceRole.REVIEWER,
                comment);
    }

    /**
     * 事务内直接发布：空间审核模式为 REQUIRED 时抛错要求走审核；必绑知识点未关联或解析非 READY 时拒
     * 绝；EDITOR 把文档置 PUBLISHED（不校验原状态），记发布时间并触发索引重建。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 发布备注，随审核记录与审计日志保存，可为空
     * @return 发布后的文档视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DocumentView publish(ActorContext actor, Long documentId, String comment) {
        KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
        KnowledgeSpaceBO space =
                spaceRepository.findSpace(actor.tenantId(), document.getSpaceId());
        requireRequiredBindings(actor, document);
        boolean reviewRequired = space != null && "REQUIRED".equals(space.getReviewMode());
        if (reviewRequired) {
            throw new ServiceException("该知识空间要求审核，请通过审核操作发布文档");
        }
        return transition(
                actor,
                documentId,
                null,
                DocumentLifecycleStatus.PUBLISHED,
                "PUBLISH",
                KnowledgeSpaceService.SpaceRole.EDITOR,
                comment);
    }

    /**
     * 事务内归档：EDITOR 把 PUBLISHED 文档置 ARCHIVED，同步当前版本状态，写审核与审计并触发索引重建
     * 退出检索。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param comment 归档备注，随审核记录与审计日志保存，可为空
     * @return 归档后的文档视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DocumentView archive(ActorContext actor, Long documentId, String comment) {
        return transition(
                actor,
                documentId,
                DocumentLifecycleStatus.PUBLISHED,
                DocumentLifecycleStatus.ARCHIVED,
                "ARCHIVE",
                KnowledgeSpaceService.SpaceRole.EDITOR,
                comment);
    }

    /**
     * 事务内回滚：EDITOR 权限下校验目标版本属于该文档、解析 READY 且有切片后，复制出新版本并复制切片
     * 设为当前版本；原已发布且空间不强制审核时直接发布并重建索引，否则落草稿；全程写 ROLLBACK 审计。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     * @param versionId 回滚目标版本标识
     * @return 回滚后的文档视图
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DocumentView rollback(ActorContext actor, Long documentId, Long versionId) {
        KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
        spaceService.requireAccess(
                document.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        boolean wasPublished = document.getLifecycleStatus() == DocumentLifecycleStatus.PUBLISHED;
        KnowledgeSpaceBO space =
                spaceRepository.findSpace(actor.tenantId(), document.getSpaceId());
        boolean reviewRequired = space != null && "REQUIRED".equals(space.getReviewMode());
        boolean publishImmediately = wasPublished && !reviewRequired;
        KnowledgeDocumentVersionBO source =
                versionRepository.findVersion(actor.tenantId(), versionId);
        if (source == null || !documentId.equals(source.getDocumentId())) {
            throw new ServiceException("文档版本不存在");
        }
        if (source.getParseStatus() != DocumentParseStatus.READY
                || !ingestionService.hasChunks(actor.tenantId(), documentId, versionId)) {
            throw new ServiceException("所选版本没有可用的解析结果和切片，无法回滚");
        }
        KnowledgeDocumentVersionBO version = copyVersion(source);
        version.setVersionNo(versionRepository.nextVersionNo(actor.tenantId(), documentId));
        version.setLifecycleStatus(
                publishImmediately
                        ? DocumentLifecycleStatus.PUBLISHED
                        : DocumentLifecycleStatus.DRAFT);
        version.setPublishedAt(publishImmediately ? LocalDateTime.now() : null);
        versionRepository.insertVersion(actor.tenantId(), version);
        if (version.getId() == null
                || !ingestionService.copyVersionChunks(
                        actor.tenantId(), documentId, versionId, version.getId())) {
            throw new ServiceException("复制文档版本切片失败，无法回滚");
        }
        document.setCurrentVersionId(version.getId());
        document.setTitle(version.getTitle());
        document.setLifecycleStatus(
                publishImmediately
                        ? DocumentLifecycleStatus.PUBLISHED
                        : DocumentLifecycleStatus.DRAFT);
        document.setParseStatus(version.getParseStatus());
        document.setObjectKey(version.getObjectKey());
        document.setChecksum(version.getChecksum());
        document.setContent(version.getContent());
        documentRepository.update(actor.tenantId(), document);
        auditService.record(
                actor, document.getSpaceId(), "DOCUMENT", documentId, "ROLLBACK", versionId);
        if (publishImmediately) {
            support.enqueueIndexRebuild(actor.tenantId(), document.getSpaceId());
        }
        return support.toView(document);
    }

    /**
     * 删除文档：先在编程式事务内校验 EDITOR 权限，清除知识点绑定与文档间关系、切片和文档记录，写审计
     * 并触发索引重建；事务外再删物理对象，失败仅告警待一致性任务处理，成功则标记存储元数据已删除。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param documentId 文档标识，须属于操作者租户
     */
    @Override
    public void delete(ActorContext actor, Long documentId) {
        support.requireActor(actor);
        DeletionContext deletion =
                transactionTemplateExecutor.execute(
                        new DefaultTransactionDefinition(),
                        () -> {
                            KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
                            spaceService.requireAccess(
                                    document.getSpaceId(),
                                    KnowledgeSpaceService.SpaceRole.EDITOR,
                                    actor);
                            documentRelationService.removeDocumentRelations(actor, documentId);
                            ingestionService.delete(
                                    new com.shiyu.ai.kernel.context.TenantId(
                                            document.getTenantId()),
                                    documentId);
                            documentRepository.deleteById(actor.tenantId(), documentId);
                            auditService.record(
                                    actor,
                                    document.getSpaceId(),
                                    "DOCUMENT",
                                    documentId,
                                    "DELETE",
                                    null);
                            support.enqueueIndexRebuild(actor.tenantId(), document.getSpaceId());
                            return new DeletionContext(
                                    document.getTenantId(),
                                    document.getSpaceId(),
                                    document.getObjectKey());
                        });
        if (deletion.objectKey() != null && !deletion.objectKey().isBlank()) {
            boolean physicalDeleted = false;
            try {
                objectStorage.delete(deletion.objectKey());
                physicalDeleted = true;
            } catch (IOException exception) {
                log.warn(
                        "文档记录已删除，但物理对象删除失败，等待存储一致性任务处理，"
                                + "tenantId={}, spaceId={}, objectKey={}",
                        deletion.tenantId(),
                        deletion.spaceId(),
                        deletion.objectKey(),
                        exception);
            }
            if (physicalDeleted && deletion.tenantId() != null) {
                storageMetadataStore.markObjectDeleted(deletion.tenantId(), deletion.objectKey());
            }
        }
    }

    /**
     * 删除事务的回传上下文：租户、空间与待删物理对象键，供事务外清理使用。
     */
    private record DeletionContext(Long tenantId, Long spaceId, String objectKey) {}

    /**
     * 执行文档生命周期状态转换的公共路径，供提交审核、审核通过/驳回、直接发布与归档共用。
     *
     * <p>先校验操作者在文档所属空间具备 {@code role} 权限，再校验当前状态：{@code expected}
     * 非空且与文档当前生命周期状态不一致时抛 {@code ServiceException}；目标为已发布时还要求
     * 解析状态为 READY。转换同时落到文档与当前版本（发布时记录发布时间），并写入一条审核
     * 记录与审计日志；目标为已发布或已归档时触发空间索引重建入队。
     *
     * @param actor 操作者上下文，决定租户与权限校验主体
     * @param documentId 待转换状态的文档标识
     * @param expected 允许执行转换的当前状态，为 null 时不校验当前状态（直接发布路径）
     * @param target 转换后的目标生命周期状态
     * @param action 动作代码（如 SUBMIT/APPROVE/REJECT/PUBLISH/ARCHIVE），写入审核记录与审计日志
     * @param role 执行该转换所需的最低空间角色
     * @param comment 操作备注，随审核记录与审计日志保存，可为空
     * @return 转换后的文档视图
     */
    protected DocumentView transition(
            ActorContext actor,
            Long documentId,
            DocumentLifecycleStatus expected,
            DocumentLifecycleStatus target,
            String action,
            KnowledgeSpaceService.SpaceRole role,
            String comment) {
        KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
        spaceService.requireAccess(document.getSpaceId(), role, actor);
        if (expected != null && expected != document.getLifecycleStatus()) {
            throw new ServiceException(
                    "当前状态不允许执行该操作: "
                            + (document.getLifecycleStatus() == null
                                    ? null
                                    : document.getLifecycleStatus().code()));
        }
        if (target == DocumentLifecycleStatus.PUBLISHED
                && document.getParseStatus() != DocumentParseStatus.READY) {
            throw new ServiceException("文档尚未解析完成，不能发布");
        }
        document.setLifecycleStatus(target);
        documentRepository.update(actor.tenantId(), document);
        KnowledgeDocumentVersionBO version =
                versionRepository.findVersion(actor.tenantId(), document.getCurrentVersionId());
        if (version != null) {
            version.setLifecycleStatus(target);
            if (target == DocumentLifecycleStatus.PUBLISHED) {
                version.setPublishedAt(LocalDateTime.now());
            }
            versionRepository.updateVersion(actor.tenantId(), version);
        }
        KnowledgeReviewRecordBO review = new KnowledgeReviewRecordBO();
        review.setDocumentId(documentId);
        review.setVersionId(document.getCurrentVersionId());
        review.setAction(action);
        review.setCommentText(comment);
        review.setStatus(1);
        review.setDelFlag(0);
        recordRepository.insertReview(actor.tenantId(), review);
        auditService.record(actor, document.getSpaceId(), "DOCUMENT", documentId, action, comment);
        if (target == DocumentLifecycleStatus.PUBLISHED
                || target == DocumentLifecycleStatus.ARCHIVED) {
            support.enqueueIndexRebuild(actor.tenantId(), document.getSpaceId());
        }
        return support.toView(document);
    }

    private void requireRequiredBindings(ActorContext actor, KnowledgeDocumentBO document) {
        KnowledgeSpaceBO space =
                spaceRepository.findSpace(actor.tenantId(), document.getSpaceId());
        if (space != null
                && "REQUIRED".equals(space.getBindingMode())
                && documentRelationService.listPointIds(actor, document.getId()).isEmpty()) {
            throw new ServiceException("当前知识空间要求文档至少关联一个知识点后才能发布");
        }
    }

    private KnowledgeDocumentVersionBO copyVersion(KnowledgeDocumentVersionBO source) {
        KnowledgeDocumentVersionBO target = new KnowledgeDocumentVersionBO();
        target.setDocumentId(source.getDocumentId());
        target.setSpaceId(source.getSpaceId());
        target.setTitle(source.getTitle());
        target.setContent(source.getContent());
        target.setStorageProvider(source.getStorageProvider());
        target.setObjectKey(source.getObjectKey());
        target.setMimeType(source.getMimeType());
        target.setFileSize(source.getFileSize());
        target.setChecksum(source.getChecksum());
        target.setParseStatus(source.getParseStatus());
        target.setModelProfile(source.getModelProfile());
        target.setDelFlag(0);
        return target;
    }
}

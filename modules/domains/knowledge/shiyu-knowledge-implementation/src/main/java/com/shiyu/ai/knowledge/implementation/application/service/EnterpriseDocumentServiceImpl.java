package com.shiyu.ai.knowledge.implementation.application.service;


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
     * documentRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final KnowledgeDocumentRepository documentRepository;
    /**
     * spaceRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final KnowledgeSpaceRepository spaceRepository;
    private final KnowledgeDocumentVersionRepository versionRepository;
    private final KnowledgeRecordRepository recordRepository;
    /**
     * spaceService 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final KnowledgeSpaceService spaceService;
    /**
     * 审计服务，表示当前对象中的对应属性。
     */
    private final KnowledgeAuditService auditService;
    /**
     * documentRelationService 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final KnowledgeDocumentRelationService documentRelationService;
    /**
     * ingestionService 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final DocumentIngestionService ingestionService;
    /**
     * transactionTemplateExecutor 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final TransactionTemplateExecutor transactionTemplateExecutor;
    /**
     * storageMetadataStore 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final StorageMetadataStore storageMetadataStore;
    /**
     * objectStorage 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final ObjectStorage objectStorage;
    /** 共享助手，提供文档校验、视图转换与索引重建入队。 */
    private final EnterpriseDocumentSupport support;

    /**
     * 查询 Enterprise 文档 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param spaceId 用于定位space的标识。
     * @param pageNum 用于完成本次业务处理的 pageNum 参数。
     * @param pageSize 每页返回的数据数量。
     * @param keyword 用于完成本次业务处理的 keyword 参数。
     * @param lifecycleStatus 用于完成本次业务处理的 lifecycleStatus 参数。
     * @param parseStatus 用于完成本次业务处理的 parseStatus 参数。
     * @return 返回 Enterprise 文档 相关操作生成的结果数据。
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
                        pageNum,
                        pageSize,
                        keyword,
                        DocumentLifecycleStatus.fromCode(lifecycleStatus),
                        DocumentParseStatus.fromCode(parseStatus));
        return new PageData<>(
                result.getItems().stream().map(support::toView).toList(), result.getTotal());
    }

    /**
     * 查询 Enterprise 文档 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param documentId 用于定位document的标识。
     * @return 返回 Enterprise 文档 相关操作生成的结果数据。
     */
    @Override
    public DocumentView get(ActorContext actor, Long documentId) {
        KnowledgeDocumentBO document = support.requireDocument(actor, documentId);
        spaceService.requireAccess(
                document.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return support.toView(document);
    }

    /**
     * 执行 Enterprise 文档 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param documentId 用于定位document的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
     * 执行 Enterprise 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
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
     * 执行 Enterprise 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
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
     * 执行 Enterprise 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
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
     * 执行 Enterprise 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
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
     * 执行 Enterprise 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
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
     * 执行 Enterprise 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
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
     * 删除或移除 Enterprise 文档 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param documentId 用于定位document的标识。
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
                        "文档记录已删除，但物理对象删除失败，等待存储一致性任务处理，objectKeyLength={}",
                        deletion.objectKey() == null ? 0 : deletion.objectKey().length(),
                        exception);
            }
            if (physicalDeleted && deletion.tenantId() != null) {
                storageMetadataStore.markObjectDeleted(deletion.tenantId(), deletion.objectKey());
            }
        }
    }

    /**
     * 封装 Deletion 相关的不可变数据及其字段约束。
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

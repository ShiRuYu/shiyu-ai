package com.shiyu.ai.knowledge.implementation.application.service;

import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService.StoredFileRequest;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService.UploadResult;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeAuditService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentVersionRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIngestionJobRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * 企业文档摄取注册服务实现：登记已存储文件，创建文档、首个版本与摄取任务。
 *
 * <p>登记全过程在一个事务内完成；重复文件按空间内校验和幂等返回，摄取任务按
 * 空间与校验和组成的幂等键去重或改绑。
 */
@Service
@RequiredArgsConstructor
public class EnterpriseDocumentIngestionServiceImpl implements EnterpriseDocumentIngestionService {

    /** 文档仓储，用于查重与写入文档记录。 */
    private final KnowledgeDocumentRepository documentRepository;
    /** 空间仓储，用于读取空间的向量模型配置写入首个版本。 */
    private final KnowledgeSpaceRepository spaceRepository;
    /** 文档版本仓储，用于写入首个版本。 */
    private final KnowledgeDocumentVersionRepository versionRepository;
    /** 摄取任务仓储，用于按幂等键查重、写入或改绑摄取任务。 */
    private final KnowledgeIngestionJobRepository jobRepository;
    /** 空间服务，用于校验操作者的空间编辑权限。 */
    private final KnowledgeSpaceService spaceService;
    /** 审计服务，用于记录文档上传审计日志。 */
    private final KnowledgeAuditService auditService;
    /** 存储元数据仓储，用于按对象键关联存储对象记录。 */
    private final StorageMetadataStore storageMetadataStore;
    /** 共享助手，提供操作者校验与文档视图转换。 */
    private final EnterpriseDocumentSupport support;

    /**
     * 登记已上传到对象存储的文件：创建文档与首个版本并入队摄取任务。
     *
     * <p>同一空间内校验和相同的文件视为重复上传，直接返回已有文档与版本、不再建任务；
     * 幂等任务键已存在但原文档已删除时，任务改绑到新文档重新排队。文档、版本、任务
     * 与审计日志在同一事务内写入。
     *
     * @param actor 操作者上下文，决定租户与空间编辑权限校验
     * @param request 已存储文件的登记信息（空间、标题、对象键、校验和等）
     * @return 登记结果，含文档视图、版本标识、摄取任务标识与是否重复上传
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public UploadResult registerStoredFile(ActorContext actor, StoredFileRequest request) {
        support.requireActor(actor);
        spaceService.requireAccess(
                request.spaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        KnowledgeDocumentBO duplicate =
                documentRepository.findBySpaceAndChecksum(
                        actor.tenantId(), request.spaceId(), request.checksum());
        if (duplicate != null) {
            return new UploadResult(support.toView(duplicate), duplicate.getCurrentVersionId(), null, true);
        }

        KnowledgeDocumentBO document = new KnowledgeDocumentBO();
        document.setSpaceId(request.spaceId());
        document.setTitle(request.title());
        document.setContent("");
        document.setDocType(extension(request.originalName()));
        document.setSource("UPLOAD");
        document.setLifecycleStatus(DocumentLifecycleStatus.DRAFT);
        document.setParseStatus(DocumentParseStatus.PENDING);
        document.setStorageProvider(defaultText(request.storageProvider(), "local"));
        Long tenantId = actor.tenantId().value();
        Long storageObjectId =
                storageMetadataStore
                        .findObjectByKey(tenantId, request.objectKey())
                        .map(StorageMetadataStore.StorageObjectRecord::id)
                        .orElse(null);
        document.setStorageObjectId(storageObjectId);
        document.setObjectKey(request.objectKey());
        document.setMimeType(request.mimeType());
        document.setFileSize(request.fileSize());
        document.setChecksum(request.checksum());
        document.setStatus(1);
        document.setDelFlag(0);
        requireWrite(documentRepository.insert(actor.tenantId(), document), "注册知识文档");

        KnowledgeSpaceBO space =
                spaceRepository.findSpace(actor.tenantId(), request.spaceId());
        KnowledgeDocumentVersionBO version = new KnowledgeDocumentVersionBO();
        version.setDocumentId(document.getId());
        version.setSpaceId(request.spaceId());
        version.setVersionNo(1);
        version.setTitle(request.title());
        version.setStorageProvider(document.getStorageProvider());
        version.setObjectKey(request.objectKey());
        version.setMimeType(request.mimeType());
        version.setFileSize(request.fileSize());
        version.setChecksum(request.checksum());
        version.setLifecycleStatus(DocumentLifecycleStatus.DRAFT);
        version.setParseStatus(DocumentParseStatus.PENDING);
        version.setModelProfile(space == null ? "default" : space.getEmbeddingProfile());
        version.setStorageObjectId(storageObjectId);
        version.setDelFlag(0);
        versionRepository.insertVersion(actor.tenantId(), version);

        document.setCurrentVersionId(version.getId());
        documentRepository.update(actor.tenantId(), document);

        String jobKey = "INGEST:" + request.spaceId() + ":" + request.checksum();
        KnowledgeIngestionJobBO job = jobRepository.findJobByKey(actor.tenantId(), jobKey);
        if (job == null) {
            job = new KnowledgeIngestionJobBO();
            job.setJobKey(jobKey);
            job.setJobType("INGEST");
            job.setSpaceId(request.spaceId());
            job.setDocumentId(document.getId());
            job.setVersionId(version.getId());
            job.setActorUserId(actor.userId().value());
            job.setJobStatus(IngestionJobStatus.PENDING);
            job.setStage(IngestionJobStage.QUEUED);
            job.setProgress(0);
            job.setAttempts(0);
            job.setMaxAttempts(3);
            job.setLockVersion(0L);
            job.setDelFlag(0);
            jobRepository.insertJob(actor.tenantId(), job);
        } else {
            KnowledgeDocumentBO previous =
                    job.getDocumentId() == null
                            ? null
                            : documentRepository.selectById(actor.tenantId(), job.getDocumentId());
            if (previous == null || Integer.valueOf(1).equals(previous.getDelFlag())) {
                job.setDocumentId(document.getId());
                job.setVersionId(version.getId());
                job.setActorUserId(actor.userId().value());
                job.setJobStatus(IngestionJobStatus.PENDING);
                job.setStage(IngestionJobStage.QUEUED);
                job.setProgress(0);
                job.setAttempts(0);
                job.setErrorMessage(null);
                job.setHeartbeatTime(null);
                job.setStartedTime(null);
                job.setFinishedTime(null);
                job.setDelFlag(0);
                jobRepository.updateJob(actor.tenantId(), job);
            }
        }
        auditService.record(
                actor, request.spaceId(), "DOCUMENT", document.getId(), "UPLOAD", request);
        return new UploadResult(support.toView(document), version.getId(), job.getId(), false);
    }

    /**
     * 校验写入行数，未写入当前租户数据时抛业务异常触发事务回滚。
     *
     * @param rows 实际写入行数
     * @param operation 操作名称，用于异常消息
     */
    private void requireWrite(int rows, String operation) {
        if (rows < 1) {
            throw new ServiceException(operation + "失败: 未写入当前租户数据");
        }
    }

    /**
     * 从原始文件名提取小写扩展名作为文档类型，无扩展名时按 txt 处理。
     *
     * @param name 原始文件名
     * @return 小写扩展名
     */
    private String extension(String name) {
        int index = name.lastIndexOf('.');
        return index < 0 ? "txt" : name.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 文本为空时返回兜底值，否则返回原值。
     *
     * @param value 原始文本，可为空
     * @param fallback 兜底文本
     * @return 非空文本
     */
    private String defaultText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}

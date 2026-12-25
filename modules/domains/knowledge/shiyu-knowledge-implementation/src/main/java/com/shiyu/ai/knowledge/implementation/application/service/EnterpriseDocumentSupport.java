package com.shiyu.ai.knowledge.implementation.application.service;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService.DocumentView;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService.VersionView;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIngestionJobRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;


/**
 * 企业文档生命周期与摄取注册两个服务共享的校验、视图转换与索引重建入队助手。
 *
 * <p>无状态组件：文档存在性与租户归属校验、BO 到视图的转换、空间索引重建任务入队
 * 在两个服务中语义一致，集中在此避免两份实现漂移。
 */
@Component
@RequiredArgsConstructor
class EnterpriseDocumentSupport {

    /** 文档仓储，用于按标识加载文档并校验租户归属。 */
    private final KnowledgeDocumentRepository documentRepository;
    /** 摄取任务仓储，用于写入索引重建任务。 */
    private final KnowledgeIngestionJobRepository jobRepository;

    /**
     * 校验操作者上下文存在，缺失时拒绝执行。
     *
     * @param actor 操作者上下文
     */
    void requireActor(ActorContext actor) {
        if (actor == null) {
            throw new ServiceException("当前租户或用户上下文不存在");
        }
    }

    /**
     * 按标识加载文档并校验其属于操作者所在租户，不存在或跨租户时抛业务异常。
     *
     * @param actor 操作者上下文，决定租户范围
     * @param documentId 文档标识
     * @return 租户内的文档对象
     */
    KnowledgeDocumentBO requireDocument(ActorContext actor, Long documentId) {
        requireActor(actor);
        KnowledgeDocumentBO document = documentRepository.selectById(actor.tenantId(), documentId);
        if (document == null
                || document.getTenantId() == null
                || !document.getTenantId().equals(actor.tenantId().value())) {
            throw new ServiceException("文档不存在: " + documentId);
        }
        return document;
    }

    /**
     * 把文档对象转换为对外视图，生命周期与解析状态输出为状态编码字符串。
     *
     * @param document 文档对象
     * @return 文档视图
     */
    DocumentView toView(KnowledgeDocumentBO document) {
        return new DocumentView(
                document.getId(),
                document.getSpaceId(),
                document.getCurrentVersionId(),
                document.getTitle(),
                document.getDocType(),
                document.getSource(),
                document.getLifecycleStatus() == null
                        ? null
                        : document.getLifecycleStatus().code(),
                document.getParseStatus() == null ? null : document.getParseStatus().code(),
                document.getObjectKey(),
                document.getMimeType(),
                document.getFileSize(),
                document.getChecksum(),
                document.getCreateTime(),
                document.getUpdateTime());
    }

    /**
     * 把文档版本对象转换为对外视图，生命周期与解析状态输出为状态编码字符串。
     *
     * @param version 文档版本对象
     * @return 版本视图
     */
    VersionView toVersionView(KnowledgeDocumentVersionBO version) {
        return new VersionView(
                version.getId(),
                version.getDocumentId(),
                version.getSpaceId(),
                version.getVersionNo(),
                version.getTitle(),
                version.getLifecycleStatus() == null
                        ? null
                        : version.getLifecycleStatus().code(),
                version.getParseStatus() == null ? null : version.getParseStatus().code(),
                version.getObjectKey(),
                version.getMimeType(),
                version.getFileSize(),
                version.getChecksum(),
                version.getModelProfile(),
                version.getPublishedAt(),
                version.getCreateTime());
    }

    /**
     * 为空间入队一条索引重建任务，由摄取 worker 异步执行。
     *
     * <p>在调用方的事务内写入任务行：发布、归档、回滚与删除的状态变更与重建任务
     * 同事务提交或回滚，不会出现状态已变但重建任务丢失。
     *
     * @param tenantId 租户标识
     * @param spaceId 需要重建索引的知识空间标识
     */
    void enqueueIndexRebuild(TenantId tenantId, Long spaceId) {
        KnowledgeIngestionJobBO job = new KnowledgeIngestionJobBO();
        job.setJobKey("INDEX_REBUILD:" + spaceId + ":" + Ids.hyphenated());
        job.setJobType("INDEX_REBUILD");
        job.setSpaceId(spaceId);
        job.setJobStatus(IngestionJobStatus.PENDING);
        job.setStage(IngestionJobStage.QUEUED);
        job.setProgress(0);
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setLockVersion(0L);
        job.setDelFlag(0);
        jobRepository.insertJob(tenantId, job);
    }
}

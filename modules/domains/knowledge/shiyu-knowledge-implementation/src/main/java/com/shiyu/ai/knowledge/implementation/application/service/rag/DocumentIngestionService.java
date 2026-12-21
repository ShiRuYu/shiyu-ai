package com.shiyu.ai.knowledge.implementation.application.service.rag;

import com.shiyu.ai.knowledge.implementation.application.port.rag.ChunkSplitter;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;
import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParserRegistry;
import com.shiyu.ai.knowledge.implementation.application.port.rag.ChunkSplitter.Chunk;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentVersionRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIngestionJobRepository;
import com.shiyu.ai.model.contract.api.EmbeddingService;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

/**
 * 文档摄取执行服务：把解析后的正文分块、逐块生成嵌入向量并连同元数据落库，按文档版本整体替换切片；带
 * 租约的发布路径在事务内原子替换切片并推进文档与任务状态。
 */
@Slf4j
@Service
public class DocumentIngestionService {

    /**
     * 嵌入服务，逐块生成向量。
     */
    private final EmbeddingService embeddingService;
    /**
     * 切片仓储，按文档版本整体替换、复制与删除切片。
     */
    private final KnowledgeChunkRepository chunkRepository;
    private final KnowledgeIngestionJobRepository jobRepository;
    private final KnowledgeDocumentVersionRepository versionRepository;
    /**
     * 分块器，切分正文并估算 token 数。
     */
    private final ChunkSplitter chunkSplitter;
    /**
     * 解析器注册表，按格式选文档解析器。
     */
    private final DocumentParserRegistry parserRegistry;

    /**
     * 摄取发布事务模板（agent 数据源）；兼容构造路径下为空，此时带租约发布不可用。
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * 发布串行锁：嵌入可并发，但切片整体替换（删旧+批量插新，含大 BLOB）串行执行，
     * 避免多个摄取任务同时压 H2 MVStore 写路径（魔搭文件库曾报 MVStoreException
     * Map entry table.224）。锁只包发布事务，不包嵌入生成。
     */
    private static final Object PUBLISH_LOCK = new Object();

    @Autowired
    public DocumentIngestionService(
            EmbeddingService embeddingService,
            KnowledgeChunkRepository chunkRepository,
            KnowledgeIngestionJobRepository jobRepository,
            KnowledgeDocumentVersionRepository versionRepository,
            @Qualifier("agentDataSource") javax.sql.DataSource dataSource,
            DocumentParserRegistry parserRegistry,
            ChunkSplitter chunkSplitter) {
        this.embeddingService = embeddingService;
        this.chunkRepository = chunkRepository;
        this.jobRepository = jobRepository;
        this.versionRepository = versionRepository;
        this.transactionTemplate =
                new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        this.chunkSplitter = chunkSplitter;
        this.parserRegistry =
                parserRegistry != null ? parserRegistry : new DocumentParserRegistry(List.of());
    }

    public DocumentIngestionService(
            EmbeddingService embeddingService,
            KnowledgeChunkRepository chunkRepository,
            KnowledgeIngestionJobRepository jobRepository,
            KnowledgeDocumentVersionRepository versionRepository,
            DocumentParserRegistry parserRegistry,
            ChunkSplitter chunkSplitter) {
        this.embeddingService = embeddingService;
        this.chunkRepository = chunkRepository;
        this.jobRepository = jobRepository;
        this.versionRepository = versionRepository;
        this.transactionTemplate = null;
        this.chunkSplitter = chunkSplitter;
        this.parserRegistry =
                parserRegistry != null ? parserRegistry : new DocumentParserRegistry(List.of());
    }

    /** 保留兼容构造方法，供仅验证操作者的既有直接调用方使用。 */
    public DocumentIngestionService(
            EmbeddingService embeddingService,
            KnowledgeChunkRepository chunkRepository,
            DocumentParserRegistry parserRegistry,
            ChunkSplitter chunkSplitter) {
        this(embeddingService, chunkRepository, null, null, parserRegistry, chunkSplitter);
    }

    /**
     * 根据文件格式获取对应的文档解析器，与后台摄取路径同一语义：
     * 别名规范化（markdown→md、htm→html）后匹配，未知格式回退纯文本解析器。
     */
    public Optional<DocumentParser> findParser(String format) {
        return parserRegistry.select(format);
    }

    /**
     * 解析并注入文档；调用方必须提供已认证的 actor，以便所有分片和向量操作 绑定到同一租户。
     *
     * @param actor 已认证的租户和用户上下文
     * @param documentId 文档 ID
     * @param content 文本内容（已解析）
     * @param knowledgeIds 关联知识点 ID
     */
    public List<KnowledgeChunkBO> ingest(
            ActorContext actor,
            Long spaceId,
            Long documentId,
            Long versionId,
            String content,
            List<Long> knowledgeIds) {
        if (actor == null) {
            throw new IllegalArgumentException("actor is required");
        }
        return ingestInternal(actor, spaceId, documentId, versionId, content, knowledgeIds);
    }

    private List<KnowledgeChunkBO> ingestInternal(
            ActorContext actor,
            Long spaceId,
            Long documentId,
            Long versionId,
            String content,
            List<Long> knowledgeIds) {
        TenantId ownerTenant = actor.tenantId();
        if (versionRepository != null) {
            KnowledgeDocumentVersionBO version =
                    versionRepository.findVersion(ownerTenant, versionId);
            if (version == null || !documentId.equals(version.getDocumentId())) {
                throw new IllegalArgumentException("document version does not belong to document");
            }
        }
        List<KnowledgeChunkBO> chunkDOs = buildChunks(
                actor, spaceId, documentId, versionId, content, knowledgeIds);
        synchronized (PUBLISH_LOCK) {
            if (!chunkRepository.replaceByDocumentVersion(
                    ownerTenant, documentId, versionId, chunkDOs)) {
                return List.of();
            }
        }
        log.info(
                "文档 {} 注入完成: {} chunks → H2（发布时通过 VectorStoreProvider 构建版本索引）",
                documentId,
                chunkDOs.size());
        return chunkDOs;
    }

    /** 先暂存所有分块并生成嵌入，再发布该不可变文档版本。 */
    private List<KnowledgeChunkBO> buildChunks(
            ActorContext actor,
            Long spaceId,
            Long documentId,
            Long versionId,
            String content,
            List<Long> knowledgeIds) {
        TenantId ownerTenant = actor.tenantId();
        List<Chunk> chunks = chunkSplitter.split(content);
        log.info("文档 {} 切分为 {} 个 Chunk", documentId, chunks.size());

        List<KnowledgeChunkBO> chunkDOs = new ArrayList<>();

        for (Chunk chunk : chunks) {
            float[] vector = embeddingService.embed(actor, chunk.content());

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("documentId", documentId);
            meta.put("tenantId", ownerTenant.value());
            if (spaceId != null) {
                meta.put("spaceId", spaceId);
            }
            meta.put("chunkIndex", chunk.index());
            meta.put("startPos", chunk.startPos());
            meta.put("endPos", chunk.endPos());
            if (knowledgeIds != null && !knowledgeIds.isEmpty()) {
                meta.put("knowledgeId", String.valueOf(knowledgeIds.get(0)));
                meta.put(
                        "knowledgeIds",
                        knowledgeIds.stream()
                                .map(String::valueOf)
                                .collect(java.util.stream.Collectors.joining(",")));
            }
            KnowledgeChunkBO chunkDO = new KnowledgeChunkBO();
            chunkDO.setDocumentId(documentId);
            chunkDO.setTenantId(ownerTenant.value());
            chunkDO.setSpaceId(spaceId);
            chunkDO.setVersionId(versionId);
            chunkDO.setContent(chunk.content());
            chunkDO.setEmbeddingBinary(toBytes(vector));
            chunkDO.setEmbeddingModel("default");
            chunkDO.setEmbeddingDimension(vector.length);
            chunkDO.setMetadata(JSONUtils.toJsonString(meta));
            chunkDO.setChunkIndex(chunk.index());
            chunkDO.setStartOffset(chunk.startPos());
            chunkDO.setEndOffset(chunk.endPos());
            chunkDO.setTokenCount(Math.max(1, chunkSplitter.estimateTokens(chunk.content())));
            chunkDO.setStatus(1);
            chunkDO.setDelFlag(0);
            chunkDOs.add(chunkDO);
        }
        return chunkDOs;
    }

    /** 查询指定文档版本是否存在可用分块。 */
    public boolean hasChunks(TenantId tenantId, Long documentId, Long versionId) {
        return !chunkRepository.findByDocumentVersion(tenantId, documentId, versionId).isEmpty();
    }

    /** 将已有嵌入的分块复制到新建的不可变文档版本。 */
    public boolean copyVersionChunks(
            TenantId tenantId, Long documentId, Long sourceVersionId, Long targetVersionId) {
        return chunkRepository.copyByDocumentVersion(
                tenantId, documentId, sourceVersionId, targetVersionId);
    }

    /** 在租约仍有效时，原子发布暂存分块并更新文档和任务状态。 */
    public boolean ingestIfClaimed(
            ActorContext actor,
            Long spaceId,
            KnowledgeDocumentBO document,
            KnowledgeDocumentVersionBO version,
            KnowledgeIngestionJobBO job,
            String content,
            String title,
            List<Long> knowledgeIds) {
        if (actor == null) throw new IllegalArgumentException("actor is required");
        List<KnowledgeChunkBO> chunks =
                buildChunks(
                        actor,
                        spaceId,
                        job.getDocumentId(),
                        job.getVersionId(),
                        content,
                        knowledgeIds);
        return publishClaimedIngestion(actor.tenantId(), job, version, document, title, chunks);
    }

    public boolean publishClaimedIngestion(
            TenantId tenantId,
            KnowledgeIngestionJobBO job,
            KnowledgeDocumentVersionBO version,
            KnowledgeDocumentBO document,
            String title,
            List<KnowledgeChunkBO> chunks) {
        if (transactionTemplate == null) {
            throw new IllegalStateException("agent transaction manager is required for ingestion publication");
        }
        Boolean published;
        synchronized (PUBLISH_LOCK) {
            published =
                transactionTemplate.execute(
                        status -> {
                            if (!chunkRepository.replaceByDocumentVersionIfClaimed(
                                    tenantId,
                                    job.getDocumentId(),
                                    job.getVersionId(),
                                    job.getId(),
                                    job.getLockVersion(),
                                    chunks)) {
                                return false;
                            }
                            if (!jobRepository.completeClaimedIngestion(
                                    tenantId, job, version, document, title)) {
                                status.setRollbackOnly();
                                return false;
                            }
                            return true;
                        });
        }
        return Boolean.TRUE.equals(published);
    }

    /**
     * 删除文档的全部切片（含各版本），供文档删除流程在事务内调用；不处理文档记录与物理文件。
     *
     * @param tenantId 文档所属租户标识
     * @param documentId 文档标识，须属于操作者租户
     */
    public void delete(TenantId tenantId, Long documentId) {
        chunkRepository.deleteByDocumentId(tenantId, documentId);
    }

    private byte[] toBytes(float[] vector) {
        ByteBuffer buffer =
                ByteBuffer.allocate(vector.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : vector) {
            buffer.putFloat(value);
        }
        return buffer.array();
    }
}

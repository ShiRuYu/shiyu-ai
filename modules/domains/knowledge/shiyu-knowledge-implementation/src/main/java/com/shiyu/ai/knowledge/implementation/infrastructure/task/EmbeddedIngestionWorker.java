package com.shiyu.ai.knowledge.implementation.infrastructure.task;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser.ParseResult;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.common.thread.api.ThreadPoolManager;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.error.ControlFlowSignalException;
import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;
import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParserRegistry;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.application.service.rag.DocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentVersionRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIngestionJobRepository;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 文档摄取后台工作器：应用就绪后按固定延迟轮询待处理摄取任务，受并发上限约束地领取
 * （认领带锁版本，执行期每 30 秒心跳续约，超 5 分钟未心跳的僵死任务先回收）；领取成功后
 * 推进阶段与进度——读取原始文件并做内容安全扫描、按文档类型选解析器抽取文本（源对象
 * 不可读时回退版本已存内容）、再交摄取服务分块、嵌入与建索引。任务版本已被新版本取代
 * 时取消任务；失败按尝试次数决定回待处理重试或置失败终态；认领失效时旧线程以异常中止，
 * 不再发布结果。
 */
@Slf4j
@Component
@DependsOn("databaseInitializer")
public class EmbeddedIngestionWorker {

    /**
     * 摄取任务仓储：轮询、认领、心跳、僵死回收与阶段/终态回写。
     */
    private final KnowledgeIngestionJobRepository jobRepository;
    private final KnowledgeDocumentVersionRepository versionRepository;
    /**
     * 文档仓储：按任务的文档标识取文档记录并回写解析结果。
     */
    private final KnowledgeDocumentRepository documentRepository;
    /**
     * 摄取服务：解析完成后执行分块、嵌入与建索引流水线。
     */
    private final DocumentIngestionService ingestionService;
    /**
     * 对象存储：按版本的对象键打开上传的原始文件。
     */
    private final ObjectStorage objectStorage;
    /**
     * 内容安全扫描：解析前校验文件名、内容类型与字节内容。
     */
    private final ContentSecurityScanner securityScanner;
    /**
     * 解析器注册表：按文档类型选取匹配的文档解析器。
     */
    private final DocumentParserRegistry parserRegistry;
    /**
     * 调度器：周期触发任务轮询，并为执行中的任务定时心跳续约。
     */
    private final ScheduledExecutorService scheduler;
    /**
     * 线程池管理器：提供 {@code knowledge-ingestion} 执行器并发跑任务。
     */
    private final ThreadPoolManager threadPoolManager;
    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
    /**
     * 任务执行器，初始化时从线程池管理器取得；非空即视为已初始化，避免重复启动轮询。
     */
    private ExecutorService executor;
    /**
     * 轮询定时任务句柄，停机时取消。
     */
    private ScheduledFuture<?> pollingTask;

    /**
     * 同时执行的摄取任务上限，配置 {@code shiyu.knowledge.task.parse-concurrency}，默认 2。
     */
    @Value("${shiyu.knowledge.task.parse-concurrency:2}")
    private int concurrency;

    /**
     * 轮询间隔毫秒，配置 {@code shiyu.knowledge.task.poll-delay-ms}，默认 1000，下限按 100 执行。
     */
    @Value("${shiyu.knowledge.task.poll-delay-ms:1000}")
    private long pollDelayMs;

    /**
     * 创建文档摄取后台工作器，注入轮询、认领与执行摄取任务所需的协作组件。
     *
     * @param jobRepository 摄取任务仓储：轮询待处理任务、认领与心跳续约、回收僵死任务、回写终态
     * @param versionRepository 文档版本仓储：按任务的版本标识取版本记录（含原始文件对象键）
     * @param documentRepository 文档仓储：按任务的文档标识取文档记录
     * @param ingestionService 摄取服务：任务认领成功后执行解析、分块与建索引流水线
     * @param objectStorage 对象存储：按版本的对象键打开上传的原始文件
     * @param securityScanner 内容安全扫描：解析前校验文件名、内容类型与字节内容
     * @param parserRegistry 文档解析器注册表：按文档类型选取匹配的解析器
     * @param scheduler 调度器：以固定延迟周期触发任务轮询
     * @param threadPoolManager 线程池管理器：提供 {@code knowledge-ingestion} 执行器并发跑任务
     */
    public EmbeddedIngestionWorker(
            KnowledgeIngestionJobRepository jobRepository,
            KnowledgeDocumentVersionRepository versionRepository,
            KnowledgeDocumentRepository documentRepository,
            DocumentIngestionService ingestionService,
            ObjectStorage objectStorage,
            ContentSecurityScanner securityScanner,
            DocumentParserRegistry parserRegistry,
            ScheduledExecutorService scheduler,
            ThreadPoolManager threadPoolManager) {
        this.jobRepository = jobRepository;
        this.versionRepository = versionRepository;
        this.documentRepository = documentRepository;
        this.ingestionService = ingestionService;
        this.objectStorage = objectStorage;
        this.securityScanner = securityScanner;
        this.parserRegistry = parserRegistry;
        this.scheduler = scheduler;
        this.threadPoolManager = threadPoolManager;
        log.info("Knowledge ingestion worker constructed");
    }

    /**
     * 启动工作器（幂等）：取得 {@code knowledge-ingestion} 执行器、回收僵死任务，并以固定延迟
     * 周期轮询待处理任务；已初始化时直接返回。
     */
    @PostConstruct
    @EventListener(ApplicationReadyEvent.class)
    public synchronized void initialize() {
        if (executor != null) return;
        log.info(
                "Knowledge ingestion worker initializing, concurrency={}, pollDelayMs={}",
                concurrency,
                pollDelayMs);
        executor = threadPoolManager.getExecutor("knowledge-ingestion");
        recoverStaleJobs();
        pollingTask =
                scheduler.scheduleWithFixedDelay(
                        this::safePoll,
                        Math.max(100, pollDelayMs),
                        Math.max(100, pollDelayMs),
                        TimeUnit.MILLISECONDS);
        log.info("Knowledge ingestion worker polling started");
    }

    private void recoverStaleJobs() {
        LocalDateTime staleBefore = LocalDateTime.now().minusMinutes(5);
        for (KnowledgeIngestionJobBO job : jobRepository.findStaleJobs(staleBefore)) {
            TenantId tenantId = jobTenant(job);
            TenantScope.withTenant(
                    tenantId,
                    () -> {
                        jobRepository.recoverStaleIngestionJob(
                                tenantId, job, staleBefore);
                        return null;
                    });
        }
    }

    private void safePoll() {
        try {
            poll();
        } catch (Exception exception) {
            log.error("Knowledge ingestion poll failed; the next poll will retry", exception);
        }
    }

    void poll() {
        recoverStaleJobs();
        int capacity = Math.max(0, concurrency - inFlight.size());
        if (capacity == 0) return;
        List<KnowledgeIngestionJobBO> pendingJobs = jobRepository.pollPendingJobs(capacity);
        if (!pendingJobs.isEmpty()) {
            log.info("Knowledge ingestion worker claimed {} pending jobs", pendingJobs.size());
        }
        for (KnowledgeIngestionJobBO job : pendingJobs) {
            TenantId tenantId = jobTenant(job);
            if (!inFlight.add(job.getId())) continue;
            try {
                executor.submit(
                        () -> {
                            try {
                                TenantScope.withTenant(
                                        tenantId,
                                        () -> {
                                            KnowledgeIngestionJobBO claimed =
                                                    jobRepository.claimIngestionJob(
                                                            tenantId, job.getId());
                                            if (claimed != null) executeClaimed(tenantId, claimed);
                                            return null;
                                        });
                            } catch (RuntimeException exception) {
                                log.error(
                                        "Knowledge ingestion job execution failed outside claim"
                                                + " handling, tenantId={}, spaceId={},"
                                                + " documentId={}, versionId={}, jobId={},"
                                                + " attempts={}/{}, stage={}",
                                        tenantId.value(),
                                        job.getSpaceId(),
                                        job.getDocumentId(),
                                        job.getVersionId(),
                                        job.getId(),
                                        job.getAttempts(),
                                        job.getMaxAttempts(),
                                        job.getStage(),
                                        exception);
                            } finally {
                                inFlight.remove(job.getId());
                            }
                        });
            } catch (RuntimeException exception) {
                inFlight.remove(job.getId());
                throw exception;
            }
        }
    }

    private void execute(TenantId tenantId, Long jobId) {
        try {
            TenantScope.withTenant(
                    tenantId,
                    () -> {
                        KnowledgeIngestionJobBO job =
                                jobRepository.claimIngestionJob(tenantId, jobId);
                        if (job != null) executeClaimed(tenantId, job);
                        return null;
                    });
        } finally {
            inFlight.remove(jobId);
        }
    }

    private void executeClaimed(TenantId tenantId, KnowledgeIngestionJobBO job) {
        ScheduledFuture<?> heartbeat = null;
        try {
            heartbeat =
                    scheduler.scheduleWithFixedDelay(
                            () -> {
                                try {
                                    TenantScope.withTenant(
                                            tenantId,
                                            () -> {
                                                jobRepository.heartbeatIngestionJob(
                                                        tenantId,
                                                        job.getId(),
                                                        job.getLockVersion(),
                                                        LocalDateTime.now());
                                                return null;
                                            });
                                } catch (RuntimeException exception) {
                                    log.warn(
                                            "Knowledge ingestion heartbeat failed, tenantId={},"
                                                    + " spaceId={}, documentId={}, jobId={},"
                                                    + " attempts={}/{}, stage={}",
                                            tenantId.value(),
                                            job.getSpaceId(),
                                            job.getDocumentId(),
                                            job.getId(),
                                            job.getAttempts(),
                                            job.getMaxAttempts(),
                                            job.getStage(),
                                            exception);
                                }
                            },
                            30,
                            30,
                            TimeUnit.SECONDS);
            processClaimed(tenantId, job);
        } catch (Exception exception) {
            fail(tenantId, job, exception);
        } finally {
            if (heartbeat != null) heartbeat.cancel(false);
        }
    }

    private void processClaimed(TenantId tenantId, KnowledgeIngestionJobBO job) {
        KnowledgeDocumentBO document =
                documentRepository.selectById(tenantId, job.getDocumentId());
        KnowledgeDocumentVersionBO version =
                versionRepository.findVersion(tenantId, job.getVersionId());
        if (document == null || version == null) {
            throw new IllegalStateException("任务关联的文档或版本不存在");
        }
        if (!job.getVersionId().equals(document.getCurrentVersionId())) {
            cancelSupersededJob(tenantId, job);
            return;
        }

        update(job, IngestionJobStage.PARSING, 30);
        DocumentParser parser =
                parserRegistry
                        .select(document.getDocType())
                        .orElseThrow(
                                () ->
                                        new IllegalStateException(
                                                "Missing document parser: "
                                                        + document.getDocType()));
        DocumentParser.ParseResult parsed;
        try {
            update(job, IngestionJobStage.READING, 10);
            byte[] bytes;
            try (ObjectStorage.ReadableObject object = objectStorage.open(version.getObjectKey())) {
                bytes = object.inputStream().readAllBytes();
                securityScanner.validate(object.originalName(), object.contentType(), bytes);
            }
            parsed = parser.parse(bytes);
        } catch (IOException storageException) {
            if (version.getContent() == null || version.getContent().isBlank()) {
                throw new IllegalStateException("文档内容不可读取", storageException);
            }
            log.warn(
                    "Source object missing, reusing stored document content, jobId={},"
                            + " documentId={}, versionId={}, objectKey={}",
                    job.getId(),
                    job.getDocumentId(),
                    job.getVersionId(),
                    version.getObjectKey());
            parsed = new DocumentParser.ParseResult(version.getTitle(), version.getContent(), "");
        }
        if (parsed.text() == null || parsed.text().isBlank()) {
            String metadata = parsed.metadata();
            if (metadata != null && metadata.startsWith("error:")) {
                log.warn(
                        "Document parse failed, jobId={}, documentId={}, versionId={},"
                                + " docType={}, metadata={}",
                        job.getId(),
                        job.getDocumentId(),
                        job.getVersionId(),
                        document.getDocType(),
                        metadata);
                throw new IllegalStateException(
                        "文档解析失败（docType=" + document.getDocType() + "）: " + metadata);
            }
            throw new IllegalStateException(
                    "文档未解析出有效文本（空文档，docType=" + document.getDocType() + "）");
        }

        update(job, IngestionJobStage.EMBEDDING, 55);
        if (job.getActorUserId() == null || job.getActorUserId() <= 0) {
            throw new IllegalStateException(
                    "ingestion job has no actorUserId; refusing unattributed embedding");
        }
        ActorContext actor =
                new ActorContext(
                        new TenantId(job.getTenantId()), new UserId(job.getActorUserId()), false);
        version.setContent(parsed.text());
        version.setParseStatus(DocumentParseStatus.READY);
        document.setContent(parsed.text());
        document.setParseStatus(DocumentParseStatus.READY);
        if (!ingestionService.ingestIfClaimed(
                actor,
                job.getSpaceId(),
                document,
                version,
                job,
                parsed.text(),
                parsed.title(),
                List.of())) {
            throw new StaleIngestionClaimException();
        }
    }

    private void cancelSupersededJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        job.setJobStatus(IngestionJobStatus.CANCELLED);
        job.setStage(IngestionJobStage.SUPERSEDED);
        job.setErrorMessage(null);
        job.setHeartbeatTime(LocalDateTime.now());
        job.setFinishedTime(LocalDateTime.now());
        if (!jobRepository.cancelIngestionJob(tenantId, job)) {
            throw new StaleIngestionClaimException();
        }
    }

    private void update(KnowledgeIngestionJobBO job, IngestionJobStage stage, int progress) {
        job.setStage(stage);
        job.setProgress(progress);
        job.setHeartbeatTime(LocalDateTime.now());
        if (!jobRepository.updateClaimedIngestionJob(jobTenant(job), job)) {
            throw new StaleIngestionClaimException();
        }
    }

    private void fail(TenantId tenantId, KnowledgeIngestionJobBO job, Exception exception) {
        log.error(
                "Knowledge ingestion failed, tenantId={}, spaceId={}, documentId={},"
                        + " versionId={}, jobId={}, attempts={}/{}, stage={}",
                tenantId.value(),
                job.getSpaceId(),
                job.getDocumentId(),
                job.getVersionId(),
                job.getId(),
                job.getAttempts(),
                job.getMaxAttempts(),
                job.getStage(),
                exception);
        IngestionJobStage failedStage = job.getStage();
        // H2 MVStore 损坏（Map entry table.*）重试只会反复撞坏页并扩大损坏面：
        // 直接置失败终态并给出可定位信息，等待恢复/重建数据库后人工重试。
        boolean storageCorrupted = isStorageCorruption(exception);
        if (storageCorrupted) {
            log.error(
                    "检测到嵌入式数据库存储损坏，任务不再自动重试: tenantId={}, jobId={}, stage={}",
                    tenantId.value(),
                    job.getId(),
                    failedStage);
        }
        boolean retry = !storageCorrupted && job.getAttempts() < job.getMaxAttempts();
        job.setJobStatus(retry ? IngestionJobStatus.PENDING : IngestionJobStatus.FAILED);
        job.setStage(retry ? IngestionJobStage.RETRY_WAIT : IngestionJobStage.FAILED);
        job.setErrorMessage(
                JobFailureMessage.format(
                        storageCorrupted
                                ? "数据库存储损坏，文档处理已停止自动重试，请恢复或重建数据库后重新导入"
                                : "文档处理失败，请稍后重试",
                        failedStage,
                        exception));
        job.setHeartbeatTime(LocalDateTime.now());
        if (!retry) job.setFinishedTime(LocalDateTime.now());
        jobRepository.failClaimedIngestion(
                tenantId,
                job,
                retry ? DocumentParseStatus.PENDING : DocumentParseStatus.FAILED);
    }
    /** 沿 cause 链识别 H2 MVStore 损坏异常（按类名匹配，避免对 H2 的编译期依赖）。 */
    static boolean isStorageCorruption(Throwable exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current.getClass().getName().endsWith("MVStoreException")) return true;
            String message = current.getMessage();
            if (message != null && message.contains("Map entry table.")) return true;
        }
        return false;
    }

    /** 标识导入任务的领取权已失效，阻止旧工作线程继续发布索引结果。 */

    private static final class StaleIngestionClaimException
            extends ControlFlowSignalException {
        private static final long serialVersionUID = 1L;

        private StaleIngestionClaimException() {
            super("INGESTION_CLAIM_STALE", "Ingestion claim is no longer current");
        }
    }

    private TenantId jobTenant(KnowledgeIngestionJobBO job) {
        if (job == null || job.getTenantId() == null || job.getTenantId() <= 0) {
            throw new IllegalStateException("ingestion job has no valid tenantId");
        }
        return new TenantId(job.getTenantId());
    }

    @PreDestroy
    void shutdown() {
        if (pollingTask != null) pollingTask.cancel(false);
    }
}

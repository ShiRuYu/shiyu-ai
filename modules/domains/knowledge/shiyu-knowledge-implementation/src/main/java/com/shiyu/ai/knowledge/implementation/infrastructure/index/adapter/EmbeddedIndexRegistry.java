package com.shiyu.ai.knowledge.implementation.infrastructure.index.adapter;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.knowledge.implementation.domain.DocumentLifecycleStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.port.provider.EmbeddingProvider;
import com.shiyu.ai.knowledge.implementation.domain.port.provider.RerankProvider;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIndexRebuildRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.FullTextIndex.FullTextHit;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.VectorIndex.VectorHit;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService.HybridHit;

import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 嵌入式索引注册表：负责索引重建生命周期（租约领取/心跳/激活/释放、重建互斥锁与
 * staging 文件锁），检索与融合委托给 {@link HybridSearchEngine}，两者共享同一
 * {@link EmbeddedIndexStorage}。
 */
@Slf4j
@Service
@SuppressWarnings("deprecation")
public class EmbeddedIndexRegistry implements KnowledgeIndexService {

    private final KnowledgeSpaceRepository spaceRepository;
    private final KnowledgeIndexRebuildRepository indexRebuildRepository;
    private final KnowledgeDocumentRepository documentRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final EmbeddedIndexStorage storage;
    private final HybridSearchEngine searchEngine;
    private final ConcurrentMap<RebuildKey, RebuildLock> rebuildLocks = new ConcurrentHashMap<>();
    private final ScheduledExecutorService synchronousLeaseScheduler =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "knowledge-index-lease-heartbeat");
                thread.setDaemon(true);
                return thread;
            });

    /**
     * 构造嵌入式索引注册表：持有重建生命周期状态，并组装检索融合引擎。
     *
     * @param spaceRepository 知识空间仓储端口
     * @param indexRebuildRepository 索引重建租约仓储端口
     * @param documentRepository 知识文档仓储端口
     * @param chunkRepository 知识块仓储端口
     * @param embeddingProvider 嵌入向量提供者
     * @param rerankProvider 重排提供者
     * @param vectorStoreProvider 向量存储提供者
     * @param dataDir 索引数据目录
     * @param idleMinutes 索引句柄空闲回收分钟数
     * @param rrfK RRF 融合常数
     * @param rollbackVersions 保留的回滚版本数
     */
    public EmbeddedIndexRegistry(
            KnowledgeSpaceRepository spaceRepository,
            KnowledgeIndexRebuildRepository indexRebuildRepository,
            KnowledgeDocumentRepository documentRepository,
            KnowledgeChunkRepository chunkRepository,
            EmbeddingProvider embeddingProvider,
            RerankProvider rerankProvider,
            VectorStoreProvider vectorStoreProvider,
            @Value("${shiyu.knowledge.data-dir:${app.home}/data}") String dataDir,
            @Value("${shiyu.knowledge.index.idle-minutes:15}") long idleMinutes,
            @Value("${shiyu.knowledge.index.rrf-k:60}") int rrfK,
            @Value("${shiyu.knowledge.index.rollback-versions:1}") int rollbackVersions) {
        this.spaceRepository = spaceRepository;
        this.indexRebuildRepository = indexRebuildRepository;
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.storage =
                new EmbeddedIndexStorage(
                        vectorStoreProvider, dataDir, idleMinutes, rollbackVersions);
        this.searchEngine =
                new HybridSearchEngine(
                        spaceRepository,
                        chunkRepository,
                        embeddingProvider,
                        rerankProvider,
                        storage,
                        rrfK);
    }

    /**
     * 领取并续期知识空间的重建租约，构建并发布新索引后释放租约。
     *
     * @param tenant 需要重建索引的租户
     * @param spaceId 需要重建索引的知识空间标识
     * @return 成功发布的索引版本
     * @throws ServiceException 重建租约已被其他任务占用时抛出
     */
    @Override
    public long rebuild(TenantId tenant, Long spaceId) {
        Long fencingVersion =
                TenantScope.withTenant(
                        tenant, () -> indexRebuildRepository.claimIndexRebuildLease(tenant, spaceId));
        if (fencingVersion == null) throw new ServiceException("知识空间索引正在重建，请稍后重试");
        boolean succeeded = false;
        AtomicBoolean leaseCurrent = new AtomicBoolean(true);
        ScheduledFuture<?> heartbeat =
                synchronousLeaseScheduler.scheduleWithFixedDelay(
                        () -> {
                            try {
                                boolean renewed = TenantScope.withTenant(
                                        tenant,
                                        () -> indexRebuildRepository.heartbeatIndexRebuildLease(
                                                tenant, spaceId, fencingVersion, LocalDateTime.now()));
                                if (!renewed) {
                                    leaseCurrent.set(false);
                                    log.warn(
                                            "Synchronous knowledge index rebuild lease was lost:"
                                                    + " tenantId={}, spaceId={}, fencingVersion={}",
                                            tenant.value(),
                                            spaceId,
                                            fencingVersion);
                                }
                            } catch (RuntimeException heartbeatFailure) {
                                leaseCurrent.set(false);
                                log.warn(
                                        "Unable to refresh synchronous knowledge index rebuild"
                                                + " lease: tenantId={}, spaceId={},"
                                                + " fencingVersion={}",
                                        tenant.value(),
                                        spaceId,
                                        fencingVersion,
                                        heartbeatFailure);
                            }
                        },
                        30,
                        30,
                        TimeUnit.SECONDS);
        try {
            long version = TenantScope.withTenant(
                    tenant,
                    () ->
                            rebuild(
                                    tenant,
                                    spaceId,
                                    fencingVersion,
                                    null,
                                    null,
                                    leaseCurrent::get));
            succeeded = true;
            return version;
        } finally {
            heartbeat.cancel(false);
            boolean rebuildSucceeded = succeeded;
            TenantScope.withTenant(
                    tenant,
                    () ->
                            indexRebuildRepository.releaseIndexRebuildLease(
                                    tenant, spaceId, fencingVersion, rebuildSucceeded));
        }
    }

    @Override
    public long rebuild(TenantId tenant, Long spaceId, long fencingVersion) {
        return rebuild(tenant, spaceId, fencingVersion, null, null);
    }

    @Override
    public long rebuild(
            TenantId tenant,
            Long spaceId,
            long fencingVersion,
            Long jobId,
            Long jobLockVersion) {
        return rebuild(tenant, spaceId, fencingVersion, jobId, jobLockVersion, () -> true);
    }

    @Override
    public long rebuild(
            TenantId tenant,
            Long spaceId,
            long fencingVersion,
            Long jobId,
            Long jobLockVersion,
            java.util.function.BooleanSupplier leaseIsCurrent) {
        long tenantId = requireTenant(tenant);
        RebuildKey key = new RebuildKey(tenantId, spaceId);
        RebuildLock lock = retainLock(key);
        lock.lock.lock();
        Path stagingLockPath = storage.stagingLockPath(tenantId, spaceId, fencingVersion);
        try {
            return withStagingFileLock(
                    stagingLockPath,
                    () ->
                            rebuildLocked(
                                    tenant,
                                    spaceId,
                                    tenantId,
                                    fencingVersion,
                                    jobId,
                                    jobLockVersion,
                                    leaseIsCurrent));
        } finally {
            lock.lock.unlock();
            releaseLock(key, lock);
        }
    }

    private <T> T withStagingFileLock(
            Path lockPath, java.util.function.Supplier<T> action) {
        try {
            Files.createDirectories(lockPath.getParent());
            try (FileChannel channel =
                    FileChannel.open(
                            lockPath,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.WRITE)) {
                var fileLock = channel.lock();
                try {
                    return action.get();
                } finally {
                    fileLock.release();
                }
            }
        } catch (java.io.IOException exception) {
            throw new ServiceException("无法获取知识索引 staging 锁: " + lockPath.getFileName(), exception);
        }
    }

    private void ensureLeaseCurrent(java.util.function.BooleanSupplier leaseIsCurrent) {
        if (!leaseIsCurrent.getAsBoolean()) {
            throw new ServiceException("索引重建租约已失效，停止构建");
        }
    }

    private long rebuildLocked(
            TenantId tenant,
            Long spaceId,
            long tenantId,
            long fencingVersion,
            Long jobId,
            Long jobLockVersion,
            java.util.function.BooleanSupplier leaseIsCurrent) {
        ensureLeaseCurrent(leaseIsCurrent);
        KnowledgeSpaceBO space = spaceRepository.findSpaceByTenant(tenant, spaceId);
        if (space == null) throw new ServiceException("知识空间不存在: " + spaceId);
        if (!Long.valueOf(tenantId).equals(space.getTenantId()))
            throw new ServiceException("租户与知识空间不匹配");
        long previousVersion =
                space.getActiveIndexVersion() == null ? 0 : space.getActiveIndexVersion();
        long version = fencingVersion;
        Path versionPath = storage.stagingPath(tenantId, spaceId, fencingVersion);
        Path activePath = storage.path(tenantId, spaceId, version);
        boolean movedToActivePath = false;
        boolean activated = false;
        try {
            if (Files.exists(versionPath)) {
                throw new ServiceException("索引版本路径已存在，拒绝覆盖: " + version);
            }
            ensureLeaseCurrent(leaseIsCurrent);
            Files.createDirectories(versionPath);
            storage.cleanupAbandonedStaging(
                    tenantId, spaceId, fencingVersion, leaseIsCurrent);
            List<KnowledgeDocumentBO> published =
                    documentRepository.findBySpace(tenant, spaceId).stream()
                            .filter(
                                document ->
                                        document.getLifecycleStatus()
                                                == DocumentLifecycleStatus.PUBLISHED)
                            .toList();
            Map<Long, KnowledgeDocumentBO> documents =
                    published.stream()
                            .collect(
                                    Collectors.toMap(
                                            KnowledgeDocumentBO::getId, Function.identity()));
            List<KnowledgeChunkBO> chunks =
                    chunkRepository.findBySpace(tenant, spaceId).stream()
                            .filter(
                                    chunk -> {
                                        KnowledgeDocumentBO document =
                                                documents.get(chunk.getDocumentId());
                                        return document != null
                                                && (document.getCurrentVersionId() == null
                                                        ? chunk.getVersionId() == null
                                                        : document.getCurrentVersionId().equals(chunk.getVersionId()));
                                    })
                            .toList();
            ensureLeaseCurrent(leaseIsCurrent);
            storage.buildLucene(
                    versionPath.resolve("lucene"), chunks, documents, leaseIsCurrent);
            ensureLeaseCurrent(leaseIsCurrent);
            storage.buildVector(
                    versionPath.resolve("vector"),
                    tenantId,
                    spaceId,
                    version,
                    chunks,
                    fencingVersion,
                    leaseIsCurrent);
            ensureLeaseCurrent(leaseIsCurrent);
            Files.createDirectories(activePath.getParent());
            if (Files.exists(activePath)) {
                throw new ServiceException("索引版本路径已存在，拒绝覆盖: " + version);
            }
            ensureLeaseCurrent(leaseIsCurrent);
            try {
                Files.move(versionPath, activePath, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                // 文件系统不支持原子移动时退化为普通移动，留 debug 便于排查跨设备部署。
                log.debug(
                        "Atomic move unsupported, falling back to plain move: tenantId={},"
                                + " spaceId={}, version={}",
                        tenantId,
                        spaceId,
                        version);
                Files.move(versionPath, activePath);
            }
            movedToActivePath = true;
            boolean activatedByCurrentOwner =
                    jobId == null
                            ? indexRebuildRepository.activateIndexRebuild(
                                    tenant, spaceId, fencingVersion, previousVersion, version)
                            : indexRebuildRepository.activateIndexRebuild(
                                    tenant,
                                    spaceId,
                                    fencingVersion,
                                    previousVersion,
                                    version,
                                    jobId,
                                    jobLockVersion);
            if (!activatedByCurrentOwner) {
                throw new ServiceException("索引重建租约已失效，拒绝激活旧构建结果");
            }
            activated = true;
            space.setActiveIndexVersion(version);
            storage.invalidate(new IndexKey(tenantId, spaceId, version));
            try {
                cleanupOldVersions(tenantId, spaceId, version);
            } catch (Exception cleanupFailure) {
                log.warn(
                        "新嵌入式索引已激活，但旧版本清理失败: tenantId={}, spaceId={},"
                                + " version={}",
                        tenantId,
                        spaceId,
                        version,
                        cleanupFailure);
            }
            log.info(
                    "Activated embedded index tenantId={}, spaceId={}, version={}, chunks={}",
                    tenantId,
                    spaceId,
                    version,
                    chunks.size());
            return version;
        } catch (Exception exception) {
            if (!activated) {
                Path failedPath = movedToActivePath ? activePath : versionPath;
                if (storage.dropVectorStore(
                        tenantId, spaceId, version, failedPath.resolve("vector"))) {
                    storage.deleteTree(failedPath);
                }
            }
            log.error(
                    "构建嵌入式索引失败: tenantId={}, spaceId={}, version={}, jobId={}",
                    tenantId,
                    spaceId,
                    version,
                    jobId,
                    exception);
            throw new ServiceException("构建嵌入式索引失败", exception);
        }
    }

    @Override
    public List<FullTextHit> search(
            TenantId tenantId, Long spaceId, Long version, String queryText, int topK) {
        return searchEngine.search(tenantId, spaceId, version, queryText, topK);
    }

    @Override
    public List<VectorHit> search(
            TenantId tenantId, Long spaceId, Long version, float[] queryVector, int topK) {
        return searchEngine.search(tenantId, spaceId, version, queryVector, topK);
    }

    @Override
    public List<HybridHit> hybridSearch(
            TenantId tenantId,
            Long spaceId,
            String query,
            RetrievalMode mode,
            int topK,
            double threshold,
            boolean rerank) {
        return searchEngine.hybridSearch(tenantId, spaceId, query, mode, topK, threshold, rerank);
    }

    @Override
    public List<HybridHit> hybridSearch(
            ActorContext actor,
            Long spaceId,
            String query,
            RetrievalMode mode,
            int topK,
            double threshold,
            boolean rerank) {
        return searchEngine.hybridSearch(actor, spaceId, query, mode, topK, threshold, rerank);
    }

    private long requireTenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        return tenantId.value();
    }

    private RebuildLock retainLock(RebuildKey key) {
        return rebuildLocks.compute(
                key,
                (ignored, existing) -> {
                    RebuildLock lock = existing == null ? new RebuildLock() : existing;
                    lock.references++;
                    return lock;
                });
    }

    private void releaseLock(RebuildKey key, RebuildLock lock) {
        rebuildLocks.computeIfPresent(
                key,
                (ignored, current) -> {
                    if (current != lock) return current;
                    current.references--;
                    return current.references == 0 ? null : current;
                });
    }

    private float[] fromBytes(byte[] bytes) {
        return storage.fromBytes(bytes);
    }

    private Long parseVersion(String value) {
        return storage.parseVersion(value);
    }

    private String resolveAppHome(String value) {
        return storage.resolveAppHome(value);
    }

    protected void cleanupOldVersions(Long tenantId, Long spaceId, long version) {
        storage.cleanupOldVersions(tenantId, spaceId, version);
    }

    private void closeQuietly(AutoCloseable resource) {
        storage.closeQuietly(resource);
    }

    /**
     * {@code closeAll} 释放或移除当前操作涉及的资源。
     */
    @PreDestroy
    public void closeAll() {
        synchronousLeaseScheduler.shutdownNow();
        storage.closeAll();
    }

    /**
     * 嵌入式索引句柄的定位键：租户 + 空间 + 索引版本三元组，
     * 同一空间的新旧版本索引靠 version 区分，重建切换时原子换键。
     *
     * @param tenantId 索引所属租户标识
     * @param spaceId 知识空间标识
     * @param version 索引版本号
     */
    record IndexKey(Long tenantId, Long spaceId, Long version) {}
    /** 以租户和知识空间标识同一索引的重建互斥范围。 */

    private record RebuildKey(Long tenantId, Long spaceId) {}
    /** 保存索引重建互斥锁及引用数，避免并发重建与锁清理相互干扰。 */

    private static final class RebuildLock {
        private final ReentrantLock lock = new ReentrantLock();
        private int references;
    }


}

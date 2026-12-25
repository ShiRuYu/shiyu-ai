package com.shiyu.ai.common.storage.file.service;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.HashUtils;
import com.shiyu.ai.common.foundation.utils.Ids;
import com.shiyu.ai.common.storage.api.ContentSecurityScanner;
import com.shiyu.ai.common.storage.api.ObjectStorage;
import com.shiyu.ai.common.storage.api.StorageMetadataStore;
import com.shiyu.ai.common.storage.config.StorageProperties;
import com.shiyu.ai.common.storage.file.port.ResumableUploadHandler;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 断点续传分片上传服务：5MB 分片落本地 .chunks/{sessionId}/part-{index}（仅 local 后端），
 * 会话 24 小时过期；持久化模式会话/分片进度以 DB 为准（title 存本地附属文件），
 * 非持久化以本地 metadata.properties 为准。合并后校验大小与 SHA-256、过安全扫描、
 * 写入对象存储并交业务 handler 登记。
 *
 * <p>会话状态机：UPLOADING → COMPLETING → COMPLETED / FAILED，UPLOADING → CANCELLED / EXPIRED。
 * 只有 UPLOADING 且未过期的会话可写分片与 complete；终态（COMPLETED/FAILED/CANCELLED/EXPIRED）
 * 不可再写、不可二次 complete 覆盖。同一会话的写分片/complete/cancel 以条带锁串行化，
 * 持久化模式 complete 另以 DB CAS（UPLOADING→COMPLETING）防多实例并发抢占。
 *
 * <p>不靠组件扫描装配，由 FileStorageConfiguration 显式注册；业务 handler 缺席时
 * 上传操作明确报错，过期清理仍可运行。定时清理入口在 StorageCleanupService。
 */
@Slf4j
@RequiredArgsConstructor
public class ResumableUploadService {

    /** 分片大小 5MB，客户端按此切分。 */
    public static final int CHUNK_SIZE = 5 * 1024 * 1024;
    /** 单文件上限 200MB。 */
    private static final long MAX_FILE_SIZE = 200L * 1024 * 1024;
    /** 会话 id 合法字符集（字母/数字/连字符，16-64 位），防路径穿越。 */
    private static final String ID_PATTERN = "[A-Za-z0-9-]{16,64}";
    /** 会话有效期 24 小时。 */
    private static final Duration SESSION_TTL = Duration.ofHours(24);
    /** 终态集合：进入后不可再写分片、不可 complete、不可被覆盖。 */
    private static final Set<String> TERMINAL_STATUSES =
            Set.of("COMPLETED", "FAILED", "CANCELLED", "EXPIRED");

    private static final String STATUS_UPLOADING = "UPLOADING";
    private static final String STATUS_COMPLETING = "COMPLETING";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String STATUS_EXPIRED = "EXPIRED";

    /** 存储配置，取本地路径定位 .chunks 目录并判断是否 local 后端。 */
    private final StorageProperties storageProperties;
    /** 合并后文件写入的对象存储。 */
    private final ObjectStorage objectStorage;
    /** 合并后整文件安全扫描。 */
    private final ContentSecurityScanner securityScanner;
    /** 业务接入：鉴权、命名空间、合并后登记；无业务模块时可为 null，上传操作届时明确报错。 */
    private final ResumableUploadHandler uploadHandler;
    /** 会话/分片元数据仓储；Noop 时走本地 properties。 */
    private final StorageMetadataStore metadataStore;

    /**
     * 会话条带锁：同一 sessionId 恒落同一把锁，串行化写分片/complete/cancel，
     * 防并发写同一分片文件、并发 complete 重复登记；不同会话偶有同条带只多等片刻。
     */
    private final ReentrantLock[] sessionLocks = createSessionLocks();

    private static ReentrantLock[] createSessionLocks() {
        ReentrantLock[] locks = new ReentrantLock[64];
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new ReentrantLock();
        }
        return locks;
    }

    private ReentrantLock lockFor(String id) {
        return sessionLocks[Math.floorMod(id.hashCode(), sessionLocks.length)];
    }

    /**
     * 创建上传会话：校验文件名与大小（1B-200MB）、业务鉴权，生成 UUID 会话 id 与分片目录，
     * 会话 24 小时过期；持久化模式写 DB 会话行+title 附属文件（附属写失败回滚会话行），
     * 否则写本地 metadata.properties。spaceId 可为 null（未归入空间）。
     * 任一步失败都清掉已建分片目录，不留孤儿。
     *
     * @param actor 上传者
     * @param spaceId 目标空间 id，可为 null
     * @param request 文件名/类型/大小/期望 SHA-256/标题
     * @return 会话信息（已传分片为空）
     */
    public UploadSession begin(
            ResumableUploadHandler.UploadActor actor, Long spaceId, BeginRequest request) {
        if (request == null || request.fileName() == null || request.fileName().isBlank()) {
            throw new ServiceException("文件名不能为空");
        }
        if (request.size() <= 0 || request.size() > MAX_FILE_SIZE) {
            throw new ServiceException("文件大小必须在 1 字节至 200 MB 之间");
        }
        requireActor(actor);
        ResumableUploadHandler handler = requireHandler();
        TenantId tenantId = actor.tenantId();
        handler.authorize(actor, spaceId);
        String namespace = handler.namespace(tenantId, spaceId);
        if (namespace == null || namespace.isBlank()) {
            throw new ServiceException("上传命名空间不能为空");
        }
        // 会话状态单一事实源：持久化模式以 DB 为准（本地文件只存 DB 无此列的 title），
        // 非持久化模式以本地 metadata.properties 为准；两处不再重叠保存同一字段。
        Instant expiresAt = Instant.now().plus(SESSION_TTL);
        SessionState state =
                new SessionState(
                        tenantId.value(),
                        spaceId,
                        namespace,
                        safeFileName(request.fileName()),
                        request.contentType() == null
                                ? "application/octet-stream"
                                : request.contentType(),
                        request.size(),
                        totalChunks(request.size()),
                        request.checksum() == null
                                ? ""
                                : request.checksum().trim().toLowerCase(),
                        request.title() == null ? "" : request.title().trim(),
                        STATUS_UPLOADING,
                        expiresAt);
        String id = Ids.hyphenated();
        try {
            Files.createDirectories(directory(id));
            if (metadataStore.persistent()) {
                metadataStore.createUploadSession(
                        new StorageMetadataStore.CreateUploadSession(
                                id,
                                state.tenantId(),
                                state.spaceId(),
                                state.namespace(),
                                state.fileName(),
                                state.contentType(),
                                state.size(),
                                state.checksum(),
                                state.totalChunks(),
                                directory(id).toString(),
                                expiresAt));
                try {
                    writeTitleSidecar(id, state.title());
                } catch (IOException sidecarFailure) {
                    // title 附属文件写失败则回滚会话行，避免留下无标题的半成品会话
                    try {
                        metadataStore.deleteUploadSession(id);
                    } catch (RuntimeException rollbackFailure) {
                        // 回滚失败时会话行由过期清理兜底删除
                        log.warn("回滚上传会话行失败，等待过期清理: sessionId={}", id, rollbackFailure);
                    }
                    throw sidecarFailure;
                }
            } else {
                Properties properties = new Properties();
                properties.setProperty("tenantId", Long.toString(state.tenantId()));
                // spaceId 可为 null：存空串，读取时空串还原为 null，不能 toString() 直接 NPE
                properties.setProperty(
                        "spaceId", state.spaceId() == null ? "" : state.spaceId().toString());
                properties.setProperty("namespace", state.namespace());
                properties.setProperty("fileName", state.fileName());
                properties.setProperty("contentType", state.contentType());
                properties.setProperty("size", Long.toString(state.size()));
                properties.setProperty("totalChunks", Integer.toString(state.totalChunks()));
                properties.setProperty("checksum", state.checksum());
                properties.setProperty("title", state.title());
                properties.setProperty("status", STATUS_UPLOADING);
                properties.setProperty("expiresAt", expiresAt.toString());
                try (OutputStream output =
                        Files.newOutputStream(metadata(id), StandardOpenOption.CREATE_NEW)) {
                    properties.store(output, "storage resumable upload");
                }
            }
            return session(id, state, List.of());
        } catch (IOException exception) {
            cleanupQuietly(id);
            throw new ServiceException("创建上传会话失败", exception);
        } catch (RuntimeException exception) {
            cleanupQuietly(id);
            throw exception;
        }
    }

    /**
     * 查会话进度：校验租户归属与空间授权，返回已传分片序号供续传跳过。
     * 已过期且未终态的会话报已过期；终态会话仍可查（状态以进度形式返回）。
     *
     * @param actor 上传者
     * @param id 会话 id
     * @return 会话信息含已传分片
     */
    public UploadSession status(ResumableUploadHandler.UploadActor actor, String id) {
        SessionState state = loadSession(actor, id);
        requireHandler().authorize(actor, state.spaceId());
        if (!TERMINAL_STATUSES.contains(state.status()) && isExpired(state)) {
            markStatus(id, STATUS_EXPIRED, "上传会话已过期");
            throw new ServiceException("上传会话已过期");
        }
        return session(id, state, uploadedChunks(id, state));
    }

    /**
     * 保存一个分片：仅 UPLOADING 且未过期会话可写；校验空间授权、序号/总数与分片
     * 精确长度（非末片须满 5MB、末片为剩余字节），先写临时文件再原子移动到
     * part-{index}（同序号覆盖，支持重传，崩溃不留半片），持久化模式同步记录分片校验和。
     * 同一会话并发写由条带锁串行化。
     *
     * @param actor 上传者
     * @param id 会话 id
     * @param index 分片序号（0 起）
     * @param totalChunks 客户端声明总分片数，须与会话一致
     * @param bytes 分片字节
     * @return 更新后的会话进度
     */
    public UploadSession writeChunk(
            ResumableUploadHandler.UploadActor actor,
            String id,
            int index,
            int totalChunks,
            byte[] bytes) {
        requireValidId(id);
        ReentrantLock lock = lockFor(id);
        lock.lock();
        try {
            SessionState state = loadSession(actor, id);
            requireHandler().authorize(actor, state.spaceId());
            requireUploading(id, state);
            int expectedTotal = state.totalChunks();
            if (totalChunks != expectedTotal || index < 0 || index >= expectedTotal) {
                throw new ServiceException("分片序号或总数不正确");
            }
            long expectedLength =
                    index == expectedTotal - 1
                            ? state.size() - (long) index * CHUNK_SIZE
                            : CHUNK_SIZE;
            if (bytes == null || bytes.length != expectedLength) {
                throw new ServiceException("分片大小不正确，应为 " + expectedLength + " 字节");
            }
            try {
                writePartAtomically(id, index, bytes);
                if (metadataStore.persistent()) {
                    metadataStore.markChunkUploaded(id, index, bytes.length, sha256(bytes));
                }
                return session(id, state, uploadedChunks(id, state));
            } catch (IllegalStateException stateFailure) {
                // DB 侧状态已非 UPLOADING（多实例下被 complete/cancel 抢先）
                throw new ServiceException("上传会话已结束，不能继续写入分片", stateFailure);
            } catch (IOException exception) {
                throw new ServiceException("保存分片失败", exception);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * 合并完成上传：仅 UPLOADING 且未过期会话可 complete（终态二次 complete 直接拒绝，
     * 不覆盖 FAILED/COMPLETED）；分片齐全后按序合并，校验总大小、期望 SHA-256（如有）
     * 与安全扫描，写入对象存储后交 handler 登记。登记判重则删刚写入对象；
     * 登记失败删对象并置 FAILED；登记成功后置 COMPLETED/清分片只是收尾，
     * 收尾失败只记日志、绝不回删已登记对象。缺分片不置 FAILED，会话保持 UPLOADING 可续传。
     *
     * @param actor 上传者
     * @param id 会话 id
     * @return 业务登记结果
     */
    public ResumableUploadHandler.RegistrationResult complete(
            ResumableUploadHandler.UploadActor actor, String id) {
        requireValidId(id);
        ReentrantLock lock = lockFor(id);
        lock.lock();
        try {
            return completeLocked(actor, id);
        } finally {
            lock.unlock();
        }
    }

    private ResumableUploadHandler.RegistrationResult completeLocked(
            ResumableUploadHandler.UploadActor actor, String id) {
        SessionState state = loadSession(actor, id);
        ResumableUploadHandler handler = requireHandler();
        handler.authorize(actor, state.spaceId());
        requireUploading(id, state);
        // 抢占 COMPLETING：持久化模式走 DB CAS 防多实例并发 complete；
        // 非持久化模式进程内条带锁已互斥，只落本地状态。
        if (metadataStore.persistent()) {
            boolean claimed =
                    metadataStore.transitionUploadSessionStatus(
                            id, STATUS_UPLOADING, STATUS_COMPLETING, null);
            if (!claimed) {
                throw new ServiceException("上传会话状态已变更，不能重复完成");
            }
        } else {
            markStatus(id, STATUS_COMPLETING, null);
        }

        int totalChunks = state.totalChunks();
        ObjectStorage.StoredObject stored = null;
        boolean registered = false;
        Path merged = null;
        try {
            for (int index = 0; index < totalChunks; index++) {
                if (!Files.isRegularFile(part(id, index))) {
                    // 缺分片是可续传状态：退回 UPLOADING，不置 FAILED
                    markStatus(id, STATUS_UPLOADING, null);
                    throw new MissingChunkException(index);
                }
            }
            merged = directory(id).resolve("merged");
            // 流式合并：分片逐个拷贝的同时算 SHA-256 并计字节，整文件（上限 200MB）
            // 不再 readAllBytes 进内存；扫描与落盘再各开一次 merged 文件流。
            MessageDigest digest = HashUtils.newSha256Digest();
            long mergedSize = 0;
            try (OutputStream output =
                    new DigestOutputStream(
                            new BufferedOutputStream(
                                    Files.newOutputStream(
                                            merged,
                                            StandardOpenOption.CREATE,
                                            StandardOpenOption.TRUNCATE_EXISTING)),
                            digest)) {
                for (int index = 0; index < totalChunks; index++) {
                    mergedSize += Files.copy(part(id, index), output);
                }
            }
            if (mergedSize != state.size()) {
                throw new ServiceException("合并后的文件大小不匹配");
            }
            String checksum = HexFormat.of().formatHex(digest.digest());
            if (!state.checksum().isBlank() && !state.checksum().equalsIgnoreCase(checksum)) {
                throw new ServiceException("文件校验值不匹配，请重新上传");
            }
            try (InputStream input = Files.newInputStream(merged)) {
                securityScanner.validate(state.fileName(), state.contentType(), input, mergedSize);
            }
            try (InputStream input = Files.newInputStream(merged)) {
                stored =
                        objectStorage.put(
                                state.namespace(),
                                state.fileName(),
                                state.contentType(),
                                mergedSize,
                                input);
            }
            ResumableUploadHandler.RegistrationResult result;
            try {
                result =
                        handler.register(
                                actor,
                                new ResumableUploadHandler.UploadRegistration(
                                        new TenantId(state.tenantId()),
                                        state.spaceId(),
                                        state.title().isBlank() ? state.fileName() : state.title(),
                                        state.fileName(),
                                        stored.objectKey(),
                                        stored.provider(),
                                        stored.contentType(),
                                        stored.size(),
                                        checksum));
            } catch (RuntimeException registrationFailure) {
                // 登记未成功：删刚写入对象防孤儿，会话置 FAILED 后原样抛出
                markStatus(id, STATUS_FAILED, "上传文件失败");
                deleteQuietly(stored);
                throw registrationFailure;
            }
            registered = true;
            if (result.duplicate()) {
                // 内容已存在、未重复建档：删本次刚写入的重复对象，删失败由定时清理回收
                deleteQuietly(stored);
            }
            // 登记已成功：以下收尾失败只记日志，绝不回删已登记对象、绝不把会话改回 FAILED
            markStatus(id, STATUS_COMPLETED, null);
            cleanupQuietly(id);
            return result;
        } catch (MissingChunkException missing) {
            throw new ServiceException("分片未全部上传，缺少第 " + missing.index + " 片");
        } catch (ServiceException exception) {
            if (!registered) {
                markStatus(id, STATUS_FAILED, exception.getMessage());
                deleteQuietly(stored);
            }
            throw exception;
        } catch (IOException exception) {
            if (!registered) {
                markStatus(id, STATUS_FAILED, "合并上传文件失败");
                deleteQuietly(stored);
            }
            throw new ServiceException("合并上传文件失败", exception);
        } finally {
            if (!registered && merged != null) {
                // 失败后 merged 只是冗余副本，删掉省空间；分片保留至保留期清理
                try {
                    Files.deleteIfExists(merged);
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 取消上传：校验空间授权后置 CANCELLED 并删除分片目录。
     * 已 COMPLETED 的会话不可取消；已 CANCELLED 重复取消幂等成功。
     *
     * @param actor 上传者
     * @param id 会话 id
     */
    public void cancel(ResumableUploadHandler.UploadActor actor, String id) {
        requireValidId(id);
        ReentrantLock lock = lockFor(id);
        lock.lock();
        try {
            SessionState state = loadSession(actor, id);
            requireHandler().authorize(actor, state.spaceId());
            if (STATUS_COMPLETED.equals(state.status())) {
                throw new ServiceException("上传已完成，不能取消");
            }
            if (!STATUS_CANCELLED.equals(state.status())) {
                markStatus(id, STATUS_CANCELLED, null);
            }
            try {
                cleanup(id);
            } catch (IOException exception) {
                throw new ServiceException("取消上传失败", exception);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * 手动清理：立即删除已过期会话与本地孤儿分片目录（孤儿保留期 7 天）。
     * 定时清理请走 StorageCleanupService（保留期可配）。
     */
    public void cleanupExpiredSessions() {
        cleanupExpiredSessions(Instant.now(), Duration.ofDays(7));
    }

    /**
     * 清理失败/过期续传会话与孤儿分片目录，返回删除的会话/目录数。
     * DB 侧删 expiresAt 早于 expiredBefore 的会话与终态更新早于 expiredBefore 的会话
     * （逐个切租户删临时目录与会话行，单个失败记日志继续）；local 后端再扫 .chunks：
     * expiresAt 早于 expiredBefore、终态且元数据修改超过 orphanRetention、
     * 无 expiresAt 的附属目录修改超过 orphanRetention、无 metadata 的孤儿分片目录
     * 修改超过 orphanRetention 的才删。未过期/未超保留期的一律不碰。
     *
     * @param expiredBefore 过期/终态判定上限（不含），定时清理传 now-保留期
     * @param orphanRetention 本地孤儿目录保留期
     * @return 删除的会话/目录数
     */
    public int cleanupExpiredSessions(Instant expiredBefore, Duration orphanRetention) {
        Instant now = Instant.now();
        int deleted = 0;
        Map<String, StorageMetadataStore.UploadSessionRecord> candidates = new LinkedHashMap<>();
        collectCandidates(candidates, () -> metadataStore.findExpiredUploadSessions(expiredBefore));
        collectCandidates(
                candidates, () -> metadataStore.findTerminalUploadSessions(expiredBefore));
        for (StorageMetadataStore.UploadSessionRecord record : candidates.values()) {
            try {
                TenantScope.withTenant(
                        new TenantId(record.tenantId()),
                        () -> {
                            deleteWithinChunkRoot(record.tempPath());
                            metadataStore.deleteUploadSession(record.sessionId());
                            return null;
                        });
                deleted++;
            } catch (RuntimeException failure) {
                log.warn(
                        "清理过期上传会话失败，下轮再试: sessionId={}", record.sessionId(), failure);
            }
        }
        if (!"local".equalsIgnoreCase(storageProperties.getType())) {
            return deleted;
        }
        try {
            Path chunkRoot = root();
            List<Path> directories;
            try (var stream = Files.list(chunkRoot)) {
                directories = stream.filter(Files::isDirectory).toList();
            }
            for (Path directory : directories) {
                if (isDeletableChunkDirectory(directory, expiredBefore, orphanRetention, now)) {
                    deleteDirectory(directory, chunkRoot);
                    if (!Files.exists(directory)) {
                        deleted++;
                    }
                }
            }
        } catch (IOException exception) {
            log.warn("扫描本地分片目录清理失败，下轮再试", exception);
        }
        return deleted;
    }

    private void collectCandidates(
            Map<String, StorageMetadataStore.UploadSessionRecord> candidates,
            java.util.function.Supplier<List<StorageMetadataStore.UploadSessionRecord>> query) {
        try {
            List<StorageMetadataStore.UploadSessionRecord> records = query.get();
            if (records != null) {
                records.forEach(record -> candidates.putIfAbsent(record.sessionId(), record));
            }
        } catch (RuntimeException failure) {
            log.warn("查询待清理上传会话失败，本轮跳过该类会话", failure);
        }
    }

    private boolean isDeletableChunkDirectory(
            Path directory, Instant expiredBefore, Duration orphanRetention, Instant now) {
        Path metadata = directory.resolve("metadata.properties");
        try {
            if (!Files.isRegularFile(metadata)) {
                // 无 metadata 的孤儿分片目录（建会话中途崩溃等）：目录长时间未动才删
                return Files.getLastModifiedTime(directory)
                        .toInstant()
                        .plus(orphanRetention)
                        .isBefore(now);
            }
            Properties properties = new Properties();
            try (InputStream input = Files.newInputStream(metadata)) {
                properties.load(input);
            }
            String expiresAt = properties.getProperty("expiresAt");
            if (expiresAt != null && !expiresAt.isBlank()) {
                if (Instant.parse(expiresAt).isBefore(expiredBefore)) {
                    return true;
                }
                // 终态会话（失败/取消等）按元数据修改时间+保留期删，不必等 expiresAt
                String status = properties.getProperty("status", "");
                return TERMINAL_STATUSES.contains(status)
                        && Files.getLastModifiedTime(metadata)
                                .toInstant()
                                .plus(orphanRetention)
                                .isBefore(now);
            }
            // 持久化模式的 title 附属文件无 expiresAt，会话行已删的孤儿目录按文件时间兜底
            return Files.getLastModifiedTime(metadata)
                    .toInstant()
                    .plus(orphanRetention)
                    .isBefore(now);
        } catch (Exception exception) {
            try {
                return Files.getLastModifiedTime(metadata)
                        .toInstant()
                        .plus(orphanRetention)
                        .isBefore(now);
            } catch (IOException ignored) {
                return false;
            }
        }
    }

    /**
     * 上传会话状态的内存视图，字段只来自单一事实源：持久化模式来自 DB 会话行
     * （title 例外，DB 无此列，存本地附属文件），非持久化模式来自本地 metadata.properties。
     */
    private record SessionState(
            long tenantId,
            Long spaceId,
            String namespace,
            String fileName,
            String contentType,
            long size,
            int totalChunks,
            String checksum,
            String title,
            String status,
            Instant expiresAt) {}

    /** 缺分片信号：与一般失败区分，缺分片时会话退回 UPLOADING 可续传。 */
    private static final class MissingChunkException extends RuntimeException {
        private final int index;

        private MissingChunkException(int index) {
            this.index = index;
        }
    }

    private UploadSession session(String id, SessionState state, List<Integer> uploaded) {
        return new UploadSession(
                id,
                state.spaceId(),
                state.fileName(),
                state.size(),
                state.totalChunks(),
                uploaded,
                CHUNK_SIZE);
    }

    /** 已上传分片序号：持久化模式以 DB 分片记录为准，非持久化模式以本地分片文件为准。 */
    private List<Integer> uploadedChunks(String id, SessionState state) {
        if (metadataStore.persistent()) {
            return metadataStore.uploadedChunks(id);
        }
        List<Integer> uploaded = new ArrayList<>();
        try {
            for (int index = 0; index < state.totalChunks(); index++) {
                if (Files.isRegularFile(part(id, index))) uploaded.add(index);
            }
        } catch (IOException exception) {
            throw new ServiceException("读取上传进度失败", exception);
        }
        return uploaded;
    }

    /**
     * 从单一事实源加载会话并校验租户归属，不做空间授权（由调用方统一做）。
     * 持久化模式只查 DB（跨租户与不存在统一报不存在），title 从本地附属文件补读；
     * 非持久化模式只读本地文件，spaceId 空串还原为 null，status/expiresAt 一并读出供状态机判定。
     */
    private SessionState loadSession(ResumableUploadHandler.UploadActor actor, String id) {
        requireActor(actor);
        TenantId tenantId = actor.tenantId();
        requireValidId(id);
        if (metadataStore.persistent()) {
            StorageMetadataStore.UploadSessionRecord record =
                    metadataStore
                            .findUploadSession(tenantId.value(), id)
                            .orElseThrow(() -> new ServiceException("上传会话不存在"));
            return new SessionState(
                    record.tenantId(),
                    record.spaceId(),
                    record.namespace(),
                    record.fileName(),
                    record.contentType(),
                    record.expectedSize(),
                    record.totalChunks(),
                    record.expectedChecksum() == null ? "" : record.expectedChecksum(),
                    readTitleSidecar(id),
                    record.status() == null ? STATUS_UPLOADING : record.status(),
                    record.expiresAt());
        }
        try {
            Properties properties = new Properties();
            try (InputStream input = Files.newInputStream(metadata(id))) {
                properties.load(input);
            }
            String storedTenantId = properties.getProperty("tenantId");
            if (storedTenantId == null
                    || !storedTenantId.equals(Long.toString(tenantId.value()))) {
                throw new ServiceException("无权访问该上传会话");
            }
            String storedSpaceId = properties.getProperty("spaceId", "");
            String storedExpiresAt = properties.getProperty("expiresAt", "");
            return new SessionState(
                    Long.parseLong(storedTenantId),
                    storedSpaceId.isBlank() ? null : Long.valueOf(storedSpaceId),
                    properties.getProperty("namespace"),
                    properties.getProperty("fileName"),
                    properties.getProperty("contentType"),
                    Long.parseLong(properties.getProperty("size")),
                    Integer.parseInt(properties.getProperty("totalChunks")),
                    properties.getProperty("checksum", ""),
                    properties.getProperty("title", ""),
                    properties.getProperty("status", STATUS_UPLOADING),
                    storedExpiresAt.isBlank() ? null : Instant.parse(storedExpiresAt));
        } catch (java.nio.file.NoSuchFileException exception) {
            // 元数据文件确实不存在才是会话不存在；其余 IO/解析故障是系统故障，
            // 不能伪装成会话不存在，带 cause 上抛供定位。
            throw new ServiceException("上传会话不存在", exception);
        } catch (IOException | NumberFormatException | DateTimeParseException exception) {
            throw new ServiceException("读取上传会话失败", exception);
        }
    }

    private boolean isExpired(SessionState state) {
        return state.expiresAt() != null && state.expiresAt().isBefore(Instant.now());
    }

    /** 状态机守卫：只有 UPLOADING 且未过期的会话可写分片/complete。 */
    private void requireUploading(String id, SessionState state) {
        if (!STATUS_UPLOADING.equals(state.status())) {
            throw new ServiceException("上传会话已结束，状态: " + state.status());
        }
        if (isExpired(state)) {
            markStatus(id, STATUS_EXPIRED, "上传会话已过期");
            throw new ServiceException("上传会话已过期");
        }
    }

    /**
     * 落会话状态：持久化模式写 DB，非持久化模式改写本地 metadata.properties 的 status。
     * 尽力而为：状态落盘失败只记日志，不掩盖主流程结果（尤其登记成功后的 COMPLETED）。
     */
    private void markStatus(String id, String status, String errorMessage) {
        try {
            if (metadataStore.persistent()) {
                metadataStore.updateUploadSessionStatus(id, status, errorMessage);
            } else {
                updateLocalStatus(id, status);
            }
        } catch (RuntimeException | IOException failure) {
            log.warn("更新上传会话状态失败: sessionId={}, status={}", id, status, failure);
        }
    }

    private void updateLocalStatus(String id, String status) throws IOException {
        Path metadata = metadata(id);
        if (!Files.isRegularFile(metadata)) {
            return;
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(metadata)) {
            properties.load(input);
        }
        properties.setProperty("status", status);
        try (OutputStream output =
                Files.newOutputStream(
                        metadata,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING)) {
            properties.store(output, "storage resumable upload");
        }
    }

    private void writePartAtomically(String id, int index, byte[] bytes) throws IOException {
        Path target = part(id, index);
        Files.createDirectories(target.getParent());
        Path temp = target.resolveSibling("part-" + index + ".tmp-" + UUID.randomUUID());
        try {
            Files.write(temp, bytes, StandardOpenOption.CREATE_NEW);
            try {
                Files.move(
                        temp,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** 持久化模式下 title 的本地附属文件：只存 title 一个字段，与 DB 会话行无重叠。 */
    private void writeTitleSidecar(String id, String title) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("title", title);
        try (OutputStream output =
                Files.newOutputStream(metadata(id), StandardOpenOption.CREATE_NEW)) {
            properties.store(output, "storage resumable upload title");
        }
    }

    private String readTitleSidecar(String id) {
        try (InputStream input = Files.newInputStream(metadata(id))) {
            Properties properties = new Properties();
            properties.load(input);
            return properties.getProperty("title", "");
        } catch (IOException exception) {
            return "";
        }
    }

    private Path root() throws IOException {
        if (!"local".equalsIgnoreCase(storageProperties.getType())) {
            throw new ServiceException("当前仅支持本地存储的断点上传");
        }
        Path path =
                Path.of(storageProperties.getLocal().getPath())
                        .toAbsolutePath()
                        .normalize()
                        .resolve(".chunks");
        Files.createDirectories(path);
        return path;
    }

    private Path directory(String id) throws IOException {
        return root().resolve(id).normalize();
    }

    private Path metadata(String id) throws IOException {
        return directory(id).resolve("metadata.properties");
    }

    private Path part(String id, int index) throws IOException {
        return directory(id).resolve("part-" + index);
    }

    private void deleteWithinChunkRoot(String configuredPath) {
        if (configuredPath == null
                || configuredPath.isBlank()
                || !"local".equalsIgnoreCase(storageProperties.getType())) return;
        try {
            deleteDirectory(Path.of(configuredPath), root());
        } catch (IOException ignored) {
        }
    }

    private void deleteDirectory(Path candidate, Path root) throws IOException {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalized = candidate.toAbsolutePath().normalize();
        if (!normalized.startsWith(normalizedRoot) || normalized.equals(normalizedRoot)) return;
        if (!Files.exists(normalized)) return;
        try (var paths = Files.walk(normalized)) {
            paths.sorted(Comparator.reverseOrder())
                    .forEach(
                            path -> {
                                try {
                                    Files.deleteIfExists(path);
                                } catch (IOException ignored) {
                                }
                            });
        }
    }

    private void cleanup(String id) throws IOException {
        Path directory = directory(id);
        if (Files.exists(directory)) {
            try (var paths = Files.walk(directory)) {
                paths.sorted(Comparator.reverseOrder())
                        .forEach(
                                path -> {
                                    try {
                                        Files.deleteIfExists(path);
                                    } catch (IOException ignored) {
                                    }
                                });
            }
        }
    }

    private void cleanupQuietly(String id) {
        try {
            cleanup(id);
        } catch (IOException | RuntimeException failure) {
            log.warn("清理上传会话分片目录失败，等待定时清理: sessionId={}", id, failure);
        }
    }

    private void deleteQuietly(ObjectStorage.StoredObject stored) {
        if (stored == null) {
            return;
        }
        try {
            objectStorage.delete(stored.objectKey());
        } catch (IOException | RuntimeException failure) {
            log.warn(
                    "删除未登记/重复对象失败，等待定时清理: objectKey={}", stored.objectKey(), failure);
        }
    }

    private int totalChunks(long size) {
        return (int) ((size + CHUNK_SIZE - 1) / CHUNK_SIZE);
    }

    private static void requireActor(ResumableUploadHandler.UploadActor actor) {
        if (actor == null) {
            throw new ServiceException("合法租户与用户标识不能为空");
        }
    }

    private ResumableUploadHandler requireHandler() {
        if (uploadHandler == null) {
            throw new ServiceException("断点续传未接入业务处理器");
        }
        return uploadHandler;
    }

    private static void requireValidId(String id) {
        if (id == null || !id.matches(ID_PATTERN)) {
            throw new ServiceException("上传会话不存在");
        }
    }

    private String safeFileName(String value) {
        String name = value.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).trim();
        if (name.isBlank() || name.contains("..")) throw new ServiceException("文件名不合法");
        return name;
    }

    private String sha256(byte[] bytes) {
        return HashUtils.sha256Hex(bytes);
    }

    /**
     * 创建会话请求：fileName 非空、size 1B-200MB（注解校验），checksum 为期望 SHA-256
     * （可空、大小写不敏感），title 为空时登记回退文件名。
     */
    public record BeginRequest(
            @NotBlank(message = "文件名不能为空") String fileName,
            String contentType,
            @Positive(message = "文件大小必须大于 0")
                    @Max(value = MAX_FILE_SIZE, message = "文件大小不能超过 200 MB")
                    long size,
            String checksum,
            String title) {}

    /** 会话进度视图：uploadedChunks 为已传分片序号，chunkSize 告知客户端切分大小。 */
    public record UploadSession(
            String sessionId,
            Long spaceId,
            String fileName,
            long size,
            int totalChunks,
            List<Integer> uploadedChunks,
            int chunkSize) {}
}

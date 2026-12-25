package com.shiyu.ai.common.storage.file.service;

import com.shiyu.ai.common.foundation.utils.Ids;
import com.shiyu.ai.common.storage.file.port.ResumableUploadHandler;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.HashUtils;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

import lombok.RequiredArgsConstructor;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * 断点续传分片上传服务：5MB 分片落本地 .chunks/{sessionId}/part-{index}（仅 local 后端），会话 24 小时过期；持久化模式会话/分片进度以 DB 为准（title 存本地附属文件），非持久化以本地 metadata.properties 为准。合并后校验大小与 SHA-256、过安全扫描、写入对象存储并交业务 handler 登记。
 */
@Service
@RequiredArgsConstructor
public class ResumableUploadService {

    /**
     * 分片大小 5MB，客户端按此切分。
     */
    public static final int CHUNK_SIZE = 5 * 1024 * 1024;
    /**
     * 单文件上限 200MB。
     */
    private static final long MAX_FILE_SIZE = 200L * 1024 * 1024;
    /**
     * 会话 id 合法字符集（字母/数字/连字符，16-64 位），防路径穿越。
     */
    private static final String ID_PATTERN = "[A-Za-z0-9-]{16,64}";

    /**
     * 存储配置，取本地路径定位 .chunks 目录并判断是否 local 后端。
     */
    private final StorageProperties storageProperties;
    /**
     * 合并后文件写入的对象存储。
     */
    private final ObjectStorage objectStorage;
    /**
     * 合并后整文件安全扫描。
     */
    private final ContentSecurityScanner securityScanner;
    /**
     * 业务接入：鉴权、命名空间、合并后登记。
     */
    private final ResumableUploadHandler uploadHandler;
    /**
     * 会话/分片元数据仓储；Noop 时走本地 properties。
     */
    private final StorageMetadataStore metadataStore;

    /**
     * 创建上传会话：校验文件名与大小（1B-200MB）、业务鉴权，生成 UUID 会话 id 与分片目录，会话 24 小时过期；持久化模式写 DB 会话行+title 附属文件（附属写失败回滚会话行），否则写本地 metadata.properties。
     *
     * @param actor 上传者
     * @param spaceId 目标空间 id，可为 null
     *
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
        TenantId tenantId = actor.tenantId();
        uploadHandler.authorize(actor, spaceId);
        // 会话状态单一事实源：持久化模式以 DB 为准（本地文件只存 DB 无此列的 title），
        // 非持久化模式以本地 metadata.properties 为准；两处不再重叠保存同一字段。
        SessionState state =
                new SessionState(
                        tenantId.value(),
                        spaceId,
                        uploadHandler.namespace(tenantId, spaceId),
                        safeFileName(request.fileName()),
                        request.contentType() == null
                                ? "application/octet-stream"
                                : request.contentType(),
                        request.size(),
                        totalChunks(request.size()),
                        request.checksum() == null
                                ? ""
                                : request.checksum().trim().toLowerCase(),
                        request.title() == null ? "" : request.title().trim());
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
                                Instant.now().plusSeconds(24 * 3600)));
                try {
                    writeTitleSidecar(id, state.title());
                } catch (IOException sidecarFailure) {
                    // title 附属文件写失败则回滚会话行，避免留下无标题的半成品会话
                    try {
                        metadataStore.deleteUploadSession(id);
                    } catch (RuntimeException ignored) {
                        // 回滚失败时会话行由过期清理兜底删除
                    }
                    throw sidecarFailure;
                }
            } else {
                Properties properties = new Properties();
                properties.setProperty("tenantId", Long.toString(state.tenantId()));
                properties.setProperty("spaceId", state.spaceId().toString());
                properties.setProperty("namespace", state.namespace());
                properties.setProperty("fileName", state.fileName());
                properties.setProperty("contentType", state.contentType());
                properties.setProperty("size", Long.toString(state.size()));
                properties.setProperty("totalChunks", Integer.toString(state.totalChunks()));
                properties.setProperty("checksum", state.checksum());
                properties.setProperty("title", state.title());
                properties.setProperty("expiresAt", Instant.now().plusSeconds(24 * 3600).toString());
                try (OutputStream output =
                        Files.newOutputStream(metadata(id), StandardOpenOption.CREATE_NEW)) {
                    properties.store(output, "storage resumable upload");
                }
            }
            return session(id, state, List.of());
        } catch (IOException exception) {
            throw new ServiceException("创建上传会话失败", exception);
        }
    }

    /**
     * 查会话进度：校验租户归属（非持久化模式另做空间授权），返回已传分片序号供续传跳过。
     *
     * @param actor 上传者
     * @param id 会话 id
     *
     * @return 会话信息含已传分片
     */
    public UploadSession status(ResumableUploadHandler.UploadActor actor, String id) {
        SessionState state = loadSession(actor, id);
        if (!metadataStore.persistent()) {
            uploadHandler.authorize(actor, state.spaceId());
        }
        return session(id, state, uploadedChunks(id, state));
    }

    /**
     * 保存一个分片：校验空间授权、序号/总数与分片大小（1B-5MB），写入 part-{index}（同序号覆盖，支持重传），持久化模式同步记录分片校验和。
     *
     * @param actor 上传者
     * @param id 会话 id
     *
     * @param index 分片序号（0 起）
     * @param totalChunks 客户端声明总分片数，须与会话一致
     *
     * @param bytes 分片字节
     * @return 更新后的会话进度
     */
    public UploadSession writeChunk(
            ResumableUploadHandler.UploadActor actor,
            String id,
            int index,
            int totalChunks,
            byte[] bytes) {
        SessionState state = loadSession(actor, id);
        uploadHandler.authorize(actor, state.spaceId());
        int expectedTotal = state.totalChunks();
        if (totalChunks != expectedTotal || index < 0 || index >= expectedTotal) {
            throw new ServiceException("分片序号或总数不正确");
        }
        if (bytes == null || bytes.length == 0 || bytes.length > CHUNK_SIZE) {
            throw new ServiceException("分片大小必须大于 0 且不超过 5 MB");
        }
        try {
            Files.write(
                    part(id, index),
                    bytes,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING);
            if (metadataStore.persistent()) {
                metadataStore.markChunkUploaded(id, index, bytes.length, sha256(bytes));
            }
            return session(id, state, uploadedChunks(id, state));
        } catch (IOException exception) {
            throw new ServiceException("保存分片失败", exception);
        }
    }

    /**
     * 合并完成上传：分片齐全后按序合并，校验总大小、期望 SHA-256（如有）与安全扫描，写入对象存储后交 handler 登记；登记判重则删刚写入对象，登记失败删对象并置会话 FAILED；成功置 COMPLETED 并清理分片目录。
     *
     * @param actor 上传者
     * @param id 会话 id
     *
     * @return 业务登记结果
     */
    public ResumableUploadHandler.RegistrationResult complete(
            ResumableUploadHandler.UploadActor actor, String id) {
        SessionState state = loadSession(actor, id);
        uploadHandler.authorize(actor, state.spaceId());
        int totalChunks = state.totalChunks();
        long expectedSize = state.size();
        ObjectStorage.StoredObject stored = null;
        try {
            for (int index = 0; index < totalChunks; index++) {
                if (!Files.isRegularFile(part(id, index))) {
                    throw new ServiceException("分片未全部上传，缺少第 " + index + " 片");
                }
            }
            Path merged = directory(id).resolve("merged");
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
            if (mergedSize != expectedSize) {
                throw new ServiceException("合并后的文件大小不匹配");
            }
            String checksum = HexFormat.of().formatHex(digest.digest());
            String expectedChecksum = state.checksum();
            if (!expectedChecksum.isBlank() && !expectedChecksum.equalsIgnoreCase(checksum)) {
                throw new ServiceException("文件校验值不匹配，请重新上传");
            }
            String fileName = state.fileName();
            String contentType = state.contentType();
            try (InputStream input = Files.newInputStream(merged)) {
                securityScanner.validate(fileName, contentType, input, mergedSize);
            }
            TenantId sessionTenantId = new TenantId(state.tenantId());
            Long spaceId = state.spaceId();
            try (InputStream input = Files.newInputStream(merged)) {
                stored =
                        objectStorage.put(
                                state.namespace(), fileName, contentType, mergedSize, input);
            }
            try {
                ResumableUploadHandler.RegistrationResult result =
                        uploadHandler.register(
                                actor,
                                new ResumableUploadHandler.UploadRegistration(
                                        sessionTenantId,
                                        spaceId,
                                        state.title().isBlank() ? fileName : state.title(),
                                        fileName,
                                        stored.objectKey(),
                                        stored.provider(),
                                        stored.contentType(),
                                        stored.size(),
                                        checksum));
                if (result.duplicate()) objectStorage.delete(stored.objectKey());
                if (metadataStore.persistent()) {
                    metadataStore.updateUploadSessionStatus(id, "COMPLETED", null);
                }
                cleanup(id);
                return result;
            } catch (RuntimeException exception) {
                if (metadataStore.persistent()) {
                    metadataStore.updateUploadSessionStatus(id, "FAILED", "上传文件失败");
                }
                deleteQuietly(stored);
                throw exception;
            }
        } catch (ServiceException exception) {
            markFailed(id, exception.getMessage());
            deleteQuietly(stored);
            throw exception;
        } catch (IOException exception) {
            markFailed(id, "合并上传文件失败");
            deleteQuietly(stored);
            throw new ServiceException("合并上传文件失败", exception);
        }
    }

    /**
     * 取消上传：持久化模式置会话 CANCELLED（非持久化模式先做空间授权），随后删除分片目录。
     *
     * @param actor 上传者
     * @param id 会话 id
     */
    public void cancel(ResumableUploadHandler.UploadActor actor, String id) {
        SessionState state = loadSession(actor, id);
        if (metadataStore.persistent()) {
            metadataStore.updateUploadSessionStatus(id, "CANCELLED", null);
        } else {
            uploadHandler.authorize(actor, state.spaceId());
        }
        try {
            cleanup(id);
        } catch (IOException exception) {
            throw new ServiceException("取消上传失败", exception);
        }
    }

    /**
     * 定时清理过期会话（默认每小时，启动后 5 分钟首跑）：DB 中过期会话逐个切租户删临时目录与会话行；local 后端再扫 .chunks，删 expiresAt 已过期的目录，无 expiresAt 的孤儿目录按 metadata 修改时间超 7 天兜底删。
     */
   @Scheduled(
           fixedDelayString = "${shiyu.storage.upload.cleanup-interval-ms:3600000}",
           initialDelayString = "${shiyu.storage.upload.cleanup-initial-delay-ms:300000}")
   public void cleanupExpiredSessions() {
       Instant now = Instant.now();
        for (StorageMetadataStore.UploadSessionRecord record :
                metadataStore.findExpiredUploadSessions(now)) {
            com.shiyu.ai.kernel.context.TenantScope.withTenant(
                    new com.shiyu.ai.kernel.context.TenantId(record.tenantId()),
                    () -> {
                        deleteWithinChunkRoot(record.tempPath());
                        metadataStore.deleteUploadSession(record.sessionId());
                        return null;
                    });
        }
        if (!"local".equalsIgnoreCase(storageProperties.getType())) return;
        try {
            Path chunkRoot = root();
            try (var directories = Files.list(chunkRoot)) {
                directories
                        .filter(Files::isDirectory)
                        .forEach(
                                directory -> {
                                    Path metadata = directory.resolve("metadata.properties");
                                    if (!Files.isRegularFile(metadata)) return;
                                    try (InputStream input = Files.newInputStream(metadata)) {
                                        Properties properties = new Properties();
                                        properties.load(input);
                                        String expiresAt = properties.getProperty("expiresAt");
                                        if (expiresAt != null && !expiresAt.isBlank()) {
                                            if (Instant.parse(expiresAt).isBefore(now)) {
                                                deleteDirectory(directory, chunkRoot);
                                            }
                                        } else if (Files.getLastModifiedTime(metadata)
                                                .toInstant()
                                                .plusSeconds(7 * 24 * 3600)
                                                .isBefore(now)) {
                                            // 持久化模式的 title 附属文件无 expiresAt，
                                            // 会话行已删的孤儿目录按文件时间兜底清理
                                            deleteDirectory(directory, chunkRoot);
                                        }
                                    } catch (Exception exception) {
                                        try {
                                            if (Files.getLastModifiedTime(metadata)
                                                    .toInstant()
                                                    .plusSeconds(7 * 24 * 3600)
                                                    .isBefore(now)) {
                                                deleteDirectory(directory, chunkRoot);
                                            }
                                        } catch (IOException ignored) {
                                            // it.
                                        }
                                    }
                                });
            }
        } catch (IOException exception) {
            throw new ServiceException("清理过期断点上传失败", exception);
        }
    }

    /**
     * 上传会话状态的内存视图，字段只来自单一事实源：
     * 持久化模式来自 DB 会话行（title 例外，DB 无此列，存本地附属文件），
     * 非持久化模式来自本地 metadata.properties。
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
            String title) {}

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
     * 从单一事实源加载会话并校验租户归属，不做空间授权（由调用方按原有语义决定）。
     * 持久化模式只查 DB（跨租户与不存在统一报不存在），title 从本地附属文件补读，
     * 附属文件缺失时 title 为空、完成时回退文件名；非持久化模式只读本地文件。
     */
    private SessionState loadSession(ResumableUploadHandler.UploadActor actor, String id) {
        requireActor(actor);
        TenantId tenantId = actor.tenantId();
        if (id == null || !id.matches(ID_PATTERN)) throw new ServiceException("上传会话不存在");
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
                    readTitleSidecar(id));
        }
        try {
            Properties properties = new Properties();
            try (InputStream input = Files.newInputStream(metadata(id))) {
                properties.load(input);
            }
            if (!properties.getProperty("tenantId").equals(Long.toString(tenantId.value()))) {
                throw new ServiceException("无权访问该上传会话");
            }
            return new SessionState(
                    Long.parseLong(properties.getProperty("tenantId")),
                    Long.valueOf(properties.getProperty("spaceId")),
                    properties.getProperty("namespace"),
                    properties.getProperty("fileName"),
                    properties.getProperty("contentType"),
                    Long.parseLong(properties.getProperty("size")),
                    Integer.parseInt(properties.getProperty("totalChunks")),
                    properties.getProperty("checksum", ""),
                    properties.getProperty("title", ""));
        } catch (java.nio.file.NoSuchFileException exception) {
            // 元数据文件确实不存在才是会话不存在；其余 IO/解析故障是系统故障，
            // 不能伪装成会话不存在，带 cause 上抛供定位。
            throw new ServiceException("上传会话不存在", exception);
        } catch (IOException | NumberFormatException exception) {
            throw new ServiceException("读取上传会话失败", exception);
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

    private void deleteQuietly(ObjectStorage.StoredObject stored) {
        if (stored == null) {
            return;
        }
        try {
            objectStorage.delete(stored.objectKey());
        } catch (IOException ignored) {
        }
    }

    private void markFailed(String id, String message) {
        if (metadataStore.persistent()) {
            metadataStore.updateUploadSessionStatus(id, "FAILED", message);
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
     * 创建会话请求：fileName 非空、size 1B-200MB（注解校验），checksum 为期望 SHA-256（可空、大小写不敏感），title 为空时登记回退文件名。
     */
    public record BeginRequest(
            @NotBlank(message = "文件名不能为空") String fileName,
            String contentType,
            @Positive(message = "文件大小必须大于 0")
                    @Max(value = MAX_FILE_SIZE, message = "文件大小不能超过 200 MB")
                    long size,
            String checksum,
            String title) {}

    /**
     * 会话进度视图：uploadedChunks 为已传分片序号，chunkSize 告知客户端切分大小。
     */
    public record UploadSession(
            String sessionId,
            Long spaceId,
            String fileName,
            long size,
            int totalChunks,
            List<Integer> uploadedChunks,
            int chunkSize) {}
}

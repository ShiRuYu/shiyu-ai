package com.shiyu.ai.common.storage.file.service;
import com.shiyu.ai.common.foundation.utils.HashUtils;
import com.shiyu.ai.common.storage.file.adapter.LocalFileStorage;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 文件存储门面：唯一后端为 local（本模块自建）或注入的外部后端（S3 兼容实现由
 * shiyu-common-storage-s3 模块按 type 装配后注入），统一 namespace/key 合法性校验；
 * 元数据落库时上传同步写对象记录（SHA-256 校验和、状态 AVAILABLE），列举/打开以元数据为准。
 * namespace 中第一个数字段为 tenantId、第二个为 spaceId。
 */
public class FileStorageManager implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(FileStorageManager.class);

    public static final Set<String> SUPPORTED_TYPES =
            Set.of("local", "s3", "minio", "aliyun-oss", "tencent-cos");

    /**
     * 生效后端类型（归一化小写，空配置为 local）。
     */
    private final String type;
    /**
     * 实际文件后端实例。
     */
    private final KeyedFileStorage storage;
    /**
     * 对象元数据仓储；Noop 时不落库、纯走后端。
     */
    private final StorageMetadataStore metadataStore;

    /**
     * 以 Noop 元数据仓储构造（不落库）。
     *
     * @param properties 存储配置
     */
    public FileStorageManager(StorageProperties properties) throws IOException {
        this(properties, NoopStorageMetadataStore.INSTANCE);
    }

    /**
     * 仅 local 可用：本地路径非空时自建本地后端；type 不在支持名单抛
     * IllegalStateException，非 local（S3 兼容）同样抛 IllegalStateException
     * 并提示引入 shiyu-common-storage-s3 模块后改走注入构造器。
     *
     * @param properties 存储配置
     * @param metadataStore 元数据仓储，null 时用 Noop
     */
    public FileStorageManager(StorageProperties properties, StorageMetadataStore metadataStore)
            throws IOException {
        this.type = normalizeType(properties.getType());
        this.metadataStore =
                metadataStore == null ? NoopStorageMetadataStore.INSTANCE : metadataStore;
        if (!SUPPORTED_TYPES.contains(type)) {
            throw new IllegalStateException("不支持的文件存储方式: " + type);
        }
        if (!"local".equals(type)) {
            throw new IllegalStateException(
                    "文件存储后端 '"
                            + type
                            + "' 需要引入 shiyu-common-storage-s3 模块（S3 兼容实现）"
                            + "并经注入构造器装配，或将 shiyu.storage.type 改为 local");
        }
        String path = properties.getLocal().getPath();
        if (!StringUtils.hasText(path)) {
            throw new IllegalStateException("本地存储路径不能为空");
        }
        this.storage = new LocalFileStorage(Path.of(path), type);
    }

    /**
     * 注入外部后端构造：后端由实现模块（如 shiyu-common-storage-s3）按
     * type 对应的 provider 配置创建后传入，本类只做门面校验与元数据登记；
     * type 不在支持名单或后端为 null 抛 IllegalStateException。
     * 后端生命周期归本管理器，close 时一并关闭。
     *
     * @param properties 存储配置
     * @param metadataStore 元数据仓储，null 时用 Noop
     * @param storage 外部文件后端
     */
    public FileStorageManager(
            StorageProperties properties,
            StorageMetadataStore metadataStore,
            KeyedFileStorage storage) {
        this.type = normalizeType(properties.getType());
        this.metadataStore =
                metadataStore == null ? NoopStorageMetadataStore.INSTANCE : metadataStore;
        if (!SUPPORTED_TYPES.contains(type)) {
            throw new IllegalStateException("不支持的文件存储方式: " + type);
        }
        if (storage == null) {
            throw new IllegalStateException("文件存储后端不能为空: type=" + type);
        }
        this.storage = storage;
    }

    /**
     * 生效后端类型。
     *
     * @return local/s3/minio/aliyun-oss/tencent-cos 之一
     */
    public String type() {
        return type;
    }

    /**
     * 校验并归一化 namespace（拒 .. 与前导斜杠、补尾 /）后流式上传并同步算 SHA-256；落库时先解析租户段再写文件，写 AVAILABLE 对象记录失败（id≤0 或抛异常）则补偿回删已传文件，不留孤儿。
     *
     * @param namespace 命名空间，含租户数字段
     * @param originalName 原始文件名
     *
     * @param contentType MIME 类型
     * @param size 内容字节数
     *
     * @param inputStream 内容流
     * @return 已存文件信息
     */
    public StoredFile upload(
            String namespace,
            String originalName,
            String contentType,
            long size,
            InputStream inputStream)
            throws IOException {
        String normalizedNamespace = normalizeNamespace(namespace);
        // 落库时先解析租户/空间：解析失败要在写文件之前暴露，
        // 不能文件已落盘才发现 namespace 无租户段、留无引用孤儿文件。
        boolean persistent = metadataStore.persistent();
        long tenantId = persistent ? tenantId(normalizedNamespace) : 0L;
        Long spaceId = persistent ? spaceId(normalizedNamespace) : null;
        java.security.DigestInputStream digestInput =
                new java.security.DigestInputStream(inputStream, digest());
        StoredFile stored =
                storage.upload(normalizedNamespace, originalName, contentType, size, digestInput);
        if (!persistent) return stored;
        try {
            String checksum = HexFormat.of().formatHex(digestInput.getMessageDigest().digest());
            long metadataId =
                    metadataStore.createObject(
                            new StorageMetadataStore.CreateObject(
                                    tenantId,
                                    spaceId,
                                    normalizedNamespace,
                                    stored.name(),
                                    stored.key(),
                                    stored.storageType(),
                                    stored.contentType(),
                                    stored.size(),
                                    checksum,
                                    "AVAILABLE"));
            if (metadataId <= 0) {
                throw new IOException("文件记录写入数据库失败");
            }
        } catch (IOException | RuntimeException failure) {
            // 补偿：元数据登记失败（返回非正 id 或抛异常）必须回删已落盘对象，
            // 否则留下无元数据引用的孤儿文件；回删再失败只记日志，
            // 由定时清理按保留期回收无引用对象。
            try {
                storage.delete(stored.key());
            } catch (IOException | RuntimeException deleteFailure) {
                log.warn(
                        "上传登记失败后回删孤儿文件失败，等待定时清理: key={}",
                        stored.key(),
                        deleteFailure);
            }
            throw failure;
        }
        return new StoredFile(
                stored.key(),
                stored.name(),
                stored.size(),
                stored.contentType(),
                stored.lastModified(),
                stored.url(),
                stored.storageType());
    }

    /**
     * 按指定 key 上传（迁移保留原 key 用）：先校验 key 合法（非空、无前导斜杠/.. /反斜杠），后端不支持 KeyedFileStorage 时抛 IOException；不写元数据。
     *
     * @param key 目标存储键
     * @param originalName 原始文件名
     *
     * @param contentType MIME 类型
     * @param size 内容字节数
     *
     * @param inputStream 内容流
     * @return 已存文件信息
     */
    public StoredFile uploadAtKey(
            String key, String originalName, String contentType, long size, InputStream inputStream)
            throws IOException {
        if (!(storage instanceof KeyedFileStorage keyedStorage)) {
            throw new IOException("当前文件存储不支持保留对象 key 的迁移");
        }
        validateKey(key);
        return keyedStorage.uploadAtKey(key, originalName, contentType, size, inputStream);
    }

    /**
     * 列举 namespace 下文件：落库时查元数据（最多 1000 条，url 为 null、修改时间取 updateTime），否则直接列后端。
     *
     * @param namespace 命名空间
     * @return 文件列表
     */
    public List<StoredFile> list(String namespace) throws IOException {
        String normalizedNamespace = normalizeNamespace(namespace);
        if (!metadataStore.persistent()) return storage.list(normalizedNamespace);
        long tenantId = tenantId(normalizedNamespace);
        return metadataStore.listObjects(tenantId, normalizedNamespace, 0, 1000).stream()
                .map(
                        record ->
                                new StoredFile(
                                        record.objectKey(),
                                        record.originalName(),
                                        record.size(),
                                        record.contentType(),
                                        record.updateTime(),
                                        null,
                                        record.provider()))
                .toList();
    }

    /**
     * 打开文件：落库时先按 key 中租户段查记录，不存在抛 FileNotFoundException、状态非 AVAILABLE 抛 IOException，再打开后端内容。
     *
     * @param key 存储键
     * @return 可读文件对象，调用方须关闭流
     */
    public StorageObject open(String key) throws IOException {
        if (metadataStore.persistent()) {
            long tenantId = tenantIdFromKey(key);
            StorageMetadataStore.StorageObjectRecord record =
                    metadataStore
                            .findObjectByKey(tenantId, key)
                            .orElseThrow(() -> new FileNotFoundException("文件记录不存在"));
            if (!"AVAILABLE".equals(record.status())) {
                throw new IOException("文件当前不可用: " + record.status());
            }
        }
        return storage.open(key);
    }

    /**
     * 删除文件：落库时先把元数据标记已删除、再删后端内容。标记失败则不删文件
     * （记录与文件保持一致可重试）；后端删除失败时记录已软删、文件成无引用孤儿，
     * 由定时清理按保留期回收，不会留下「记录 AVAILABLE 但文件已没」的幽灵。
     * 删除幂等：文件/记录不存在均视为已删除（两后端语义统一）。
     *
     * @param key 存储键
     */
    public void delete(String key) throws IOException {
        if (metadataStore.persistent()) {
            metadataStore.markObjectDeleted(tenantIdFromKey(key), key);
        }
        storage.delete(key);
    }

    /**
     * 列举后端全部对象（不限 namespace，不含分片临时区与临时文件），供定时清理判定无引用对象。
     *
     * @return 全部已存文件列表
     */
    public List<StoredFile> listAll() throws IOException {
        return storage.listAll();
    }

    /**
     * 删除早于 cutoff 的过期临时文件（本地原子写残留），返回删除数；S3 后端恒为 0。
     *
     * @param cutoff 修改时间上限（不含）
     * @return 删除数
     */
    public int deleteExpiredTempFiles(java.time.Instant cutoff) throws IOException {
        return storage.deleteExpiredTempFiles(cutoff);
    }

    /**
     * 直接删后端对象文件、不动元数据：仅供定时清理删除已确认无元数据引用
     * （或记录已软删/失败待清理）的对象，普通删除请走 {@link #delete(String)}。
     *
     * @param key 存储键
     */
    public void deleteUnreferencedObject(String key) throws IOException {
        validateKey(key);
        storage.delete(key);
    }

    /**
     * 关闭后端（若可关闭，如 S3 客户端）；关闭异常静默忽略。
     */
    @Override
    public void close() {
        if (storage instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception exception) {
            }
        }
    }

    private String normalizeType(String value) {
        return value == null || value.isBlank() ? "local" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeNamespace(String namespace) {
        if (namespace == null
                || namespace.isBlank()
                || namespace.contains("..")
                || namespace.startsWith("/")
                || namespace.startsWith("\\")) {
            throw new IllegalArgumentException("非法文件命名空间");
        }
        return namespace.replace('\\', '/').replaceAll("/+$", "") + "/";
    }

    private long tenantId(String namespace) throws IOException {
        String[] parts = namespace.split("/");
        if (parts.length < 2) {
            throw new IOException("存储命名空间缺少租户标识");
        }
        for (String part : parts) {
            try {
                return Long.parseLong(part);
            } catch (NumberFormatException ignored) {
            }
        }
        throw new IOException("存储命名空间租户标识无效");
    }

    private long tenantIdFromKey(String key) throws IOException {
        if (key == null) throw new IOException("文件标识不能为空");
        return tenantId(key);
    }

    private void validateKey(String key) throws IOException {
        if (key == null
                || key.isBlank()
                || key.startsWith("/")
                || key.startsWith("\\")
                || key.contains("..")
                || key.contains("\\")) {
            throw new IOException("非法文件标识");
        }
    }

    private Long spaceId(String namespace) {
        int numericSegments = 0;
        for (String part : namespace.split("/")) {
            try {
                Long value = Long.parseLong(part);
                if (numericSegments++ == 1) return value;
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private MessageDigest digest() {
        return HashUtils.newSha256Digest();
    }
}

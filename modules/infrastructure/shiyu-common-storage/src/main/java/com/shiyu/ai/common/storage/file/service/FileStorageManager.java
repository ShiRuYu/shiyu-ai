package com.shiyu.ai.common.storage.file.service;
import com.shiyu.ai.common.storage.file.adapter.LocalFileStorage;
import com.shiyu.ai.common.storage.file.adapter.S3CompatibleFileStorageFactory;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import org.springframework.util.StringUtils;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 文件存储门面：按配置 type 选唯一后端（local 或 providers 中同名 S3 兼容后端），统一 namespace/key 合法性校验；元数据落库时上传同步写对象记录（SHA-256 校验和、状态 AVAILABLE），列举/打开以元数据为准。namespace 中第一个数字段为 tenantId、第二个为 spaceId。
 */
public class FileStorageManager implements AutoCloseable {

    public static final Set<String> SUPPORTED_TYPES =
            Set.of("local", "s3", "minio", "aliyun-oss", "tencent-cos");

    /**
     * 生效后端类型（归一化小写，空配置为 local）。
     */
    private final String type;
    /**
     * 实际文件后端实例。
     */
    private final FileStorage storage;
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
     * 按 type 建后端：local 需本地路径非空，其余 type 须在 providers 中有同名配置；type 不在支持名单抛 IllegalStateException。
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
        if ("local".equals(type)) {
            String path = properties.getLocal().getPath();
            if (!StringUtils.hasText(path)) {
                throw new IllegalStateException("本地存储路径不能为空");
            }
            this.storage = new LocalFileStorage(Path.of(path), type);
        } else {
            StorageProperties.S3Provider provider = properties.getProviders().get(type);
            if (provider == null) {
                throw new IllegalStateException("未配置文件存储提供商: shiyu.storage.providers." + type);
            }
            // 经条件工厂创建：AWS S3 SDK 是 optional 依赖，缺失时抛清晰的
            // IllegalStateException 而非 NoClassDefFoundError。
            this.storage = S3CompatibleFileStorageFactory.create(type, provider);
        }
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
     * 校验并归一化 namespace（拒 .. 与前导斜杠、补尾 /）后流式上传并同步算 SHA-256；落库时写 AVAILABLE 对象记录，记录写入失败（id≤0）则回删已传文件并抛 IOException。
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
        java.security.DigestInputStream digestInput =
                new java.security.DigestInputStream(inputStream, digest());
        StoredFile stored =
                storage.upload(normalizedNamespace, originalName, contentType, size, digestInput);
        if (!metadataStore.persistent()) return stored;
        long tenantId = tenantId(normalizedNamespace);
        Long spaceId = spaceId(normalizedNamespace);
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
            try {
                storage.delete(stored.key());
            } catch (IOException ignored) {
            }
            throw new IOException("文件记录写入数据库失败");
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
     * 先删后端内容，成功后落库时把元数据标记已删除；后端删除失败则不标记。
     *
     * @param key 存储键
     */
    public void delete(String key) throws IOException {
        storage.delete(key);
        if (metadataStore.persistent()) {
            metadataStore.markObjectDeleted(tenantIdFromKey(key), key);
        }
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
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

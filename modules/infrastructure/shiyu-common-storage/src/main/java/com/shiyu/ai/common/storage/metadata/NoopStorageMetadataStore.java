package com.shiyu.ai.common.storage.metadata;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.util.List;
import java.util.Optional;

/**
 * 元数据仓储的空实现（单例）：不落库，写操作忽略、查询恒空、persistent()=false；调用方据此跳过元数据校验、纯走文件后端。
 */
public final class NoopStorageMetadataStore implements StorageMetadataStore {
    public static final NoopStorageMetadataStore INSTANCE = new NoopStorageMetadataStore();

    private NoopStorageMetadataStore() {}

    /**
     * 不落库，恒返回 0。
     *
     * @param command 新建对象命令，忽略
     * @return 0
     */
    @Override
    public long createObject(CreateObject command) {
        return 0L;
    }

    /**
     * 空操作：不记录可用状态。
     *
     * @param objectId 对象 id，忽略
     * @param objectKey 对象键，忽略
     *
     * @param provider 后端，忽略
     * @param size 字节数，忽略
     *
     * @param contentType 类型，忽略
     * @param checksum 校验和，忽略
     */
    @Override
    public void markObjectAvailable(
            long objectId,
            String objectKey,
            String provider,
            long size,
            String contentType,
            String checksum) {}

    /**
     * 空操作：不记录失败状态。
     *
     * @param objectId 对象 id，忽略
     * @param message 失败原因，忽略
     */
    @Override
    public void markObjectFailed(long objectId, String message) {}

    /**
     * 空操作：不记录删除标记。
     *
     * @param tenantId 租户 id，忽略
     * @param objectKey 对象键，忽略
     */
    @Override
    public void markObjectDeleted(long tenantId, String objectKey) {}

    /**
     * 恒查不到对象记录。
     *
     * @param tenantId 租户 id，忽略
     * @param objectKey 对象键，忽略
     *
     * @return 空
     */
    @Override
    public Optional<StorageObjectRecord> findObjectByKey(long tenantId, String objectKey) {
        return Optional.empty();
    }

    /**
     * 恒返回空列表。
     *
     * @param tenantId 租户 id，忽略
     * @param namespace 命名空间，忽略
     *
     * @param offset 偏移，忽略
     * @param limit 条数，忽略
     *
     * @return 空列表
     */
    @Override
    public List<StorageObjectRecord> listObjects(
            long tenantId, String namespace, int offset, int limit) {
        return List.of();
    }

    /**
     * 不落库，恒返回 0（会话进度不持久化）。
     *
     * @param command 新建会话命令，忽略
     * @return 0
     */
    @Override
    public long createUploadSession(CreateUploadSession command) {
        return 0L;
    }

    /**
     * 恒查不到上传会话。
     *
     * @param tenantId 租户 id，忽略
     * @param sessionId 会话 id，忽略
     *
     * @return 空
     */
    @Override
    public Optional<UploadSessionRecord> findUploadSession(long tenantId, String sessionId) {
        return Optional.empty();
    }

    /**
     * 空操作：不记录已传分片。
     *
     * @param sessionId 会话 id，忽略
     * @param chunkIndex 分片序号，忽略
     *
     * @param size 分片字节数，忽略
     * @param checksum 分片校验和，忽略
     */
    @Override
    public void markChunkUploaded(String sessionId, int chunkIndex, long size, String checksum) {}

    /**
     * 恒返回空列表（无已传分片记录）。
     *
     * @param sessionId 会话 id，忽略
     * @return 空列表
     */
    @Override
    public List<Integer> uploadedChunks(String sessionId) {
        return List.of();
    }

    /**
     * 空操作：不记录会话状态。
     *
     * @param sessionId 会话 id，忽略
     * @param status 状态，忽略
     *
     * @param errorMessage 错误信息，忽略
     */
    @Override
    public void updateUploadSessionStatus(String sessionId, String status, String errorMessage) {}

    /**
     * 空操作：无会话记录可删。
     *
     * @param sessionId 会话 id，忽略
     */
    @Override
    public void deleteUploadSession(String sessionId) {}

    /**
     * 声明不落库。
     *
     * @return false
     */
    @Override
    public boolean persistent() {
        return false;
    }
}

package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 存储元数据仓储契约：记录对象（文件）的归属、键、后端、大小、校验和与状态，以及分片上传会话与已传分片；内容本体不在此存。所有查询按 tenantId 隔离。
 */
public interface StorageMetadataStore {

    /**
     * 新建对象元数据行（初始 status 由 command 决定，通常为上传中），内容写入后用 markObjectAvailable 回填。
     *
     * @param command 租户/空间/命名空间、原始名、预生成 objectKey、provider、类型、大小、校验和与初始状态
     *
     * @return 新对象 id
     */
    long createObject(CreateObject command);

    /**
     * 内容写入成功后把对象置为可用，并回填实际落盘的键、后端、大小、类型与校验和。
     *
     * @param objectId createObject 返回的对象 id
     *
     * @param objectKey 实际存储键
     * @param provider 实际存储后端标识
     *
     * @param size 实际字节数
     * @param contentType 实际 MIME 类型
     *
     * @param checksum 内容校验和
     */
    void markObjectAvailable(
            long objectId,
            String objectKey,
            String provider,
            long size,
            String contentType,
            String checksum);

    /**
     * 内容写入失败后把对象置为失败并记录原因，供排查与清理。
     *
     * @param objectId 对象 id
     *
     * @param message 失败原因
     */
    void markObjectFailed(long objectId, String message);

    /**
     * 把该租户下 objectKey 对应对象标记为已删除（软删，不删内容本体由调用方处理）。
     *
     * @param tenantId 租户 id，限定只能删本租户对象
     *
     * @param objectKey 对象键
     */
    void markObjectDeleted(long tenantId, String objectKey);

    /**
     * 迁移后更新对象的 provider 指向新后端；默认空实现供不落库的仓储忽略。
     *
     * @param tenantId 租户 id
     *
     * @param objectKey 对象键
     * @param provider 新后端标识
     */
    default void updateObjectProvider(long tenantId, String objectKey, String provider) {}

    /**
     * 按租户+对象键查对象元数据。
     *
     * @param tenantId 租户 id
     *
     * @param objectKey 对象键
     * @return 对象记录；不存在或不属于该租户时为空
     */
    Optional<StorageObjectRecord> findObjectByKey(long tenantId, String objectKey);

    /**
     * 分页列举某租户某命名空间下的对象元数据。
     *
     * @param tenantId 租户 id
     *
     * @param namespace 命名空间
     * @param offset 起始偏移
     *
     * @param limit 最多返回条数
     * @return 对象记录列表，无匹配时为空列表
     */
    List<StorageObjectRecord> listObjects(long tenantId, String namespace, int offset, int limit);

    /**
     * 新建分片上传会话，记录期望大小/校验和、总分片数、临时路径与过期时间。
     *
     * @param command 会话 id、租户/空间/命名空间、文件名、类型、期望大小与校验和、总分片数、临时路径、过期时间
     *
     * @return 会话行 id
     */
    long createUploadSession(CreateUploadSession command);

    /**
     * 按租户+会话 id 查分片上传会话（断点续传时恢复进度）。
     *
     * @param tenantId 租户 id
     *
     * @param sessionId 会话 id
     * @return 会话记录；不存在或不属于该租户时为空
     */
    Optional<UploadSessionRecord> findUploadSession(long tenantId, String sessionId);

    /**
     * 查已过期未完成的上传会话供清理临时文件；默认返回空（不落库实现无会话可清）。
     *
     * @param now 当前时间，expiresAt 早于它视为过期
     *
     * @return 过期会话列表
     */
    default List<UploadSessionRecord> findExpiredUploadSessions(Instant now) {
        return List.of();
    }

    /**
     * 查终态（FAILED/CANCELLED/COMPLETED/EXPIRED）且最近更新早于 cutoff 的上传会话供保留期清理；
     * 默认返回空（不落库实现无会话可清）。跨租户查询，调用方清理时须逐个切租户上下文。
     *
     * @param updatedBefore 终态更新时间上限（不含）
     * @return 待清理终态会话列表
     */
    default List<UploadSessionRecord> findTerminalUploadSessions(Instant updatedBefore) {
        return List.of();
    }

    /**
     * 查全部仍被元数据引用的对象键（status 非 DELETED，跨租户），供无引用对象文件清理判定。
     * 返回空 Optional 表示本实现无法给出完整引用集，清理必须跳过对象文件删除（保守，防误删在用文件）；
     * 返回的集合为空集则表示确无任何引用。
     *
     * @return 引用键集合，或空 Optional 表示不可判定
     */
    default Optional<Set<String>> referencedObjectKeys() {
        return Optional.empty();
    }

    /**
     * 查 FAILED 且最近更新早于 cutoff 的对象记录供保留期清理（删文件后软删记录）；
     * 默认返回空。跨租户查询，调用方须逐个切租户上下文软删。
     *
     * @param updatedBefore 失败更新时间上限（不含）
     * @return 待清理失败对象列表
     */
    default List<StorageObjectRecord> findStaleFailedObjects(Instant updatedBefore) {
        return List.of();
    }

    /**
     * 原子状态迁移：仅当会话当前状态为 expectedStatus 时才改为 newStatus（CAS），
     * 供多实例并发 complete 抢占。默认实现无法保证原子性，返回 false 表示未迁移，
     * 调用方在落库实现上应依赖此返回值判定抢占成败；非落库实现由进程内锁保证互斥、不走此路径。
     *
     * @param sessionId 会话 id
     * @param expectedStatus 期望的当前状态
     * @param newStatus 目标状态
     * @param errorMessage 失败原因，可为 null
     * @return 迁移成功返回 true，当前状态不符返回 false
     */
    default boolean transitionUploadSessionStatus(
            String sessionId, String expectedStatus, String newStatus, String errorMessage) {
        return false;
    }

    /**
     * 记录某分片已上传（重复上报同一分片应覆盖而非报错），供续传跳过与合并校验。
     *
     * @param sessionId 会话 id
     *
     * @param chunkIndex 分片序号（从 0 起）
     * @param size 分片字节数
     *
     * @param checksum 分片校验和
     */
    void markChunkUploaded(String sessionId, int chunkIndex, long size, String checksum);

    /**
     * 列出会话已上传的分片序号。
     *
     * @param sessionId 会话 id
     *
     * @return 已传分片序号列表
     */
    List<Integer> uploadedChunks(String sessionId);

    /**
     * 更新上传会话状态（如完成/失败/取消）并记录错误信息。
     *
     * @param sessionId 会话 id
     *
     * @param status 新状态
     * @param errorMessage 失败原因，成功时可为 null
     */
    void updateUploadSessionStatus(String sessionId, String status, String errorMessage);

    /**
     * 删除上传会话及其分片记录（合并完成或取消/过期清理后调用）。
     *
     * @param sessionId 会话 id
     */
    void deleteUploadSession(String sessionId);

    /**
     * 是否为落库实现；Noop 实现返回 false，调用方据此决定能否依赖元数据做续传/清理。
     *
     * @return 落库返回 true
     */
    default boolean persistent() {
        return true;
    }

    /**
     * 新建对象命令：spaceId 可为 null（未归入空间）；objectKey/provider/status 为写入前的预定值，落盘后可被回填修正。
     */
    record CreateObject(
            long tenantId,
            Long spaceId,
            String namespace,
            String originalName,
            String objectKey,
            String provider,
            String contentType,
            long size,
            String checksum,
            String status) {}

    /**
     * 新建上传会话命令：expectedSize/expectedChecksum 用于合并后整文件校验，tempPath 为分片临时落盘位置，expiresAt 后会话可被清理。
     */
    record CreateUploadSession(
            String sessionId,
            long tenantId,
            Long spaceId,
            String namespace,
            String fileName,
            String contentType,
            long expectedSize,
            String expectedChecksum,
            int totalChunks,
            String tempPath,
            Instant expiresAt) {}

    /**
     * 对象元数据行：status 表示上传中/可用/失败/已删除等生命周期状态，createTime/updateTime 为行创建与最近变更时间。
     */
    record StorageObjectRecord(
            long id,
            long tenantId,
            Long spaceId,
            String namespace,
            String objectKey,
            String provider,
            String originalName,
            String contentType,
            long size,
            String checksum,
            String status,
            Instant createTime,
            Instant updateTime) {}

    /**
     * 上传会话行：status 表示进行中/完成/失败等状态，其余字段与新建命令对应。
     */
    record UploadSessionRecord(
            String sessionId,
            long tenantId,
            Long spaceId,
            String namespace,
            String fileName,
            String contentType,
            long expectedSize,
            String expectedChecksum,
            int totalChunks,
            String status,
            String tempPath,
            Instant expiresAt) {}
}

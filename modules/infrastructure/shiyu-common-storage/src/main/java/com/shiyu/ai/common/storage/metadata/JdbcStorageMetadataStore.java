package com.shiyu.ai.common.storage.metadata;

import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 元数据 JDBC 实现：storage_object / storage_upload_session / storage_upload_chunk 三表；每次操作校验 TenantScope 当前租户与目标行租户一致（防跨租户），对象软删（status=DELETED 且查询排除）。
 * 不靠组件扫描装配，由 FileStorageConfiguration 在有 JdbcTemplate 时显式注册。
 */
public class JdbcStorageMetadataStore implements StorageMetadataStore {

    /**
     * JDBC 模板，执行三表 SQL。
     */
    private final JdbcTemplate jdbcTemplate;
    /**
     * 数据库方言，构造分片 upsert 语句。
     */
    private final JdbcDialect dialect;

    /**
     * 注入 JdbcTemplate 并探测方言。
     *
     * @param jdbcTemplate JDBC 模板
     */
    public JdbcStorageMetadataStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.dialect = JdbcDialect.detect(jdbcTemplate);
    }

    /**
     * 校验当前租户与 command.tenantId 一致后插入 storage_object，取自增 id（兼容 ID/id 键名）；取不到抛 IllegalStateException。
     *
     * @param command 对象字段与初始状态
     * @return 新对象 id
     */
    @Override
    public long createObject(CreateObject command) {
        requireTenant(command.tenantId());
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(
                connection -> {
                    PreparedStatement statement =
                            connection.prepareStatement(
                                    "INSERT INTO storage_object (tenant_id, space_id, namespace,"
                                        + " object_key, storage_provider, original_name,"
                                        + " content_type, file_size, checksum, status, create_time,"
                                        + " update_time) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?,"
                                        + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                                    Statement.RETURN_GENERATED_KEYS);
                    statement.setLong(1, command.tenantId());
                    if (command.spaceId() == null) statement.setObject(2, null);
                    else statement.setLong(2, command.spaceId());
                    statement.setString(3, command.namespace());
                    statement.setString(4, command.objectKey());
                    statement.setString(5, command.provider());
                    statement.setString(6, command.originalName());
                    statement.setString(7, command.contentType());
                    statement.setLong(8, command.size());
                    statement.setString(9, command.checksum());
                    statement.setString(10, command.status());
                    return statement;
                },
                keyHolder);
        Number key = null;
        if (keyHolder.getKeys() != null) {
            Object id = keyHolder.getKeys().get("ID");
            if (id == null) id = keyHolder.getKeys().get("id");
            if (id instanceof Number number) key = number;
        }
        if (key == null) key = keyHolder.getKey();
        if (key == null) throw new IllegalStateException("storage_object ID was not generated");
        return key.longValue();
    }

    /**
     * 按对象 id 反查租户并校验后，回填键/provider/大小/类型/校验和并置 status=AVAILABLE。
     *
     * @param objectId 对象 id
     * @param objectKey 实际存储键
     *
     * @param provider 实际后端
     * @param size 实际字节数
     *
     * @param contentType 实际类型
     * @param checksum 内容校验和
     */
    @Override
    public void markObjectAvailable(
            long objectId,
            String objectKey,
            String provider,
            long size,
            String contentType,
            String checksum) {
        long tenantId = requireObjectTenant(objectId);
        jdbcTemplate.update(
                "UPDATE storage_object SET object_key=?, storage_provider=?, file_size=?,"
                        + " content_type=?, checksum=?, status='AVAILABLE',"
                        + " update_time=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=?",
                objectKey,
                provider,
                size,
                contentType,
                checksum,
                objectId,
                tenantId);
    }

    /**
     * 置 status=FAILED，失败原因写入 metadata_json 列。
     *
     * @param objectId 对象 id
     * @param message 失败原因
     */
    @Override
    public void markObjectFailed(long objectId, String message) {
        long tenantId = requireObjectTenant(objectId);
        jdbcTemplate.update(
                "UPDATE storage_object SET status='FAILED', metadata_json=?,"
                        + " update_time=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=?",
                message,
                objectId,
                tenantId);
    }

    /**
     * 软删：status 置 DELETED（已 DELETED 的不动），内容本体由调用方删。
     *
     * @param tenantId 租户 id，须与当前租户一致
     * @param objectKey 对象键
     */
    @Override
    public void markObjectDeleted(long tenantId, String objectKey) {
        requireTenant(tenantId);
        jdbcTemplate.update(
                "UPDATE storage_object SET status='DELETED', update_time=CURRENT_TIMESTAMP "
                        + "WHERE tenant_id=? AND object_key=? AND status <> 'DELETED'",
                tenantId,
                objectKey);
    }

    /**
     * 迁移后改 provider，仅对 AVAILABLE 对象生效。
     *
     * @param tenantId 租户 id
     * @param objectKey 对象键
     *
     * @param provider 新后端
     */
    @Override
    public void updateObjectProvider(long tenantId, String objectKey, String provider) {
        requireTenant(tenantId);
        jdbcTemplate.update(
                "UPDATE storage_object SET storage_provider=?, update_time=CURRENT_TIMESTAMP "
                        + "WHERE tenant_id=? AND object_key=? AND status='AVAILABLE'",
                provider,
                tenantId,
                objectKey);
    }

    /**
     * 按租户+键查未删除对象，多行取第一行。
     *
     * @param tenantId 租户 id
     * @param objectKey 对象键
     *
     * @return 对象记录或空
     */
    @Override
    public Optional<StorageObjectRecord> findObjectByKey(long tenantId, String objectKey) {
        requireTenant(tenantId);
        List<StorageObjectRecord> rows =
                jdbcTemplate.query(
                        "SELECT id, tenant_id, space_id, namespace, object_key, storage_provider,"
                            + " original_name, content_type, file_size, checksum, status,"
                            + " create_time, update_time FROM storage_object WHERE tenant_id=? AND"
                            + " object_key=? AND status <> 'DELETED'",
                        this::mapObject,
                        tenantId,
                        objectKey);
        return rows.stream().findFirst();
    }

    /**
     * 分页查未删除对象，按 create_time 倒序、id 升序。
     *
     * @param tenantId 租户 id
     * @param namespace 命名空间
     *
     * @param offset 起始偏移
     * @param limit 最多条数
     *
     * @return 对象记录列表
     */
    @Override
    public List<StorageObjectRecord> listObjects(
            long tenantId, String namespace, int offset, int limit) {
        requireTenant(tenantId);
        return jdbcTemplate.query(
                "SELECT id, tenant_id, space_id, namespace, object_key, storage_provider,"
                        + " original_name, content_type, file_size, checksum, status, create_time,"
                        + " update_time FROM storage_object WHERE tenant_id=? AND namespace=? AND"
                        + " status <> 'DELETED' ORDER BY create_time DESC, id ASC LIMIT ? OFFSET ?",
                this::mapObject,
                tenantId,
                namespace,
                limit,
                offset);
    }

    /**
     * 插入上传会话，初始 status=UPLOADING。
     *
     * @param command 会话字段（期望大小/校验和/总分片/临时路径/过期时间）
     * @return 固定 1（非自增 id，会话以 sessionId 标识）
     */
    @Override
    public long createUploadSession(CreateUploadSession command) {
        requireTenant(command.tenantId());
        jdbcTemplate.update(
                "INSERT INTO storage_upload_session (session_id, tenant_id, space_id, namespace,"
                    + " file_name, content_type, expected_size, expected_checksum, total_chunks,"
                    + " status, temp_path, expires_at, create_time, update_time) VALUES (?, ?, ?,"
                    + " ?, ?, ?, ?, ?, ?, 'UPLOADING', ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                command.sessionId(),
                command.tenantId(),
                command.spaceId(),
                command.namespace(),
                command.fileName(),
                command.contentType(),
                command.expectedSize(),
                command.expectedChecksum(),
                command.totalChunks(),
                command.tempPath(),
                command.expiresAt() == null ? null : Timestamp.from(command.expiresAt()));
        return 1L;
    }

    /**
     * 按租户+sessionId 查会话。
     *
     * @param tenantId 租户 id
     * @param sessionId 会话 id
     *
     * @return 会话记录或空
     */
    @Override
    public Optional<UploadSessionRecord> findUploadSession(long tenantId, String sessionId) {
        requireTenant(tenantId);
        List<UploadSessionRecord> rows =
                jdbcTemplate.query(
                        "SELECT session_id, tenant_id, space_id, namespace, file_name,"
                                + " content_type, expected_size, expected_checksum, total_chunks,"
                                + " status, temp_path, expires_at FROM storage_upload_session WHERE"
                                + " tenant_id=? AND session_id=?",
                        (rs, rowNum) ->
                                new UploadSessionRecord(
                                        rs.getString("session_id"),
                                        rs.getLong("tenant_id"),
                                        rs.getObject("space_id", Long.class),
                                        rs.getString("namespace"),
                                        rs.getString("file_name"),
                                        rs.getString("content_type"),
                                        rs.getLong("expected_size"),
                                        rs.getString("expected_checksum"),
                                        rs.getInt("total_chunks"),
                                        rs.getString("status"),
                                        rs.getString("temp_path"),
                                        toInstant(rs.getTimestamp("expires_at"))),
                        tenantId,
                        sessionId);
        return rows.stream().findFirst();
    }

    /**
     * 跨租户查过期会话供清理：expires_at 早于 now 且状态在 UPLOADING/FAILED/CANCELLED/COMPLETED 内；now 为 null 用当前时间。不做租户校验，调用方清理时须逐个切租户上下文。
     *
     * @param now 过期判定时刻，可为 null
     * @return 过期会话列表
     */
    @Override
    public List<UploadSessionRecord> findExpiredUploadSessions(Instant now) {
        Timestamp cutoff = Timestamp.from(now == null ? Instant.now() : now);
        return jdbcTemplate.query(
                "SELECT session_id, tenant_id, space_id, namespace, file_name, content_type,"
                        + " expected_size, expected_checksum, total_chunks, status, temp_path,"
                        + " expires_at FROM storage_upload_session WHERE expires_at IS NOT NULL AND"
                        + " expires_at < ? AND status IN ('UPLOADING', 'COMPLETING', 'FAILED',"
                        + " 'CANCELLED', 'COMPLETED', 'EXPIRED')",
                (rs, rowNum) ->
                        new UploadSessionRecord(
                                rs.getString("session_id"),
                                rs.getLong("tenant_id"),
                                rs.getObject("space_id", Long.class),
                                rs.getString("namespace"),
                                rs.getString("file_name"),
                                rs.getString("content_type"),
                                rs.getLong("expected_size"),
                                rs.getString("expected_checksum"),
                                rs.getInt("total_chunks"),
                                rs.getString("status"),
                                rs.getString("temp_path"),
                                toInstant(rs.getTimestamp("expires_at"))),
                cutoff);
    }

    /**
     * 跨租户查终态且 update_time 早于 cutoff 的会话供保留期清理；不做租户校验，
     * 调用方清理时须逐个切租户上下文。
     *
     * @param updatedBefore 终态更新时间上限（不含），null 用当前时间
     * @return 待清理终态会话列表
     */
    @Override
    public List<UploadSessionRecord> findTerminalUploadSessions(Instant updatedBefore) {
        Timestamp cutoff = Timestamp.from(updatedBefore == null ? Instant.now() : updatedBefore);
        return jdbcTemplate.query(
                "SELECT session_id, tenant_id, space_id, namespace, file_name, content_type,"
                        + " expected_size, expected_checksum, total_chunks, status, temp_path,"
                        + " expires_at FROM storage_upload_session WHERE update_time < ? AND"
                        + " status IN ('FAILED', 'CANCELLED', 'COMPLETED', 'EXPIRED')",
                (rs, rowNum) ->
                        new UploadSessionRecord(
                                rs.getString("session_id"),
                                rs.getLong("tenant_id"),
                                rs.getObject("space_id", Long.class),
                                rs.getString("namespace"),
                                rs.getString("file_name"),
                                rs.getString("content_type"),
                                rs.getLong("expected_size"),
                                rs.getString("expected_checksum"),
                                rs.getInt("total_chunks"),
                                rs.getString("status"),
                                rs.getString("temp_path"),
                                toInstant(rs.getTimestamp("expires_at"))),
                cutoff);
    }

    /**
     * 跨租户查全部未软删对象的键，作为无引用对象文件清理的引用集；
     * FAILED/PENDING 对象仍算被引用（其文件由失败对象清理单独处理），不做租户校验。
     *
     * @return 引用键集合（可为空集，表示确无引用）
     */
    @Override
    public Optional<Set<String>> referencedObjectKeys() {
        List<String> keys =
                jdbcTemplate.queryForList(
                        "SELECT object_key FROM storage_object WHERE status <> 'DELETED'",
                        String.class);
        return Optional.of(new HashSet<>(keys));
    }

    /**
     * 跨租户查 FAILED 且 update_time 早于 cutoff 的对象供保留期清理；不做租户校验，
     * 调用方须逐个切租户上下文软删。
     *
     * @param updatedBefore 失败更新时间上限（不含），null 用当前时间
     * @return 待清理失败对象列表
     */
    @Override
    public List<StorageObjectRecord> findStaleFailedObjects(Instant updatedBefore) {
        Timestamp cutoff = Timestamp.from(updatedBefore == null ? Instant.now() : updatedBefore);
        return jdbcTemplate.query(
                "SELECT id, tenant_id, space_id, namespace, object_key, storage_provider,"
                        + " original_name, content_type, file_size, checksum, status,"
                        + " create_time, update_time FROM storage_object WHERE status='FAILED'"
                        + " AND update_time < ?",
                this::mapObject,
                cutoff);
    }

    /**
     * CAS 状态迁移：UPDATE 带当前状态条件，影响行数为 1 才算抢占成功；
     * 先校验会话属于当前租户。
     *
     * @param sessionId 会话 id
     * @param expectedStatus 期望的当前状态
     * @param newStatus 目标状态
     * @param errorMessage 失败原因，可为 null
     * @return 迁移成功返回 true
     */
    @Override
    public boolean transitionUploadSessionStatus(
            String sessionId, String expectedStatus, String newStatus, String errorMessage) {
        long tenantId = requireSessionTenant(sessionId);
        return jdbcTemplate.update(
                        "UPDATE storage_upload_session SET status=?, error_message=?,"
                                + " update_time=CURRENT_TIMESTAMP WHERE session_id=? AND"
                                + " tenant_id=? AND status=?",
                        newStatus,
                        errorMessage,
                        sessionId,
                        tenantId,
                        expectedStatus)
                == 1;
    }

    /**
     * 按 (session_id, chunk_index) upsert 分片记录（status=UPLOADED），重复上报覆盖大小/校验和；同时刷新会话 update_time。
     * 会话非 UPLOADING（已完成/失败/取消/过期/完成中）时拒绝登记分片，防终态会话被继续写入。
     *
     * @param sessionId 会话 id
     * @param chunkIndex 分片序号
     *
     * @param size 分片字节数
     * @param checksum 分片校验和
     */
    @Override
    public void markChunkUploaded(String sessionId, int chunkIndex, long size, String checksum) {
        long tenantId = requireUploadingSessionTenant(sessionId);
        jdbcTemplate.update(
                dialect.upsert(
                        "storage_upload_chunk",
                        List.of(
                                "session_id",
                                "chunk_index",
                                "chunk_size",
                                "chunk_checksum",
                                "status",
                                "uploaded_at"),
                        "?, ?, ?, ?, 'UPLOADED', CURRENT_TIMESTAMP",
                        List.of("session_id", "chunk_index"),
                        List.of("chunk_size", "chunk_checksum", "status", "uploaded_at")),
                sessionId,
                chunkIndex,
                size,
                checksum);
        jdbcTemplate.update(
                "UPDATE storage_upload_session SET update_time=CURRENT_TIMESTAMP WHERE"
                        + " session_id=? AND tenant_id=?",
                sessionId,
                tenantId);
    }

    /**
     * 先校验会话属于当前租户，再按序号升序列出 UPLOADED 分片。
     *
     * @param sessionId 会话 id
     * @return 已传分片序号列表
     */
    @Override
    public List<Integer> uploadedChunks(String sessionId) {
        long tenantId = requireSessionTenant(sessionId);
        return jdbcTemplate.query(
                "SELECT chunk_index FROM storage_upload_chunk WHERE session_id=? AND"
                        + " status='UPLOADED' ORDER BY chunk_index",
                (rs, rowNum) -> rs.getInt(1),
                sessionId);
    }

    /**
     * 更新会话 status 与 error_message。
     *
     * @param sessionId 会话 id
     * @param status 新状态
     *
     * @param errorMessage 错误信息，可为 null
     */
    @Override
    public void updateUploadSessionStatus(String sessionId, String status, String errorMessage) {
        long tenantId = requireSessionTenant(sessionId);
        // 终态不可覆盖：COMPLETED/CANCELLED/EXPIRED 之后的状态写入一律忽略，
        // 防二次 complete 把已完成/已取消会话改回 FAILED 等状态。
        jdbcTemplate.update(
                "UPDATE storage_upload_session SET status=?, error_message=?,"
                        + " update_time=CURRENT_TIMESTAMP WHERE session_id=? AND tenant_id=?"
                        + " AND status NOT IN ('COMPLETED', 'CANCELLED', 'EXPIRED')",
                status,
                errorMessage,
                sessionId,
                tenantId);
    }

    /**
     * 先删分片记录再删会话行。
     *
     * @param sessionId 会话 id
     */
    @Override
    public void deleteUploadSession(String sessionId) {
        long tenantId = requireSessionTenant(sessionId);
        jdbcTemplate.update("DELETE FROM storage_upload_chunk WHERE session_id=?", sessionId);
        jdbcTemplate.update(
                "DELETE FROM storage_upload_session WHERE session_id=? AND tenant_id=?",
                sessionId,
                tenantId);
    }

    private StorageObjectRecord mapObject(java.sql.ResultSet rs, int rowNum)
            throws java.sql.SQLException {
        return new StorageObjectRecord(
                rs.getLong("id"),
                rs.getLong("tenant_id"),
                rs.getObject("space_id", Long.class),
                rs.getString("namespace"),
                rs.getString("object_key"),
                rs.getString("storage_provider"),
                rs.getString("original_name"),
                rs.getString("content_type"),
                rs.getLong("file_size"),
                rs.getString("checksum"),
                rs.getString("status"),
                toInstant(rs.getTimestamp("create_time")),
                toInstant(rs.getTimestamp("update_time")));
    }

    private Instant toInstant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static void requireTenant(long tenantId) {
        TenantScope.requireMatches(new TenantId(tenantId));
    }

    private long requireObjectTenant(long objectId) {
        TenantScope.require();
        Long tenantId =
                jdbcTemplate.query(
                        "SELECT tenant_id FROM storage_object WHERE id=?",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        objectId);
        if (tenantId == null) throw new IllegalArgumentException("storage object not found");
        requireTenant(tenantId);
        return tenantId;
    }

    private long requireUploadingSessionTenant(String sessionId) {
        TenantScope.require();
        Object[] row =
                jdbcTemplate.query(
                        "SELECT tenant_id, status FROM storage_upload_session WHERE session_id=?",
                        rs ->
                                rs.next()
                                        ? new Object[] {rs.getLong(1), rs.getString(2)}
                                        : null,
                        sessionId);
        if (row == null) throw new IllegalArgumentException("upload session not found");
        long tenantId = (Long) row[0];
        requireTenant(tenantId);
        if (!"UPLOADING".equals(row[1])) {
            throw new IllegalStateException("upload session is not uploading: " + row[1]);
        }
        return tenantId;
    }

    private long requireSessionTenant(String sessionId) {
        TenantScope.require();
        Long tenantId =
                jdbcTemplate.query(
                        "SELECT tenant_id FROM storage_upload_session WHERE session_id=?",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        sessionId);
        if (tenantId == null) throw new IllegalArgumentException("upload session not found");
        requireTenant(tenantId);
        return tenantId;
    }
}

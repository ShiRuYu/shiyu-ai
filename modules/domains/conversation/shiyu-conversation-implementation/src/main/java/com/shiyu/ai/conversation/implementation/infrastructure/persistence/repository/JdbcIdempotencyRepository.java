package com.shiyu.ai.conversation.implementation.infrastructure.persistence.repository;

import com.shiyu.ai.conversation.implementation.domain.port.IdempotencyRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import javax.sql.DataSource;

/**
 * IdempotencyRepository 的 JDBC 实现（agentDataSource），记录存 CHAT_IDEMPOTENCY_KEY。
 * claim 靠四元组唯一约束竞争、冲突返回 false；所有操作先校验租户与当前 TenantScope 一致。
 */
@Component
public class JdbcIdempotencyRepository implements IdempotencyRepository {
    /**
     * 基于 agent 数据源的 JDBC 访问入口。
     */
    private final JdbcTemplate jdbc;

    /**
     * 以 agent 数据源建 JdbcTemplate。
     *
     * @param dataSource agent 数据源
     */
    public JdbcIdempotencyRepository(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /**
     * 按租户 + 用户 + 操作 + 幂等键查 CHAT_IDEMPOTENCY_KEY 的 RESOURCE_ID。
     *
     * @param tenantId 幂等记录所属租户
     * @param ownerUserId 发起请求的用户 id
     * @param operation 区分请求用途的操作名称
     * @param key 调用方提供的幂等键
     * @return 已占用的资源 id；未占用时为空
     */
    @Override
    public Optional<String> find(
            TenantId tenantId, long ownerUserId, String operation, String key) {
        TenantScope.requireMatches(tenantId);
        return jdbc
                .query(
                        "SELECT RESOURCE_ID FROM CHAT_IDEMPOTENCY_KEY WHERE TENANT_ID=? AND"
                                + " OWNER_USER_ID=? AND OPERATION=? AND KEY_VALUE=?",
                        (r, n) -> r.getString(1),
                        tenantId.value(),
                        ownerUserId,
                        operation,
                        key)
                .stream()
                .findFirst();
    }

    /**
     * 读取当前租户和用户在指定操作及幂等键下保存的请求指纹。
     *
     * @param tenantId 幂等记录所属租户，必须匹配当前租户上下文
     * @param ownerUserId 幂等记录所属用户
     * @param operation 请求操作名称
     * @param key 调用方提供的幂等键
     * @return 已保存的非空指纹；记录不存在或未保存指纹时为空
     */
    @Override
    public Optional<String> findFingerprint(
            TenantId tenantId, long ownerUserId, String operation, String key) {
        TenantScope.requireMatches(tenantId);
        return jdbc.query(
                        "SELECT FINGERPRINT FROM CHAT_IDEMPOTENCY_KEY WHERE TENANT_ID=? AND"
                                + " OWNER_USER_ID=? AND OPERATION=? AND KEY_VALUE=?",
                        (r, n) -> r.getString(1),
                        tenantId.value(),
                        ownerUserId,
                        operation,
                        key)
                .stream()
                .filter(java.util.Objects::nonNull)
                .findFirst();
    }

    @Override
    public boolean claim(
            TenantId tenantId, long ownerUserId, String operation, String key, String resourceId) {
        return claim(tenantId, ownerUserId, operation, key, null, resourceId);
    }

    @Override
    public boolean claim(
            TenantId tenantId,
            long ownerUserId,
            String operation,
            String key,
            String fingerprint,
            String resourceId) {
        TenantScope.requireMatches(tenantId);
        try {
            jdbc.update(
                    "INSERT INTO CHAT_IDEMPOTENCY_KEY"
                        + " (TENANT_ID,OWNER_USER_ID,KEY_VALUE,OPERATION,FINGERPRINT,RESOURCE_ID,CREATED_AT)"
                        + " VALUES (?,?,?,?,?,?,?)",
                    tenantId.value(),
                    ownerUserId,
                    key,
                    operation,
                    fingerprint,
                    resourceId,
                    Timestamp.from(Instant.now()));
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    @Override
    public int deleteClaim(
            TenantId tenantId, long ownerUserId, String operation, String key, String resourceId) {
        TenantScope.requireMatches(tenantId);
        return jdbc.update(
                "DELETE FROM CHAT_IDEMPOTENCY_KEY WHERE TENANT_ID=? AND OWNER_USER_ID=? AND"
                        + " OPERATION=? AND KEY_VALUE=? AND RESOURCE_ID=?",
                tenantId.value(),
                ownerUserId,
                operation,
                key,
                resourceId);
    }
}

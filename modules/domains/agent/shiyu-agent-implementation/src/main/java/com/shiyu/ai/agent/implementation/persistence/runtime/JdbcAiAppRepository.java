package com.shiyu.ai.agent.implementation.persistence.runtime;
import com.shiyu.ai.agent.implementation.runtime.model.AiApp;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppVersion;
import com.shiyu.ai.agent.implementation.runtime.port.AiAppRepository;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;

import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/**
 * AI 应用与应用版本的 JDBC 仓储（@Primary 实现）。读写均带租户条件并校验当前 TenantScope，
 * 应用查询再按属主过滤；发布版本时在同一事务内归档旧发布版并更新应用的已发布版本指针。
 */
@Repository
@Primary
public class JdbcAiAppRepository implements AiAppRepository {
    /**
     * 访问 AI_APP、AI_APP_VERSION 表的 JdbcTemplate。
     */
    private final JdbcTemplate jdbc;

    /**
     * 注入访问应用与版本表的 JdbcTemplate。
     *
     * @param jdbc 访问 AI_APP、AI_APP_VERSION 表的 JdbcTemplate
     */
    public JdbcAiAppRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 将新应用写入 AI_APP 一行（含状态、已发布版本指针与创建/更新时间）；租户须与当前 TenantScope 一致。
     *
     * @param a 待插入的应用快照，其 tenantId 决定 TENANT_ID、ownerUserId 决定 OWNER_USER_ID
     */
    @Override
    public void insert(AiApp a) {
        long tenantValue = tenant(a.tenantId());
        jdbc.update(
                "INSERT INTO AI_APP"
                    + " (ID,TENANT_ID,OWNER_USER_ID,NAME,DESCRIPTION,STATUS,PUBLISHED_VERSION_ID,CREATED_AT,UPDATED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?)",
                a.id(),
                tenantValue,
                a.ownerUserId().value(),
                a.name(),
                a.description(),
                a.status(),
                a.publishedVersionId(),
                Timestamp.from(a.createdAt()),
                Timestamp.from(a.updatedAt()));
    }

    /**
     * 按应用 id、租户与属主查单个应用。
     *
     * @param id 应用 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param owner 属主用户 id
     * @return 命中的应用；不存在或不属于该属主时为 empty
     */
    @Override
    public Optional<AiApp> find(String id, TenantId tenant, long owner) {
        return jdbc.query(
                "SELECT * FROM AI_APP WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=?",
                rs -> rs.next() ? Optional.of(mapApp(rs)) : Optional.empty(),
                id,
                tenant(tenant),
                owner);
    }

    /**
     * 按应用 id 与租户查单个应用，不限属主，供租户内跨属主读取已发布应用等场景。
     *
     * @param id 应用 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @return 命中的应用；不存在时为 empty
     */
    @Override
    public Optional<AiApp> findByTenant(String id, TenantId tenant) {
        return jdbc.query(
                "SELECT * FROM AI_APP WHERE ID=? AND TENANT_ID=?",
                rs -> rs.next() ? Optional.of(mapApp(rs)) : Optional.empty(),
                id,
                tenant(tenant));
    }

    /**
     * 列出某属主的应用，按更新时间倒序、id 升序。
     *
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param owner 属主用户 id
     * @param limit 期望条数，钳制到 1..100
     * @return 应用列表，无匹配时为空列表
     */
    @Override
    public List<AiApp> list(TenantId tenant, long owner, int limit) {
        return jdbc.query(
                "SELECT * FROM AI_APP WHERE TENANT_ID=? AND OWNER_USER_ID=? ORDER BY UPDATED_AT"
                        + " DESC,ID ASC LIMIT ?",
                (rs, n) -> mapApp(rs),
                tenant(tenant),
                owner,
                Math.max(1, Math.min(limit, 100)));
    }

    /**
     * 将新版本写入 AI_APP_VERSION 一行（含版本号、配置 JSON 与状态）；publishedAt 为空时写 NULL。
     *
     * @param v 待插入的版本快照，其 tenantId 决定 TENANT_ID
     */
    @Override
    public void insertVersion(AiAppVersion v) {
        long tenantValue = tenant(v.tenantId());
        jdbc.update(
                "INSERT INTO AI_APP_VERSION"
                    + " (ID,APP_ID,TENANT_ID,VERSION,CONFIG_JSON,STATUS,CREATED_AT,PUBLISHED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?)",
                v.id(),
                v.appId(),
                tenantValue,
                v.version(),
                v.configJson(),
                v.status(),
                Timestamp.from(v.createdAt()),
                v.publishedAt() == null ? null : Timestamp.from(v.publishedAt()));
    }

    /**
     * 按应用 id、版本 id 与租户查单个版本。
     *
     * @param appId 版本所属应用 id
     * @param id 版本 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @return 命中的版本；不存在时为 empty
     */
    @Override
    public Optional<AiAppVersion> findVersion(String appId, String id, TenantId tenant) {
        return jdbc.query(
                "SELECT * FROM AI_APP_VERSION WHERE APP_ID=? AND ID=? AND TENANT_ID=?",
                rs -> rs.next() ? Optional.of(mapVersion(rs)) : Optional.empty(),
                appId,
                id,
                tenant(tenant));
    }

    /**
     * 列出某应用的全部版本，按创建时间倒序、id 升序。
     *
     * @param appId 应用 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @return 版本列表，无匹配时为空列表
     */
    @Override
    public List<AiAppVersion> versions(String appId, TenantId tenant) {
        return jdbc.query(
                "SELECT * FROM AI_APP_VERSION WHERE APP_ID=? AND TENANT_ID=? ORDER BY CREATED_AT"
                        + " DESC,ID ASC",
                (rs, n) -> mapVersion(rs),
                appId,
                tenant(tenant));
    }

    /**
     * 在事务内发布草稿版本：仅 DRAFT 可转为 PUBLISHED 并写入发布时间；成功后归档同应用其他
     * PUBLISHED 版本，并把 AI_APP.PUBLISHED_VERSION_ID 指向该版本、刷新应用更新时间。
     *
     * @param appId 应用 id
     * @param id 待发布版本 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @return 1 表示已发布；0 表示版本不存在、非草稿或租户不符，此时不做后续更新
     */
    @Override
    @Transactional
    public int publishVersion(String appId, String id, TenantId tenant) {
        long tenantValue = tenant(tenant);
        int n =
                jdbc.update(
                        "UPDATE AI_APP_VERSION SET"
                            + " STATUS='PUBLISHED',PUBLISHED_AT=CURRENT_TIMESTAMP WHERE APP_ID=?"
                            + " AND ID=? AND TENANT_ID=? AND STATUS='DRAFT'",
                        appId,
                        id,
                        tenantValue);
        if (n == 1)
            jdbc.update(
                    "UPDATE AI_APP_VERSION SET STATUS='ARCHIVED' WHERE APP_ID=? AND TENANT_ID=? AND"
                            + " STATUS='PUBLISHED' AND ID<>?",
                    appId,
                    tenantValue,
                    id);
        if (n == 1)
            jdbc.update(
                    "UPDATE AI_APP SET PUBLISHED_VERSION_ID=?,UPDATED_AT=CURRENT_TIMESTAMP WHERE"
                            + " ID=? AND TENANT_ID=?",
                    id,
                    appId,
                    tenantValue);
        return n;
    }

    /**
     * 将草稿版本置为 ARCHIVED；已发布版本不能经此归档。
     *
     * @param appId 应用 id
     * @param id 待归档版本 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @return 1 表示已归档；0 表示版本不存在、非草稿或租户不符
     */
    @Override
    public int archiveVersion(String appId, String id, TenantId tenant) {
        return jdbc.update(
                "UPDATE AI_APP_VERSION SET STATUS='ARCHIVED' WHERE APP_ID=? AND ID=? AND"
                        + " TENANT_ID=? AND STATUS='DRAFT'",
                appId,
                id,
                tenant(tenant));
    }

    /**
     * 删除应用及其全部版本，仅租户与属主匹配时生效；先删版本再删应用。
     *
     * @param id 应用 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param ownerUserId 属主用户 id
     * @return 1 表示已删除；0 表示不存在或租户、属主不符
     */
    @Override
    @Transactional
    public int delete(String id, TenantId tenant, long ownerUserId) {
        long tenantValue = tenant(tenant);
        int n =
                jdbc.update(
                        "DELETE FROM AI_APP WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=?",
                        id,
                        tenantValue,
                        ownerUserId);
        if (n == 1)
            jdbc.update(
                    "DELETE FROM AI_APP_VERSION WHERE APP_ID=? AND TENANT_ID=?",
                    id,
                    tenantValue);
        return n;
    }

    private AiApp mapApp(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AiApp(
                rs.getString("ID"),
                new TenantId(rs.getLong("TENANT_ID")),
                new UserId(rs.getLong("OWNER_USER_ID")),
                rs.getString("NAME"),
                rs.getString("DESCRIPTION"),
                rs.getString("STATUS"),
                rs.getString("PUBLISHED_VERSION_ID"),
                rs.getTimestamp("CREATED_AT").toInstant(),
                rs.getTimestamp("UPDATED_AT").toInstant());
    }

    private AiAppVersion mapVersion(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AiAppVersion(
                rs.getString("ID"),
                rs.getString("APP_ID"),
                new TenantId(rs.getLong("TENANT_ID")),
                rs.getString("VERSION"),
                rs.getString("CONFIG_JSON"),
                rs.getString("STATUS"),
                rs.getTimestamp("CREATED_AT").toInstant(),
                rs.getTimestamp("PUBLISHED_AT") == null
                        ? null
                        : rs.getTimestamp("PUBLISHED_AT").toInstant());
    }

    private static long tenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        TenantScope.requireMatches(tenantId);
        return tenantId.value();
    }
}

package com.shiyu.ai.agent.implementation.runtime.adapter.inmemory;
import com.shiyu.ai.agent.implementation.runtime.model.AiApp;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppVersion;
import com.shiyu.ai.agent.implementation.runtime.port.AiAppRepository;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 应用与应用版本的内存仓储（ConcurrentHashMap，按 id 索引），语义对齐 JDBC 实现，
 * 数据不落盘。查询按租户过滤、应用再按属主过滤；发布版本时归档旧发布版并更新应用指针。
 */
public class InMemoryAiAppRepository implements AiAppRepository {
    private final Map<String, AiApp> apps = new ConcurrentHashMap<>();
    private final Map<String, AiAppVersion> versions = new ConcurrentHashMap<>();

    /**
     * 以应用 id 为键存入应用；id 已存在时抛 IllegalStateException，不覆盖。
     *
     * @param app 待存入的应用快照
     */
    @Override
    public void insert(AiApp app) {
        if (apps.putIfAbsent(app.id(), app) != null)
            throw new IllegalStateException("app already exists");
    }

    /**
     * 按应用 id 查应用，并校验租户与属主匹配。
     *
     * @param id 应用 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 命中的应用；不存在或租户、属主不符时为 empty
     */
    @Override
    public Optional<AiApp> find(String id, TenantId tenantId, long ownerUserId) {
        return Optional.ofNullable(apps.get(id))
                .filter(
                        a ->
                                a.tenantId().equals(requireTenant(tenantId))
                                        && a.ownerUserId().value() == ownerUserId);
    }

    /**
     * 按应用 id 查应用，仅校验租户匹配、不限属主。
     *
     * @param id 应用 id
     * @param tenantId 租户，不能为空
     * @return 命中的应用；不存在或租户不符时为 empty
     */
    @Override
    public Optional<AiApp> findByTenant(String id, TenantId tenantId) {
        return Optional.ofNullable(apps.get(id))
                .filter(a -> a.tenantId().equals(requireTenant(tenantId)));
    }

    /**
     * 列出某属主的应用，按更新时间倒序、id 升序。
     *
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @param limit 期望条数，钳制到 1..100
     * @return 应用列表，无匹配时为空列表
     */
    @Override
    public List<AiApp> list(TenantId tenantId, long ownerUserId, int limit) {
        return apps.values().stream()
                .filter(
                        a ->
                                a.tenantId().equals(requireTenant(tenantId))
                                        && a.ownerUserId().value() == ownerUserId)
                .sorted(Comparator.comparing(AiApp::updatedAt).reversed().thenComparing(AiApp::id))
                .limit(Math.max(1, Math.min(limit, 100)))
                .toList();
    }

    /**
     * 以版本 id 为键存入版本；id 已存在时抛 IllegalStateException，不覆盖。
     *
     * @param version 待存入的版本快照
     */
    @Override
    public void insertVersion(AiAppVersion version) {
        if (versions.putIfAbsent(version.id(), version) != null)
            throw new IllegalStateException("app version already exists");
    }

    /**
     * 按版本 id 查版本，并校验其所属应用与租户匹配。
     *
     * @param appId 版本所属应用 id
     * @param versionId 版本 id
     * @param tenantId 租户，不能为空
     * @return 命中的版本；不存在或应用、租户不符时为 empty
     */
    @Override
    public Optional<AiAppVersion> findVersion(String appId, String versionId, TenantId tenantId) {
        return Optional.ofNullable(versions.get(versionId))
                .filter(
                        v ->
                                v.tenantId().equals(requireTenant(tenantId))
                                        && v.appId().equals(appId));
    }

    /**
     * 列出某应用的全部版本，按创建时间倒序、id 升序。
     *
     * @param appId 应用 id
     * @param tenantId 租户，不能为空
     * @return 版本列表，无匹配时为空列表
     */
    @Override
    public List<AiAppVersion> versions(String appId, TenantId tenantId) {
        return versions.values().stream()
                .filter(
                        v ->
                                v.tenantId().equals(requireTenant(tenantId))
                                        && v.appId().equals(appId))
                .sorted(
                        Comparator.comparing(AiAppVersion::createdAt)
                                .reversed()
                                .thenComparing(AiAppVersion::id))
                .toList();
    }

    /**
     * 同步发布版本：仅 DRAFT 可发布，与 JDBC 实现一致，版本不存在、非草稿或租户不符时
     * 返回 0 且不做改动（不抛错）；发布时归档同应用同租户的旧 PUBLISHED 版本，当前版置
     * PUBLISHED 并写入发布时间，应用的 publishedVersionId 指向该版本且 updatedAt 同步为发布时间。
     *
     * @param appId 应用 id
     * @param versionId 待发布版本 id
     * @param tenantId 租户，不能为空
     * @return 1 表示已发布；0 表示版本不存在、非草稿或租户不符
     */
    @Override
    public synchronized int publishVersion(String appId, String versionId, TenantId tenantId) {
        AiAppVersion current = findVersion(appId, versionId, tenantId).orElse(null);
        if (current == null || !"DRAFT".equals(current.status())) return 0;
        Instant publishedAt = Instant.now();
        versions.replaceAll(
                (id, version) ->
                        version.appId().equals(appId)
                                        && version.tenantId().equals(requireTenant(tenantId))
                                        && "PUBLISHED".equals(version.status())
                                ? new AiAppVersion(
                                        version.id(),
                                        version.appId(),
                                        version.tenantId(),
                                        version.version(),
                                        version.configJson(),
                                        "ARCHIVED",
                                        version.createdAt(),
                                        version.publishedAt())
                                : version);
        versions.put(
                versionId,
                new AiAppVersion(
                        current.id(),
                        current.appId(),
                        current.tenantId(),
                        current.version(),
                        current.configJson(),
                        "PUBLISHED",
                        current.createdAt(),
                        publishedAt));
        apps.computeIfPresent(
                appId,
                (id, app) ->
                        new AiApp(
                                app.id(),
                                app.tenantId(),
                                app.ownerUserId(),
                                app.name(),
                                app.description(),
                                app.status(),
                                versionId,
                                app.createdAt(),
                                publishedAt));
        return 1;
    }

    /**
     * 同步归档草稿版本：仅 DRAFT 置为 ARCHIVED，与 JDBC 实现一致，版本不存在、非草稿或
     * 租户不符时返回 0 且不做改动（不抛错）。
     *
     * @param appId 应用 id
     * @param versionId 待归档版本 id
     * @param tenantId 租户，不能为空
     * @return 1 表示已归档；0 表示版本不存在、非草稿或租户不符
     */
    @Override
    public synchronized int archiveVersion(String appId, String versionId, TenantId tenantId) {
        AiAppVersion current = findVersion(appId, versionId, tenantId).orElse(null);
        if (current == null || !"DRAFT".equals(current.status())) return 0;
        versions.put(
                versionId,
                new AiAppVersion(
                        current.id(),
                        current.appId(),
                        current.tenantId(),
                        current.version(),
                        current.configJson(),
                        "ARCHIVED",
                        current.createdAt(),
                        current.publishedAt()));
        return 1;
    }

    /**
     * 同步删除应用及其全部版本，仅租户与属主匹配时生效。
     *
     * @param id 应用 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 1 表示已删除；0 表示不存在或租户、属主不符
     */
    @Override
    public synchronized int delete(String id, TenantId tenantId, long ownerUserId) {
        if (find(id, tenantId, ownerUserId).isEmpty()) return 0;
        apps.remove(id);
        versions.values().removeIf(v -> v.appId().equals(id));
        return 1;
    }

    private static TenantId requireTenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        return tenantId;
    }
}

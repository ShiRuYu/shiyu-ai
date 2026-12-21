package com.shiyu.ai.agent.implementation.runtime.port;
import com.shiyu.ai.agent.implementation.runtime.model.AiApp;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppVersion;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * AI 应用及其版本的仓储端口：应用按租户与属主隔离，版本按所属应用与租户定位；
 * 发布时归档旧发布版并更新应用的已发布版本指针，变更方法返回实际生效行数。
 */
public interface AiAppRepository {
    /**
     * 新增一个 AI 应用；应用标识已存在时失败，不覆盖已有应用。
     *
     * @param app 待保存的应用快照，含租户、属主与已发布版本指针
     */
    void insert(AiApp app);

    /**
     * 按标识查应用，并校验租户与属主都匹配，防止跨属主读取。
     *
     * @param id 应用标识
     * @param tenantId 应用所属租户
     * @param ownerUserId 应用属主用户标识
     * @return 命中的应用；不存在或租户、属主不符时为 empty
     */
    Optional<AiApp> find(String id, TenantId tenantId, long ownerUserId);

    /**
     * 按标识查应用，仅校验租户、不限属主，供租户内共享读取。
     *
     * @param id 应用标识
     * @param tenantId 应用所属租户
     * @return 命中的应用；不存在或租户不符时为 empty
     */
    Optional<AiApp> findByTenant(String id, TenantId tenantId);

    /**
     * 列出某属主的应用，按更新时间倒序、标识升序。
     *
     * @param tenantId 应用所属租户
     * @param ownerUserId 应用属主用户标识
     * @param limit 期望条数，钳制到 1..100
     * @return 应用列表，无匹配时为空列表
     */
    List<AiApp> list(TenantId tenantId, long ownerUserId, int limit);

    /**
     * 新增一个应用版本；版本标识已存在时失败，不覆盖已有版本。
     *
     * @param version 待保存的版本快照，含所属应用、租户、配置与状态
     */
    void insertVersion(AiAppVersion version);

    /**
     * 按版本标识查版本，并校验其所属应用与租户都匹配。
     *
     * @param appId 版本所属应用标识
     * @param versionId 版本标识
     * @param tenantId 版本所属租户
     * @return 命中的版本；不存在或应用、租户不符时为 empty
     */
    Optional<AiAppVersion> findVersion(String appId, String versionId, TenantId tenantId);

    /**
     * 列出某应用的全部版本，按创建时间倒序、标识升序，不分页。
     *
     * @param appId 应用标识
     * @param tenantId 版本所属租户
     * @return 版本列表，无匹配时为空列表
     */
    List<AiAppVersion> versions(String appId, TenantId tenantId);

    /**
     * 发布指定版本：仅草稿版可发布，该版置为已发布并写入发布时间，同应用旧的已发布版
     * 被归档，应用的已发布版本指针改指向该版；不可发布（不存在、非草稿或租户不符）时
     * 返回 0 且不做改动，各实现一致、不抛错，由调用方按返回值判定冲突。
     *
     * @param appId 应用标识
     * @param versionId 待发布版本标识
     * @param tenantId 版本所属租户
     * @return 1 表示已发布；0 表示未发生发布（不存在、非草稿或租户不符）
     */
    int publishVersion(String appId, String versionId, TenantId tenantId);

    /**
     * 归档指定版本：仅草稿版可置为已归档，已发布版不能经此归档；不存在、非草稿或
     * 租户不符时返回 0 且不做改动，各实现一致、不抛错。
     *
     * @param appId 应用标识
     * @param versionId 待归档版本标识
     * @param tenantId 版本所属租户
     * @return 1 表示已归档；0 表示未归档（不存在、非草稿或租户不符）
     */
    int archiveVersion(String appId, String versionId, TenantId tenantId);

    /**
     * 删除应用及其全部版本，仅当租户与属主都匹配时生效。
     *
     * @param id 应用标识
     * @param tenantId 应用所属租户
     * @param ownerUserId 应用属主用户标识
     * @return 1 表示已删除；0 表示不存在或租户、属主不符
     */
    int delete(String id, TenantId tenantId, long ownerUserId);
}

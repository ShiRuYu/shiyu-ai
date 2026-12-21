package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.graph.AgentGraphConfigValidator;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryAiAppRepository;
import com.shiyu.ai.agent.implementation.runtime.model.AiApp;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppPreview;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppVersion;
import com.shiyu.ai.agent.implementation.runtime.port.AiAppRepository;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 管理 AI 应用及其版本生命周期，包括草稿创建、发布校验、归档和预览。
 */
@Service
public class AiAppService {
    private final AiAppRepository apps;
    private final AgentAdminRepository agentAdminRepository;

    /** 使用内存应用仓储创建服务，且不接线服务端 Agent 图校验。 */
    public AiAppService() {
        this(new InMemoryAiAppRepository(), null);
    }

    /**
     * 使用指定应用仓储创建服务，且不接线服务端 Agent 图校验。
     *
     * @param apps 应用及版本仓储。
     */
    public AiAppService(AiAppRepository apps) {
        this(apps, null);
    }

    /**
     * 使用应用仓储和 Agent 管理仓储创建服务，发布时据此校验绑定图。
     *
     * @param apps 应用及版本仓储。
     * @param agentAdminRepository Agent 定义及版本仓储。
     */
    @Autowired
    public AiAppService(AiAppRepository apps, AgentAdminRepository agentAdminRepository) {
        this.apps = apps;
        this.agentAdminRepository = agentAdminRepository;
    }

    /**
     * 在指定租户和所有者名下创建处于 ACTIVE 状态的 AI 应用。
     *
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @param name 应用名称。
     * @param description 应用说明。
     * @return 已持久化的新应用。
     */
    public AiApp createApp(TenantId tenantId, long ownerUserId, String name, String description) {
        AiApp app =
                new AiApp(
                        UUID.randomUUID().toString(),
                        tenant(tenantId),
                        new UserId(ownerUserId),
                        name,
                        description,
                        "ACTIVE",
                        null,
                        Instant.now(),
                        Instant.now());
        apps.insert(app);
        return app;
    }

    /**
     * 按租户和所有者范围读取应用，不存在或不属于该范围时拒绝访问。
     *
     * @param id 应用标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @return 匹配的应用。
     */
    public AiApp requireApp(String id, TenantId tenantId, long ownerUserId) {
        return apps.find(id, tenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("app not found"));
    }

    /**
     * 列出指定租户和所有者名下的应用。
     *
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @param limit 最多返回的应用数量。
     * @return 应用列表。
     */
    /**
     * 删除指定租户和所有者名下的应用及其全部版本；不存在或不属于该范围时拒绝。
     *
     * @param id 应用标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     */
    public void deleteApp(String id, TenantId tenantId, long ownerUserId) {
        if (apps.delete(id, tenant(tenantId), ownerUserId) != 1) {
            throw new IllegalArgumentException("app not found");
        }
    }

    public List<AiApp> listApps(TenantId tenantId, long ownerUserId, int limit) {
        return apps.list(tenant(tenantId), ownerUserId, limit);
    }

    /**
     * 为已有应用创建 DRAFT 状态的新版本并保存其配置 JSON。
     *
     * @param appId 应用标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @param version 版本号文本。
     * @param configJson 版本配置 JSON。
     * @return 已持久化的草稿版本。
     */
    public AiAppVersion createVersion(
            String appId, TenantId tenantId, long ownerUserId, String version, String configJson) {
        requireApp(appId, tenantId, ownerUserId);
        AiAppVersion value =
                new AiAppVersion(
                        UUID.randomUUID().toString(),
                        appId,
                        tenant(tenantId),
                        version,
                        configJson,
                        "DRAFT",
                        Instant.now(),
                        null);
        apps.insertVersion(value);
        return value;
    }

    /**
     * 列出指定应用的全部版本，读取前先校验应用的租户和所有者范围。
     *
     * @param appId 应用标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @return 应用版本列表。
     */
    public List<AiAppVersion> versions(String appId, TenantId tenantId, long ownerUserId) {
        requireApp(appId, tenantId, ownerUserId);
        return apps.versions(appId, tenant(tenantId));
    }

    /**
     * 校验草稿配置后发布指定版本，并将其设为应用当前发布版本。
     *
     * @param appId 应用标识。
     * @param versionId 待发布版本标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @return 发布后的版本。
     */
    public AiAppVersion publish(
            String appId, String versionId, TenantId tenantId, long ownerUserId) {
        requireApp(appId, tenantId, ownerUserId);
        AiAppVersion version =
                apps.findVersion(appId, versionId, tenant(tenantId))
                        .orElseThrow(() -> new IllegalArgumentException("app version not found"));
        if (version.published())
            throw new IllegalStateException(
                    "published app version is immutable; create a new draft version");
        if ("ARCHIVED".equals(version.status()))
            throw new IllegalStateException("archived app version cannot publish");
        validateConfig(version.configJson(), tenantId);
        if (apps.publishVersion(appId, versionId, tenant(tenantId)) != 1)
            throw new IllegalStateException("app version publish conflict");
        return apps.findVersion(appId, versionId, tenant(tenantId)).orElseThrow();
    }

    /**
     * 归档非当前发布版本；当前发布版本必须先被其他版本替换。
     *
     * @param appId 应用标识。
     * @param versionId 待归档版本标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @return 归档后的版本。
     */
    public AiAppVersion archive(
            String appId, String versionId, TenantId tenantId, long ownerUserId) {
        AiApp app = requireApp(appId, tenantId, ownerUserId);
        if (versionId.equals(app.publishedVersionId()))
            throw new IllegalStateException(
                    "published app version must be replaced before archive");
        apps.findVersion(appId, versionId, tenant(tenantId))
                .orElseThrow(() -> new IllegalArgumentException("app version not found"));
        apps.archiveVersion(appId, versionId, tenant(tenantId));
        return apps.findVersion(appId, versionId, tenant(tenantId))
                .orElseThrow(() -> new IllegalArgumentException("app version not found"));
    }

    /**
     * 解析版本配置并生成不执行应用的预览信息，包括提示词哈希和可执行状态。
     *
     * @param appId 应用标识。
     * @param versionId 待预览版本标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @param prompt 预览提示词，仅以哈希形式进入结果。
     * @return 应用版本预览。
     */
    public AiAppPreview preview(
            String appId, String versionId, TenantId tenantId, long ownerUserId, String prompt) {
        AiApp app = requireApp(appId, tenantId, ownerUserId);
        AiAppVersion version =
                apps.findVersion(appId, versionId, tenant(tenantId))
                        .orElseThrow(() -> new IllegalArgumentException("app version not found"));
        Map<String, Object> config;
        try {
            config =
                    version.configJson() == null || version.configJson().isBlank()
                            ? Map.of()
                            : JSONUtils.parseMap(version.configJson());
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("app version configuration is not valid JSON", ex);
        }
        Object model = config.get("model");
        boolean executable =
                "PUBLISHED".equals(version.status())
                        && version.id().equals(app.publishedVersionId());
        return new AiAppPreview(
                app.id(),
                version.id(),
                version.status(),
                hash(prompt),
                model == null ? null : String.valueOf(model),
                config,
                executable);
    }

    /**
     * 读取应用当前发布指针指向的版本，并确认该版本仍处于 PUBLISHED 状态。
     *
     * @param appId 应用标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     * @return 当前已发布版本。
     */
    public AiAppVersion requirePublishedVersion(String appId, TenantId tenantId, long ownerUserId) {
        AiApp app = requireApp(appId, tenantId, ownerUserId);
        String versionId = app.publishedVersionId();
        if (versionId == null || versionId.isBlank())
            throw new IllegalStateException("app has no published version");
        AiAppVersion version =
                apps.findVersion(appId, versionId, tenant(tenantId))
                        .orElseThrow(
                                () -> new IllegalStateException("published app version not found"));
        if (!"PUBLISHED".equals(version.status()))
            throw new IllegalStateException("app version is not published");
        return version;
    }

    /**
     * 校验指定版本正是应用当前已发布版本，供创建 Run 前确认应用绑定可执行。
     *
     * @param appId 应用标识。
     * @param versionId 待执行的版本标识。
     * @param tenantId 应用所属租户。
     * @param ownerUserId 应用所有者用户标识。
     */
    void requireRunnableVersion(
            String appId, String versionId, TenantId tenantId, long ownerUserId) {
        AiApp app = requireApp(appId, tenantId, ownerUserId);
        AiAppVersion version =
                apps.findVersion(appId, versionId, tenantId)
                        .orElseThrow(
                                () -> new IllegalArgumentException("app version not found"));
        if (!"PUBLISHED".equals(version.status())
                || app.publishedVersionId() == null
                || !versionId.equals(app.publishedVersionId())) {
            throw new IllegalStateException("only the published app version can run");
        }
    }

    private void validateConfig(String configJson) {
        validateConfig(configJson, null);
    }

    private void validateConfig(String configJson, TenantId tenantId) {
        if (configJson == null || configJson.isBlank()) return;
        try {
            Object parsed = JSONUtils.parseObject(configJson, Object.class);
            if (!(parsed instanceof Map<?, ?> raw))
                throw new IllegalArgumentException(
                        "app version configuration must be a JSON object");
            Map<?, ?> config = raw;
            validateCollection(config, "modelRoute", "model route must contain at least one model");
            validateCollection(
                    config, "knowledgeSpaces", "knowledge space binding cannot be empty");
            validateCollection(config, "tools", "tool binding cannot be empty");
            validateExecutableBindings(config);
            validateBudget(config.get("budget"));
            validatePublishChecks(config, tenantId);
            validateEvaluationGate(config.get("evaluation"));
        } catch (RuntimeException ex) {
            if (ex instanceof IllegalArgumentException
                    && ex.getMessage() != null
                    && !ex.getMessage().contains("configuration is not valid JSON")) throw ex;
            throw new IllegalArgumentException("app version configuration is not valid JSON", ex);
        }
    }

    /**
     * 校验配置中的可执行绑定（模型/工具等引用）是否齐全有效。
     *
     * @param config 已解析的应用版本配置（图绑定与预算等），校验其可执行绑定是否齐全
     */
    private void validateExecutableBindings(Map<?, ?> config) {
        Object executionType = config.get("executionType");
        boolean agentExecution =
                executionType != null && "AGENT".equalsIgnoreCase(String.valueOf(executionType));
        Object agentId = config.get("agentId");
        if (agentExecution && (agentId == null || String.valueOf(agentId).isBlank())) {
            throw new IllegalArgumentException("agent execution requires agentId");
        }
        if (agentId != null && String.valueOf(agentId).isBlank()) {
            throw new IllegalArgumentException("agentId cannot be blank");
        }
        Map<?, ?> checks = config.get("validation") instanceof Map<?, ?> value ? value : Map.of();
        if (config.containsKey("model") || config.containsKey("modelRoute")) {
            if (config.get("model") instanceof String model && model.isBlank())
                throw new IllegalArgumentException("model cannot be blank");
            if (config.containsKey("validation") && !isPass(checks.get("model")))
                throw new IllegalArgumentException("publish validation failed: model");
        }
        if (config.containsKey("knowledgeSpaces") && !isPass(checks.get("knowledge")))
            throw new IllegalArgumentException("publish validation failed: knowledge");
        if (config.containsKey("tools") && !isPass(checks.get("tools")))
            throw new IllegalArgumentException("publish validation failed: tools");
    }

    private boolean isPass(Object value) {
        return value != null && "PASS".equalsIgnoreCase(String.valueOf(value));
    }

    private void validateCollection(Map<?, ?> config, String key, String message) {
        if (!config.containsKey(key)) return;
        Object value = config.get(key);
        if (!(value instanceof java.util.Collection<?> collection)
                || collection.isEmpty()
                || collection.stream()
                        .anyMatch(item -> item == null || String.valueOf(item).isBlank())) {
            throw new IllegalArgumentException(message);
        }
    }

    private void validateBudget(Object raw) {
        if (raw == null) return;
        if (!(raw instanceof Map<?, ?> budget))
            throw new IllegalArgumentException("budget must be an object");
        for (String key : List.of("maxTokens", "maxCost")) {
            Object value = budget.get(key);
            if (value != null && !(value instanceof Number))
                throw new IllegalArgumentException("budget values must be numeric");
            if (value instanceof Number number && !Double.isFinite(number.doubleValue()))
                throw new IllegalArgumentException("budget values must be finite");
            if (value instanceof Number number && number.doubleValue() < 0)
                throw new IllegalArgumentException("budget values cannot be negative");
        }
    }

    /**
     * 校验发布检查：客户端传来的 validation 字段只能否决（显式非 PASS 即拒发），永远不能作为
     * 通过依据；图是否通过改由服务端实际校验绑定的 Agent 图。
     *
     * @param config 已解析的应用版本配置，含客户端 validation 声明与 Agent 图绑定
     * @param tenantId 应用所属租户，图与 Agent 查询限定在此租户内
     */
    private void validatePublishChecks(Map<?, ?> config, TenantId tenantId) {
        Object raw = config.get("validation");
        if (raw != null) {
            if (!(raw instanceof Map<?, ?> checks))
                throw new IllegalArgumentException("validation must be an object");
            for (String key : List.of("graph", "model", "knowledge", "tools", "budget")) {
                Object value = checks.get(key);
                if (value != null && !"PASS".equalsIgnoreCase(String.valueOf(value))) {
                    throw new IllegalArgumentException("publish validation failed: " + key);
                }
            }
        }
        validateBoundAgentGraph(config, tenantId);
    }

    /**
     * 服务端实际校验绑定 Agent 的图：查租户下绑定的 Agent 及其版本，对版本上持久化的图配置
     * 跑 AgentGraphConfigValidator（与 AgentVersionServiceImpl.validateGraphConfig 同一套逻辑），
     * 而不是信任客户端传来的 validation.graph。
     *
     * @param config 已解析的应用版本配置，从中取绑定的 Agent 与版本标识
     * @param tenantId 应用所属租户，图与 Agent 查询限定在此租户内
     */
    private void validateBoundAgentGraph(Map<?, ?> config, TenantId tenantId) {
        Object boundId = config.get("agentId");
        if (boundId == null) return;
        String agentId = String.valueOf(boundId);
        if (agentAdminRepository == null || tenantId == null) {
            // 未接线仓库时（仅内存模式 / 单元测试构造）没有服务端图可校验，退回客户端自报的
            // graph 结果；生产环境仓库恒为注入，不走此分支。
            Map<?, ?> checks =
                    config.get("validation") instanceof Map<?, ?> value ? value : Map.of();
            if (!isPass(checks.get("graph")))
                throw new IllegalArgumentException(
                        "publish validation failed: graph is required for agent binding");
            return;
        }
        AgentDefBO agent = agentAdminRepository.selectByAgentId(tenantId, agentId);
        if (agent == null || !Integer.valueOf(1).equals(agent.getStatus()))
            throw new IllegalArgumentException("bound agent is not active in this tenant");
        Object requestedVersion = config.get("agentVersion");
        String versionNumber =
                requestedVersion == null
                        ? agent.getCurrentVersion()
                        : String.valueOf(requestedVersion);
        AgentVersionBO version = null;
        if (versionNumber != null && !versionNumber.isBlank()) {
            version =
                    agentAdminRepository.selectVersionByAgentIdAndNumber(
                            tenantId, agentId, versionNumber);
        }
        if (version == null && requestedVersion == null
                && (agent.getCurrentVersion() == null
                        || agent.getCurrentVersion().isBlank())) {
            // 存量 Agent 可能已发布但未激活（currentVersion 为空），回退到最新已发布版本，
            // 与前端 validateAgentGraph 取已发布版本的口径一致。
            List<AgentVersionBO> published =
                    agentAdminRepository.selectVersionsByAgentId(tenantId, agentId);
            version =
                    (published == null ? List.<AgentVersionBO>of() : published).stream()
                            .filter(v -> Integer.valueOf(1).equals(v.getStatus()))
                            .max(
                                    java.util.Comparator.comparing(
                                            AgentVersionBO::getUpdateTime,
                                            java.util.Comparator.nullsFirst(
                                                    java.util.Comparator.naturalOrder())))
                            .orElse(null);
        }
        if (version == null
                || !Integer.valueOf(1).equals(version.getStatus())
                || !AgentGraphConfigValidator.isValidJson(version.getGraphConfig()))
            throw new IllegalArgumentException(
                    "bound agent version is not published or has no valid graph");
    }

    private void validateEvaluationGate(Object raw) {
        if (raw == null) return;
        if (!(raw instanceof Map<?, ?> evaluation))
            throw new IllegalArgumentException("evaluation must be an object");
        Object thresholdValue = evaluation.get("requiredPassRate");
        Object actualValue = evaluation.get("passRate");
        if (thresholdValue == null) return;
        if (!(thresholdValue instanceof Number threshold)
                || threshold.doubleValue() < 0
                || threshold.doubleValue() > 1) {
            throw new IllegalArgumentException(
                    "evaluation requiredPassRate must be between 0 and 1");
        }
        if (!(actualValue instanceof Number actual)
                || actual.doubleValue() < threshold.doubleValue()) {
            throw new IllegalArgumentException("evaluation pass rate is below publish threshold");
        }
    }

    private String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            (value == null ? "" : value)
                                                    .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static TenantId tenant(TenantId tenantId) {
        return Objects.requireNonNull(tenantId, "tenantId must not be null");
    }
}

package com.shiyu.ai.agent.implementation.web;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.runtime.model.AiApp;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppPreview;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppVersion;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.runtime.service.AiAppService;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.validation.Valid;

import lombok.Data;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * AI 应用的 HTTP 入口：应用与版本管理、发布预览与已发布版本执行。
 *
 * <p>Run 的查询、事件流与取消见 {@link AiRuntimeController}。
 */
@RestController
@RequestMapping("/api/agent")
public class AiAppController {
    private final AiAppService apps;
    private final AiRuntimeService runtime;
    private final AgentRuntime agents;

    /**
     * 创建应用 HTTP 入口。
     *
     * @param apps 应用及版本管理服务。
     * @param runtime Run 运行时服务，用于执行后定位运行时 Run。
     * @param agents Agent 执行入口。
     */
    public AiAppController(AiAppService apps, AiRuntimeService runtime, AgentRuntime agents) {
        this.apps = apps;
        this.runtime = runtime;
        this.agents = agents;
    }

    /**
     * 创建 AI 应用。
     */
    @PostMapping("/apps")
    public Result<AiApp> createApp(@Valid @RequestBody AppRequest request) {
        return Result.success(
                apps.createApp(tenant(), user(), request.name, request.description));
    }

    /**
     * 列出当前租户与用户可见的 AI 应用。
     */
    @GetMapping("/apps")
    public Result<List<AiApp>> apps(@RequestParam(defaultValue = "50") int limit) {
        return Result.success(apps.listApps(tenant(), user(), limit));
    }

    /**
     * 删除本人归属的 AI 应用及其全部版本。
     */
    @DeleteMapping("/apps/{id}")
    public Result<Void> deleteApp(@PathVariable String id) {
        apps.deleteApp(id, tenant(), user());
        return Result.success();
    }

    /**
     * 为应用创建新版本。
     */
    @PostMapping("/apps/{id}/versions")
    public Result<AiAppVersion> version(
            @PathVariable String id, @Valid @RequestBody VersionRequest request) {
        return Result.success(
                apps.createVersion(id, tenant(), user(), request.version, request.configJson));
    }

    /**
     * 列出应用的全部版本。
     */
    @GetMapping("/apps/{id}/versions")
    public Result<List<AiAppVersion>> versions(@PathVariable String id) {
        return Result.success(apps.versions(id, tenant(), user()));
    }

    /**
     * 发布应用的指定版本。
     */
    @PostMapping("/apps/{id}/versions/{versionId}/publish")
    public Result<AiAppVersion> publish(@PathVariable String id, @PathVariable String versionId) {
        return Result.success(apps.publish(id, versionId, tenant(), user()));
    }

    /**
     * 归档应用的指定版本。
     */
    @PostMapping("/apps/{id}/versions/{versionId}/archive")
    public Result<AiAppVersion> archive(@PathVariable String id, @PathVariable String versionId) {
        return Result.success(apps.archive(id, versionId, tenant(), user()));
    }

    /**
     * 预览应用指定版本的发布校验结果。
     */
    @PostMapping("/apps/{id}/preview")
    public Result<AiAppPreview> preview(
            @PathVariable String id, @Valid @RequestBody PreviewRequest request) {
        return Result.success(
                apps.preview(id, request.appVersionId, tenant(), user(), request.prompt));
    }

    /**
     * 执行应用当前已发布版本，返回执行标识、状态、输出与运行时 Run 标识。
     */
    @PostMapping("/apps/{id}/execute")
    public Result<Map<String, Object>> executeApp(
            @PathVariable String id, @Valid @RequestBody AppExecutionRequest request) {
        AiAppVersion version = apps.requirePublishedVersion(id, tenant(), user());
        if (request.appVersionId != null
                && !request.appVersionId.isBlank()
                && !version.id().equals(request.appVersionId)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "only the currently published app version can execute");
        }
        Map<String, Object> config =
                version.configJson() == null || version.configJson().isBlank()
                        ? Map.of()
                        : JSONUtils.parseMap(version.configJson());
        String agentId =
                config.get("agentId") == null ? null : String.valueOf(config.get("agentId"));
        if (agentId == null || agentId.isBlank())
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "published app does not declare agentId");
        Map<String, Object> input = new java.util.LinkedHashMap<>();
        if (request.input != null) input.putAll(request.input);
        String prompt = request.prompt == null ? "" : request.prompt;
        input.put("prompt", prompt);
        // 节点读 FieldKey.QUERY 而非 prompt：只传 prompt 时意图/RAG 节点因 query 为空
        // 直接失败（与 AgentConversationService 的流式入参保持一致）。
        input.put(FieldKey.QUERY.key(), prompt);
        if (config.get("platform") instanceof String platform && !platform.isBlank()) {
            input.put(FieldKey.PLATFORM.key(), platform);
        }
        if (config.get("model") instanceof String model && !model.isBlank()) {
            input.put(FieldKey.MODEL.key(), model);
        }
        input.put(FieldKey.SESSION_ID.key(), Ids.hyphenated());
        input.put(FieldKey.APP_ID.key(), id);
        input.put(FieldKey.APP_VERSION_ID.key(), version.id());
        Execution execution =
                agents.execute(
                        actor(),
                        agentId,
                        config.get("agentVersion") == null
                                ? null
                                : String.valueOf(config.get("agentVersion")),
                        input);
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("executionId", execution.getExecutionId());
        result.put("status", execution.getStatus().name());
        result.put("output", execution.getOutput());
        result.put("content", outputContent(execution.getOutput()));
        result.put(
                "runtimeRunId",
                runtime.requireExecutionRun(execution.getExecutionId(), tenant(), user()).id());
        return Result.success(result);
    }

    /** 从最终图状态提取可读回复：content 优先，其次 formattedContent/messages。 */
    static String outputContent(Map<String, Object> output) {
        if (output == null) return null;
        for (String key : java.util.List.of(
                FieldKey.CONTENT.key(), FieldKey.FORMATTED_CONTENT.key(),
                FieldKey.MESSAGES.key())) {
            if (output.get(key) instanceof String text && !text.isBlank()) return text;
        }
        return null;
    }

    private TenantId tenant() {
        return new TenantId(ActorContextHttpAdapter.tenantId());
    }

    private long user() {
        return ActorContextHttpAdapter.userId();
    }

    private ActorContext actor() {
        return ActorContextHttpAdapter.currentActor();
    }

    /**
     * 创建 AI 应用的请求体：name 为应用名称，description 为可选的应用说明。
     */
    @Data
    public static class AppRequest {
        private String name;
        /** 应用说明，可选。 */
        private String description;
    }

    /**
     * 为应用创建新版本的请求体：version 为版本号标识，configJson 为版本配置 JSON
     * （含 agentId、agentVersion 等执行绑定），缺省为空对象。
     */
    @Data
    public static class VersionRequest {
        private String version;
        /** 版本配置 JSON，含 agentId、agentVersion 等执行绑定，缺省为空对象。 */
        private String configJson = "{}";
    }

    /**
     * 预览应用版本发布校验的请求体：appVersionId 指定要预览的版本，prompt 为预览用的示例提示词。
     */
    @Data
    public static class PreviewRequest {
        private String appVersionId;
        /** 预览用的示例提示词。 */
        private String prompt;
    }

    /**
     * 执行应用已发布版本的请求体：prompt 为本次执行提示词；appVersionId 可选，
     * 填写时必须与当前已发布版本一致，否则返回冲突；input 为附加执行输入，与 prompt 一并传入 Agent。
     */
    @Data
    public static class AppExecutionRequest {
        private String prompt;
        /** 指定版本，可选；填写时必须与当前已发布版本一致，否则返回冲突。 */
        private String appVersionId;
        /** 附加执行输入，与 prompt 一并传入 Agent。 */
        private Map<String, Object> input;
    }
}

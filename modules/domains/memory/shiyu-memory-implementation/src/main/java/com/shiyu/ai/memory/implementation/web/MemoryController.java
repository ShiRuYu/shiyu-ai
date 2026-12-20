package com.shiyu.ai.memory.implementation.web;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalResult;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalTrace;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemorySemanticIndex;
import com.shiyu.ai.memory.implementation.domain.magma.service.MagmaMemoryService;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.*;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

/**
 * MAGMA 记忆的 HTTP 入口（/api/memory）：写入、检索、确认、撤销、取代、
 * 关系查询、检索追踪与索引重建。租户与请求方取自登录上下文；非平台管理员
 * 只能操作主体为本人（USER 或 STUDENT 加本人标识）的事件，索引重建需
 * memory:admin 权限。
 */
@Tag(name = "MAGMA Memory Platform")
@RestController
@RequestMapping("/api/memory")
public class MemoryController {
    /**
     * 记忆领域服务，写入、检索与治理都经它完成。
     */
    private final MagmaMemoryService memory;
    /**
     * 语义索引，仅供管理员重建入口调用。
     */
    private final MemorySemanticIndex index;

    /**
     * 注入记忆服务与语义索引。
     *
     * @param memory 记忆领域服务
     * @param index 语义索引
     */
    public MemoryController(MagmaMemoryService memory, MemorySemanticIndex index) {
        this.memory = memory;
        this.index = index;
    }

    /**
     * POST /api/memory/events：写入一条记忆事件。先校验请求主体为本人
     * （平台管理员不限），租户取登录上下文；初始状态由 confirmationPolicy
     * 与 confidence 决定。
     *
     * @param request 事件主体、内容、发生时间、来源、置信度、重要度与确认策略
     * @return 已入库事件，含标识与初始状态
     */
    @PostMapping("/events")
    public Result<MemoryEvent> ingest(@Valid @RequestBody EventRequest request) {
        enforceSubject(request.subjectType, request.subjectId);
        return Result.success(
                memory.ingest(
                        new IngestMemoryCommand(
                                tenant(),
                                request.namespace,
                                request.subjectType,
                                request.subjectId,
                                request.eventType,
                                request.content,
                                request.occurredAt,
                                request.sourceType,
                                request.sourceId,
                                request.attributes,
                                request.confidence,
                                request.importance,
                                request.confirmationPolicy)));
    }

    /**
     * POST /api/memory/query：检索记忆，返回路径与本次追踪标识。graphTypes 为空
     * 默认四图全选；maxDepth、maxNodes、maxTokens 先夹到 0~8、1~500、1~20000，
     * 最终预算以 MemoryQuery 归一化为准（节点上限 200、token 上限 16000）。
     * 先校验请求主体为本人（平台管理员不限）。
     *
     * @param request 查询文本、主体、图类型、时间窗与预算
     * @return 检索路径与追踪标识
     */
    @PostMapping("/query")
    public Result<MemoryRetrievalResult> query(@Valid @RequestBody QueryRequest request) {
        enforceSubject(request.subjectType, request.subjectId);
        Set<GraphType> graphs =
                request.graphTypes == null || request.graphTypes.isEmpty()
                        ? Set.of(
                                GraphType.TEMPORAL,
                                GraphType.SEMANTIC,
                                GraphType.CAUSAL,
                                GraphType.ENTITY)
                        : request.graphTypes;
        return Result.success(
                memory.retrieveWithTrace(
                        new MemoryQuery(
                                tenant(),
                                request.namespace,
                                request.subjectType,
                                request.subjectId,
                                request.text,
                                graphs,
                                request.from,
                                request.to,
                                Math.min(Math.max(request.maxDepth, 0), 8),
                                Math.min(Math.max(request.maxNodes, 1), 500),
                                Math.min(Math.max(request.maxTokens, 1), 20_000),
                                request.intent)));
    }

    /**
     * POST /api/memory/events/{id}/confirm：确认事件生效，置为 ACTIVE。
     * 先校验事件存在、请求方可读且主体为本人（平台管理员不限）。
     *
     * @param id 事件标识
     * @return 空成功结果
     */
    @PostMapping("/events/{id}/confirm")
    public Result<Void> confirm(@PathVariable String id) {
        enforceEventSubject(memory.requireAccessibleEvent(tenant(), id, null, requesterSubjectId()));
        memory.confirm(tenant(), id, null, requesterSubjectId());
        return Result.success();
    }

    /**
     * POST /api/memory/events/{id}/revoke：撤销事件，置为 REVOKED 并停用其关系边、
     * 删除语义向量。先校验事件存在、请求方可读且主体为本人（平台管理员不限）。
     *
     * @param id 事件标识
     * @return 空成功结果
     */
    @PostMapping("/events/{id}/revoke")
    public Result<Void> revoke(@PathVariable String id) {
        enforceEventSubject(memory.requireAccessibleEvent(tenant(), id, null, requesterSubjectId()));
        memory.revoke(tenant(), id, null, requesterSubjectId());
        return Result.success();
    }

    /**
     * POST /api/memory/events/{id}/supersede：用请求体中的新事件取代指定事件，
     * 旧事件置为 SUPERSEDED 并停用其关系边、删除语义向量。新旧事件主体都须
     * 为本人（平台管理员不限）。
     *
     * @param id 被取代的旧事件标识
     * @param request 新事件主体、内容、发生时间、来源、置信度、重要度与确认策略
     * @return 新入库的事件
     */
    @PostMapping("/events/{id}/supersede")
    public Result<MemoryEvent> supersede(
            @PathVariable String id, @Valid @RequestBody EventRequest request) {
        enforceEventSubject(memory.requireAccessibleEvent(tenant(), id, null, requesterSubjectId()));
        enforceSubject(request.subjectType, request.subjectId);
        return Result.success(
                memory.supersede(
                        tenant(),
                        id,
                        new IngestMemoryCommand(
                                tenant(),
                                request.namespace,
                                request.subjectType,
                                request.subjectId,
                                request.eventType,
                                request.content,
                                request.occurredAt,
                                request.sourceType,
                                request.sourceId,
                                request.attributes,
                                request.confidence,
                                request.importance,
                                request.confirmationPolicy),
                        null,
                        requesterSubjectId()));
    }

    /**
     * GET /api/memory/events/{id}/relations：查事件在指定图类型下的启用关系边，
     * 源或目标为该事件均算，按置信度倒序。先校验事件存在、请求方可读且主体
     * 为本人（平台管理员不限）。
     *
     * @param id 事件标识
     * @param graphType 图类型（TEMPORAL、SEMANTIC、CAUSAL、ENTITY）
     * @param limit 最多返回边数，默认 50，最终归一化到 1~200
     * @return 关系边列表；无边时为空列表
     */
    @GetMapping("/events/{id}/relations")
    public Result<List<MemoryEdge>> relations(
            @PathVariable String id,
            @RequestParam GraphType graphType,
            @RequestParam(defaultValue = "50") int limit) {
        enforceEventSubject(memory.requireAccessibleEvent(tenant(), id, null, requesterSubjectId()));
        return Result.success(
                memory.relations(tenant(), id, graphType, limit, null, requesterSubjectId()));
    }

    /**
     * GET /api/memory/retrieval-traces/{traceId}：查检索追踪。平台管理员不限主体；
     * 普通用户以 USER 加本人标识校验追踪涉及的事件均可读。
     *
     * @param traceId 追踪标识
     * @return 追踪记录，含锚点、图权重、关系路径、被过滤与结果事件标识
     */
    @GetMapping("/retrieval-traces/{traceId}")
    public Result<MemoryRetrievalTrace> trace(@PathVariable String traceId) {
        long user = ActorContextHttpAdapter.userId();
        String subjectType = ActorContextHttpAdapter.platformAdmin() ? null : "USER";
        String subjectId = ActorContextHttpAdapter.platformAdmin() ? null : String.valueOf(user);
        return Result.success(memory.trace(tenant(), traceId, subjectType, subjectId));
    }

    /**
     * POST /api/memory/admin/indexes/rebuild：以事件表为准重建当前租户指定
     * 命名空间的语义索引，并清理残留向量。需 memory:admin 权限。
     *
     * @param namespace 要重建的命名空间
     * @return 空成功结果
     */
    @SaCheckPermission("memory:admin")
    @PostMapping("/admin/indexes/rebuild")
    public Result<Void> rebuild(@RequestParam String namespace) {
        index.rebuild(tenant(), namespace);
        return Result.success();
    }

    private TenantId tenant() {
        return ActorContextHttpAdapter.currentActor().tenantId();
    }

    /**
     * Web 层只用用户标识认请求方：USER/STUDENT 是事件侧的区分，同一用户标识
     * 同时拥有两种主体，因此主体类型传 null（不限类型），由策略按标识比对。
     */
    private String requesterSubjectId() {
        return String.valueOf(ActorContextHttpAdapter.userId());
    }

    private void enforceSubject(String subjectType, String subjectId) {
        long user = ActorContextHttpAdapter.userId();
        if (!ActorContextHttpAdapter.platformAdmin()
                && (!("USER".equalsIgnoreCase(subjectType)
                                || "STUDENT".equalsIgnoreCase(subjectType))
                        || !String.valueOf(user).equals(subjectId))) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "subject access denied");
        }
    }

    private void enforceEventSubject(MemoryEvent event) {
        enforceSubject(event.subjectType(), event.subjectId());
    }

    /**
     * 写入或取代事件的请求体。confidence、importance 默认 0.5，confirmationPolicy
     * 默认 REQUIRED（先落候选等待确认）；occurredAt 为空时由命令层取当前时间，
     * attributes 为空时按空 Map 处理。
     */
    @Data
    public static class EventRequest {
        /** 记忆命名空间，不能为空。 */
        @NotBlank(message = "namespace is required")
        private String namespace;
        /**
         * 主体类型（USER 或 STUDENT）；非平台管理员须为本人。
         */
        @NotBlank(message = "subjectType is required")
        private String subjectType;
        /**
         * 主体标识；非平台管理员须为本人标识。
         */
        @NotBlank(message = "subjectId is required")
        private String subjectId;
        /**
         * 事件类型。
         */
        @NotBlank(message = "eventType is required")
        private String eventType;
        /**
         * 事件内容，参与语义索引与关键词召回。
         */
        @NotBlank(message = "content is required")
        private String content;
        /**
         * 事件发生时间；为空时取当前时间。
         */
        private java.time.Instant occurredAt;
        /**
         * 来源类型，参与访问策略判定。
         */
        private String sourceType;
        /**
         * 来源标识，参与访问策略判定。
         */
        private String sourceId;
        /**
         * 扩展属性；整理时读取其中的 causedByEventId（导致本事件的原因事件标识，
         * 旧键 causesEventId 兼容读取）建因果边。
         */
        private java.util.Map<String, Object> attributes;
        /**
         * 置信度 0~1，默认 0.5；AUTO 策略下决定是否直接生效。
         */
        @DecimalMin(value = "0.0", message = "confidence must be between 0 and 1")
        @DecimalMax(value = "1.0", message = "confidence must be between 0 and 1")
        private double confidence = 0.5;
        /**
         * 重要度 0~1，默认 0.5。
         */
        @DecimalMin(value = "0.0", message = "importance must be between 0 and 1")
        @DecimalMax(value = "1.0", message = "importance must be between 0 and 1")
        private double importance = 0.5;
        /**
         * 确认策略，默认 REQUIRED（先落候选等待确认）。
         */
        private ConfirmationPolicy confirmationPolicy = ConfirmationPolicy.REQUIRED;
    }

    /**
     * 检索请求体。graphTypes 为空默认四图全选，intent 为空按查询文本推断；
     * 预算默认深度 2、节点 20、token 2000。
     */
    @Data
    public static class QueryRequest {
        /** 记忆命名空间，不能为空。 */
        @NotBlank(message = "namespace is required")
        private String namespace;
        /**
         * 主体类型（USER 或 STUDENT）；非平台管理员须为本人，
         * 同时作为请求方类型参与可读性判定。
         */
        @NotBlank(message = "subjectType is required")
        private String subjectType;
        /**
         * 主体标识；非平台管理员须为本人标识，同时作为请求方标识参与可读性判定。
         */
        @NotBlank(message = "subjectId is required")
        private String subjectId;
        /**
         * 查询文本，不能为空。
         */
        @NotBlank(message = "text is required")
        private String text;
        /**
         * 参与图扩展的图类型；为空默认四图全选。
         */
        private Set<GraphType> graphTypes;
        /**
         * 发生时间下界（含）；为空不限。
         */
        private java.time.Instant from;
        /**
         * 发生时间上界（含）；为空不限。
         */
        private java.time.Instant to;
        /**
         * 图扩展最大深度，默认 2。
         */
        private int maxDepth = 2;
        /**
         * 最多返回节点数，默认 20。
         */
        private int maxNodes = 20;
        /**
         * 返回内容的 token 预算，默认 2000。
         */
        private int maxTokens = 2000;
        /**
         * 查询意图，决定各图权重；为空按查询文本推断。
         */
        private MemoryQueryIntent intent;
    }
}

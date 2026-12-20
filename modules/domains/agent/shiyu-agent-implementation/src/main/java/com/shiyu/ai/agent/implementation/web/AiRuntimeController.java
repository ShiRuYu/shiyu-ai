package com.shiyu.ai.agent.implementation.web;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunContext;
import com.shiyu.ai.agent.contract.runtime.AiRunEvent;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.contract.runtime.AiRunSource;
import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.validation.Valid;

import lombok.Data;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * AI Run 的 HTTP 入口：Run 启动与查询、事件流、轨迹、提示词快照与取消。
 *
 * <p>应用与版本管理见 {@link AiAppController}。
 */
@RestController
@RequestMapping("/api/agent")
public class AiRuntimeController {
    private final AiRuntimeService runtime;
    private final AgentRuntime agents;

    /**
     * 创建 Run HTTP 入口。
     *
     * @param runtime Run 运行时服务。
     * @param agents Agent 执行入口，用于取消与终态对账。
     */
    public AiRuntimeController(AiRuntimeService runtime, AgentRuntime agents) {
        this.runtime = runtime;
        this.agents = agents;
    }

    /**
     * 启动一次 AI Run：以当前租户与用户为归属，把应用/会话/生成等上下文与模型、提示词一并登记为运行记录。
     *
     * @param request 启动参数，含来源、模型、提示词及可选的上下文标识。
     * @return 新建的 Run 记录。
     */
    @PostMapping("/runs")
    public Result<AiRun> startRun(@Valid @RequestBody RunRequest request) {
        AiRunContext context =
                new AiRunContext(
                        tenant(),
                        user(),
                        request.appId,
                        request.appVersionId,
                        request.conversationId,
                        request.generationId,
                        request.executionId,
                        request.traceId,
                        request.attributes);
        return Result.success(
                runtime.startRun(
                        context,
                        request.sourceType,
                        request.sourceId,
                        request.model,
                        request.prompt));
    }

    /**
     * 查询单个 Run，仅限当前租户下本人归属的记录，他人或不存在时抛错。
     *
     * @param id Run 标识。
     * @return Run 记录。
     */
    @GetMapping("/runs/{id}")
    public Result<AiRun> run(@PathVariable String id) {
        return Result.success(runtime.requireRun(id, tenant(), user()));
    }

    /**
     * 列出当前租户下本人最近的 Run 记录。
     *
     * @param limit 返回条数上限，默认 50。
     * @return Run 列表，按服务层顺序返回。
     */
    @GetMapping("/runs")
    public Result<List<AiRun>> runs(@RequestParam(defaultValue = "50") int limit) {
        return Result.success(runtime.listRuns(tenant(), user(), limit));
   }

   /**
    * 按生成标识订阅 Run 事件流（SSE）：先校验该生成对应的 Run 归属当前租户与用户，游标取 afterSeq 与 Last-Event-ID 的较大值以便断线续传。
    *
    * @param generationId 生成标识。
    * @param afterSeq 起始事件序号（不含），默认 0。
    * @param follow 是否持续跟随新事件，默认 false（只回放已有事件）。
    * @param waitMs 跟随模式最长等待毫秒数，实际钳制在 1000~120000。
    * @param lastEventId 断线续传的最后事件序号，可为空。
    * @return SSE 事件流，事件 id 为序号、event 为事件类型名，跟随模式下无新事件时发心跳注释。
    */
    @GetMapping(
            value = "/generations/{generationId}/runtime-events",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
   public Flux<org.springframework.http.codec.ServerSentEvent<AiRunEvent>> generationEvents(
           @PathVariable String generationId,
            @RequestParam(defaultValue = "0") long afterSeq,
            @RequestParam(defaultValue = "false") boolean follow,
            @RequestParam(defaultValue = "30000") int waitMs,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        long cursor = afterSeq;
        if (lastEventId != null && !lastEventId.isBlank())
            try {
                cursor = Math.max(cursor, Long.parseLong(lastEventId));
            } catch (NumberFormatException ignored) {
                // Last-Event-ID 畸形时忽略该头、沿用 afterSeq 游标，属预期容错。
            }
        AiRun run = runtime.requireGenerationRun(generationId, tenant(), user());
        return eventStream(run, cursor, follow, waitMs, actor());
    }

    /**
     * 订阅指定 Run 的事件流（SSE），归属校验与游标续传规则同按生成订阅。
     *
     * @param id Run 标识。
     * @param afterSeq 起始事件序号（不含），默认 0。
     * @param limit 单次回放事件条数上限，默认 500。
     * @param follow 是否持续跟随新事件，默认 false。
     * @param waitMs 跟随模式最长等待毫秒数，实际钳制在 1000~120000。
     * @param lastEventId 断线续传的最后事件序号，可为空。
     * @return SSE 事件流，终态事件后结束跟随。
     */
    @GetMapping(value = "/runs/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<org.springframework.http.codec.ServerSentEvent<AiRunEvent>> events(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") long afterSeq,
            @RequestParam(defaultValue = "500") int limit,
            @RequestParam(defaultValue = "false") boolean follow,
            @RequestParam(defaultValue = "30000") int waitMs,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        long cursor = afterSeq;
        if (lastEventId != null && !lastEventId.isBlank())
            try {
                cursor = Math.max(cursor, Long.parseLong(lastEventId));
            } catch (NumberFormatException ignored) {
                // Last-Event-ID 畸形时忽略该头、沿用 afterSeq 游标，属预期容错。
            }
        AiRun run = runtime.requireRun(id, tenant(), user());
        return eventStream(run, cursor, follow, waitMs, limit, actor());
    }

    /**
     * 以 JSON 形式回放指定 Run 的历史事件（非流式），仅限本人归属记录。
     *
     * @param id Run 标识。
     * @param afterSeq 起始事件序号（不含），默认 0。
     * @param limit 返回条数上限，默认 500。
     * @return 事件列表。
     */
    @GetMapping(value = "/runs/{id}/event-history", produces = MediaType.APPLICATION_JSON_VALUE)
    public Result<List<AiRunEvent>> eventHistory(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") long afterSeq,
            @RequestParam(defaultValue = "500") int limit) {
        return Result.success(runtime.events(id, tenant(), user(), afterSeq, limit));
    }

    /**
     * 查询 Run 的完整轨迹事件（自序号 0 起至多 5000 条），仅限本人归属记录。
     *
     * @param id Run 标识。
     * @return 轨迹事件列表。
     */
    @GetMapping("/runs/{id}/trajectory")
    public Result<List<AiRunEvent>> trajectory(@PathVariable String id) {
        return Result.success(runtime.events(id, tenant(), user(), 0, 5000));
    }

    /**
     * 查询 Run 的提示词快照摘要：提示词哈希、令牌数、用量估算与模型，不返回提示词原文。仅限本人归属记录。
     *
     * @param id Run 标识。
     * @return 含 runId、promptHash、promptTokens、estimatedUsage、model 的映射，缺失值以空串填充。
     */
    @GetMapping("/runs/{id}/prompt-snapshot")
    public Result<Map<String, Object>> promptSnapshot(@PathVariable String id) {
        AiRun run = runtime.requireRun(id, tenant(), user());
        return Result.success(
                Map.of(
                        "runId",
                        run.id(),
                        "promptHash",
                        run.promptHash() == null ? "" : run.promptHash(),
                        "promptTokens",
                        run.promptTokens(),
                        "estimatedUsage",
                        run.estimatedUsage(),
                        "model",
                        run.model() == null ? "" : run.model()));
    }

    /**
     * 取消 Run：已终态直接返回原记录；有关联执行时先取消执行并对账终态，再把 Run 置为已取消。仅限本人归属记录。
     *
     * @param id Run 标识。
     * @return 取消后的 Run 记录（或对账得到的终态记录）。
     */
    @PostMapping("/runs/{id}/cancel")
    public Result<AiRun> cancel(@PathVariable String id) {
        return Result.success(cancelRun(runtime.requireRun(id, tenant(), user())));
    }

    private AiRun cancelRun(AiRun run) {
        if (run.status() == AiRunStatus.COMPLETED || run.status() == AiRunStatus.FAILED
                || run.status() == AiRunStatus.CANCELLED) {
            return run;
        }
        if (run.executionId() != null && !run.executionId().isBlank()) {
            try {
                Execution cancelled = agents.cancel(actor(), run.executionId());
                if (cancelled.getStatus() != ExecutionStatus.CANCELLED) {
                    return runtime.requireRun(run.id(), tenant(), user());
                }
            } catch (IllegalStateException alreadyFinished) {
                var status = agents.getStatus(actor(), run.executionId());
                if (status == ExecutionStatus.COMPLETED
                        || status == ExecutionStatus.FAILED
                        || status == ExecutionStatus.CANCELLED) {
                    return runtime.requireRun(run.id(), tenant(), user());
                }
                throw alreadyFinished;
            }
        }
        return runtime.finish(run.id(), tenant(), user(), AiRunStatus.CANCELLED,
                "CLIENT_CANCELLED");
    }

    private Flux<org.springframework.http.codec.ServerSentEvent<AiRunEvent>> eventStream(
            AiRun run, long afterSeq, boolean follow, int waitMs, ActorContext actor) {
        return eventStream(run, afterSeq, follow, waitMs, 1000, actor);
    }

    private Flux<org.springframework.http.codec.ServerSentEvent<AiRunEvent>> eventStream(
            AiRun run, long afterSeq, boolean follow, int waitMs, int limit, ActorContext actor) {
        reconcileExecutionTerminal(run, actor);
        AtomicLong cursor = new AtomicLong(Math.max(0, afterSeq));
        TenantId runTenant = run.tenantId();
        long ownerUserId = run.ownerUserId().value();
        Flux<org.springframework.http.codec.ServerSentEvent<AiRunEvent>> poll =
                Flux.interval(Duration.ZERO, Duration.ofMillis(500))
                        .concatMap(
                                tick ->
                                        Flux.defer(
                                                () -> {
                                                    reconcileExecutionTerminal(run, actor);
                                                    List<AiRunEvent> events =
                                                            TenantScope.withTenant(
                                                                    runTenant,
                                                                    () ->
                                                                            runtime.events(
                                                                                    run.id(),
                                                                                    runTenant,
                                                                                    ownerUserId,
                                                                                    cursor.get(),
                                                                                    limit));
                                                    if (events.isEmpty()) {
                                                        return Flux.just(
                                                                org.springframework.http.codec
                                                                        .ServerSentEvent
                                                                        .<AiRunEvent>builder()
                                                                        .comment("heartbeat")
                                                                        .build());
                                                    }
                                                    return Flux.fromIterable(events)
                                                            .map(
                                                                    event -> {
                                                                        cursor.accumulateAndGet(
                                                                                event.seq(),
                                                                                Math::max);
                                                                        return org.springframework
                                                                                .http.codec
                                                                                .ServerSentEvent
                                                                                .<AiRunEvent>
                                                                                        builder(
                                                                                                event)
                                                                                .id(
                                                                                        Long
                                                                                                .toString(
                                                                                                        event
                                                                                                                .seq()))
                                                                                .event(
                                                                                        event.type()
                                                                                                .name())
                                                                                .build();
                                                                    });
                                                }));
        if (!follow)
            return Flux.fromIterable(
                            TenantScope.withTenant(
                                    runTenant,
                                    () ->
                                            runtime.events(
                                                    run.id(),
                                                    runTenant,
                                                    ownerUserId,
                                                    afterSeq,
                                                    limit)))
                    .map(
                            event ->
                                    org.springframework.http.codec.ServerSentEvent
                                            .<AiRunEvent>builder(event)
                                            .id(Long.toString(event.seq()))
                                            .event(event.type().name())
                                            .build());
        return poll.takeUntil(event -> event.data() != null && isTerminal(event.data().type()))
                .take(Duration.ofMillis(Math.max(1000, Math.min(waitMs, 120000))));
    }

    private void reconcileExecutionTerminal(AiRun run, ActorContext actor) {
        if (run.executionId() == null || run.executionId().isBlank()) return;
        Execution execution = agents.getExecution(actor, run.executionId());
        if (execution == null || !execution.getStatus().isTerminal()) return;
        AiRun currentRun = runtime.requireRun(run.id(), run.tenantId(), run.ownerUserId().value());
        if (currentRun.status() == AiRunStatus.COMPLETED
                || currentRun.status() == AiRunStatus.FAILED
                || currentRun.status() == AiRunStatus.CANCELLED) return;
        AiRunStatus status = execution.getStatus() == ExecutionStatus.COMPLETED
                ? AiRunStatus.COMPLETED
                : execution.getStatus() == ExecutionStatus.CANCELLED
                        ? AiRunStatus.CANCELLED
                        : AiRunStatus.FAILED;
        String errorCode = status == AiRunStatus.FAILED
                ? "AGENT_EXECUTION_FAILED"
                : status == AiRunStatus.CANCELLED ? "CLIENT_CANCELLED" : null;
        AiRunEventType type = status == AiRunStatus.COMPLETED
                ? AiRunEventType.RUN_COMPLETED
                : status == AiRunStatus.CANCELLED
                        ? AiRunEventType.RUN_CANCELLED
                        : AiRunEventType.RUN_FAILED;
        try {
            TenantScope.withTenant(run.tenantId(), () -> {
                AiRun finished = runtime.finish(
                        run.id(), run.tenantId(), run.ownerUserId().value(), status, errorCode);
                if (finished.status() != status) {
                    throw new IllegalStateException("execution and runtime terminal states differ");
                }
                return finished;
            });
        } catch (RuntimeException failure) {
            org.slf4j.LoggerFactory.getLogger(AiRuntimeController.class).warn(
                    "恢复 Agent 运行终态失败: runId={}, executionId={}",
                    run.id(),
                    run.executionId(),
                    failure);
        }
    }

    private boolean isTerminal(AiRunEventType type) {
        return type == AiRunEventType.RUN_COMPLETED
                || type == AiRunEventType.RUN_FAILED
                || type == AiRunEventType.RUN_CANCELLED;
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
     * 启动 AI Run 的请求体：租户与用户由登录上下文注入，不在此传入；其余字段用于把 Run 关联到应用、会话与生成过程。
     */
    @Data
    public static class RunRequest {
        /**
         * 应用标识，Run 归属的应用。
         */
        private String appId;
        /**
         * 应用版本标识，Run 归属的应用版本。
         */
        private String appVersionId;
        /**
         * Run 来源类型，默认 API 调用。
         */
        private AiRunSource sourceType = AiRunSource.API;
        /**
         * 来源业务标识，如触发本次运行的业务对象 ID。
         */
        private String sourceId;
        /**
         * 所属会话标识。
         */
        private String conversationId;
        /**
         * 所属生成标识，事件流可按此订阅。
         */
        private String generationId;
        /**
         * 关联的 Agent 执行标识，取消与终态对账时据此联动。
         */
        private String executionId;
        /**
         * 链路追踪标识。
         */
        private String traceId;
        /**
         * 本次运行使用的模型标识。
         */
        private String model;
        /**
         * 本次运行的提示词原文，服务端保存其哈希与令牌估算。
         */
        private String prompt;
        /**
         * 附加上下文属性（键值对），随 Run 上下文保存。
         */
        private Map<String, String> attributes;
    }


}

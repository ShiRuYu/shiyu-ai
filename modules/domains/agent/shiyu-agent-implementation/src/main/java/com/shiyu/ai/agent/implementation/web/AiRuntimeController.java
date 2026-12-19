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
     * 执行 AI Runtime 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param runs 用于完成本次业务处理的 runs 参数。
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
     * 查询 AI Runtime 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param id 用于定位目标业务对象的标识。
     */
    @GetMapping("/runs/{id}")
    public Result<AiRun> run(@PathVariable String id) {
        return Result.success(runtime.requireRun(id, tenant(), user()));
    }

    /**
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param runs 用于完成本次业务处理的 runs 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @GetMapping("/runs")
    public Result<List<AiRun>> runs(@RequestParam(defaultValue = "50") int limit) {
        return Result.success(runtime.listRuns(tenant(), user(), limit));
   }

   /**
    * {@code generationEvents} 执行当前类型定义的业务操作。
     *
     * @param generationId 参数值，用于执行当前操作。
     * @param afterSeq 参数值，用于执行当前操作。
     * @param follow 参数值，用于执行当前操作。
     * @param waitMs 参数值，用于执行当前操作。
     * @param lastEventId 参数值，用于执行当前操作。
     *
    * @return 返回当前操作产生的结果。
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
            }
        AiRun run = runtime.requireGenerationRun(generationId, tenant(), user());
        return eventStream(run, cursor, follow, waitMs, actor());
    }

    /**
     * {@code events} 执行当前类型定义的业务操作。
     *
     * @param id 参数值，用于执行当前操作。
     * @param afterSeq 参数值，用于执行当前操作。
     * @param limit 参数值，用于执行当前操作。
     * @param follow 参数值，用于执行当前操作。
     * @param waitMs 参数值，用于执行当前操作。
     * @param lastEventId 参数值，用于执行当前操作。
     *
     * @return 返回当前操作产生的结果。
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
            }
        AiRun run = runtime.requireRun(id, tenant(), user());
        return eventStream(run, cursor, follow, waitMs, limit, actor());
    }

    /**
     * {@code eventHistory} 执行当前类型定义的业务操作。
     *
     * @param id 参数值，用于执行当前操作。
     * @param afterSeq 参数值，用于执行当前操作。
     * @param limit 参数值，用于执行当前操作。
     *
     * @return 返回当前操作产生的结果。
     */
    @GetMapping(value = "/runs/{id}/event-history", produces = MediaType.APPLICATION_JSON_VALUE)
    public Result<List<AiRunEvent>> eventHistory(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") long afterSeq,
            @RequestParam(defaultValue = "500") int limit) {
        return Result.success(runtime.events(id, tenant(), user(), afterSeq, limit));
    }

    /**
     * 查询 AI Runtime 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param trajectory 用于完成本次业务处理的 trajectory 参数。
     */
    @GetMapping("/runs/{id}/trajectory")
    public Result<List<AiRunEvent>> trajectory(@PathVariable String id) {
        return Result.success(runtime.events(id, tenant(), user(), 0, 5000));
    }

    /**
     * 查询 AI Runtime 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param snapshot 用于完成本次业务处理的 snapshot 参数。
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
     * 执行 AI Runtime 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param cancel 用于完成本次业务处理的 cancel 参数。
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
                    "恢复 Agent 运行终态失败: runIdPresent={}, executionIdPresent={}, errorType={}",
                    run.id() != null,
                    run.executionId() != null,
                    failure.getClass().getSimpleName());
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
     * 封装 运行 操作所需的请求条件和输入数据。
     */
    @Data
    public static class RunRequest {
        private String appId;
        /**
         * appVersionId 属性，保存当前对象中的业务数据或协作依赖。
         */
        private String appVersionId;
        /**
         * 来源类型，表示当前对象中的对应属性。
         */
        private AiRunSource sourceType = AiRunSource.API;
        /**
         * 来源标识，表示当前对象中的对应属性。
         */
        private String sourceId;
        /**
         * conversationId 属性，保存当前对象中的业务数据或协作依赖。
         */
        private String conversationId;
        /**
         * 生成标识，表示当前对象中的对应属性。
         */
        private String generationId;
        /**
         * 执行标识，表示当前对象中的对应属性。
         */
        private String executionId;
        /**
         * traceId 属性，保存当前对象中的业务数据或协作依赖。
         */
        private String traceId;
        /**
         * model 属性，保存当前对象中的业务数据或协作依赖。
         */
        private String model;
        /**
         * 提示词，表示当前对象中的对应属性。
         */
        private String prompt;
        /**
         * attributes 属性，保存当前对象中的业务数据或协作依赖。
         */
        private Map<String, String> attributes;
    }


}

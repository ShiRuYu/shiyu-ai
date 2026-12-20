package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunEvent;
import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.application.GenerationRunner;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;

import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 生成 REST 接口（/api/conversation/generations）：以 SSE 推送生成事件流、取消
 * 运行中的生成。所有操作按当前登录租户与用户隔离。
 *
 * <p>装配了 Agent runtime 时事件来自 runtime 运行记录并投影为生成事件，否则读
 * 生成事件表。
 */
@RestController
@RequestMapping("/api/conversation/generations")
public class GenerationController {
    /** 生成仓储，用于查询生成状态与事件。 */
    private final GenerationRepository generations;
    /** Agent runtime 端口，可为空表示事件改读生成事件表。 */
    private final AiRuntimePort runtime;
    private final GenerationRunner runner;
    private final com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository conversations;

    /**
     * 创建仅依赖生成仓库的兼容控制器，运行时、生成执行器和会话仓库保持未配置。
     *
     * @param generations 用于查询生成状态和事件的仓库
     */
    public GenerationController(GenerationRepository generations) {
        this(generations, null, null, null);
    }

    public GenerationController(
            GenerationRepository generations,
            AiRuntimePort runtime,
            GenerationRunner runner) {
        this(generations, runtime, runner, null);
    }

    @Autowired
    public GenerationController(
            GenerationRepository generations,
            AiRuntimePort runtime,
            GenerationRunner runner,
            com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository conversations) {
        this.generations = generations;
        this.runtime = runtime;
        this.runner = runner;
        this.conversations = conversations;
    }

    /**
     * 以 SSE 推送生成事件（序号为事件 id、类型为事件名）：从游标之后至多 1000 条。
     * follow 时每 500ms 轮询 runtime 新事件、无事件发心跳注释，遇终态事件结束，
     * 总时长钳制在 1 到 120 秒；未装配 runtime 时只返回已落库事件、不跟随。
     *
     * @param id 生成标识
     * @param afterSeq 起始游标，只推送序号大于它的事件，默认 -1
     * @param follow 是否持续跟随新事件，默认 false
     * @param waitMs 跟随最长等待毫秒，默认 30000
     * @param lastEventId 断线重连的 Last-Event-ID，与 afterSeq 取较大者
     * @return 生成事件 SSE 流
     */
    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @ApiResponse(responseCode = "200", description = "Each SSE data event is a GenerationEvent",
            content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                    schema = @Schema(implementation = GenerationEvent.class)))
    public Flux<ServerSentEvent<GenerationEvent>> stream(
            @PathVariable String id,
            @RequestParam(defaultValue = "-1") int afterSeq,
            @RequestParam(defaultValue = "false") boolean follow,
            @RequestParam(defaultValue = "30000") int waitMs,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        generations
                .find(id, tenant(), user())
                .orElseThrow(() -> new IllegalArgumentException("generation not found"));
        int cursor = afterSeq;
        if (lastEventId != null && !lastEventId.isBlank()) {
            try {
                cursor = Math.max(cursor, Integer.parseInt(lastEventId));
            } catch (NumberFormatException ignored) {
            }
        }
        if (runtime != null) {
            AiRun run = runtime.requireGenerationRun(id, tenant(), user());
            return runtimeEventStream(run, cursor, follow, waitMs);
        }
        TenantId tenantId = tenant();
        int eventCursor = cursor;
        return Flux.fromIterable(
                        TenantScope.withTenant(
                                tenantId, () -> generations.listEvents(id, tenantId, user(), eventCursor, 1000)))
                .map(
                        e ->
                                ServerSentEvent.<GenerationEvent>builder()
                                        .id(String.valueOf(e.sequence()))
                                        .event(e.type().name())
                                        .data(e)
                                        .build());
    }

    private Flux<ServerSentEvent<GenerationEvent>> runtimeEventStream(
            AiRun run, long afterSeq, boolean follow, int waitMs) {
        TenantId tenantId = tenant();
        long ownerUserId = user();
        if (!follow) {
            return Flux.fromIterable(
                            TenantScope.withTenant(
                                    tenantId,
                                    () ->
                                            runtime.events(
                                                    run.id(),
                                                    tenantId,
                                                    ownerUserId,
                                                    afterSeq,
                                                    1000)))
                    .map(this::projectRuntimeEvent)
                    .map(this::sse);
        }
        AtomicLong cursor = new AtomicLong(Math.max(-1, afterSeq));
        return Flux.interval(Duration.ZERO, Duration.ofMillis(500))
                .concatMap(
                        tick ->
                                Flux.defer(
                                        () -> {
                                            List<com.shiyu.ai.agent.contract.runtime.AiRunEvent>
                                                    events =
                                                            TenantScope.withTenant(
                                                                    tenantId,
                                                                    () ->
                                                                            runtime.events(
                                                                                    run.id(),
                                                                                    tenantId,
                                                                                    ownerUserId,
                                                                                    cursor.get(),
                                                                                    1000));
                                            if (events.isEmpty())
                                                return Flux.just(
                                                        ServerSentEvent.<GenerationEvent>builder()
                                                                .comment("heartbeat")
                                                                .build());
                                            return Flux.fromIterable(events)
                                                    .map(
                                                            event -> {
                                                                cursor.accumulateAndGet(
                                                                        event.seq(), Math::max);
                                                                return sse(
                                                                        projectRuntimeEvent(event));
                                                            });
                                        }))
                .takeUntil(event -> event.data() != null && isTerminal(event.data().type()))
                .take(Duration.ofMillis(Math.max(1000, Math.min(waitMs, 120000))));
    }

    private ServerSentEvent<GenerationEvent> sse(GenerationEvent event) {
        return ServerSentEvent.<GenerationEvent>builder()
                .id(String.valueOf(event.sequence()))
                .event(event.type().name())
                .data(event)
                .build();
    }

    private boolean isTerminal(GenerationEventType type) {
        return type == GenerationEventType.COMPLETED
                || type == GenerationEventType.FAILED
                || type == GenerationEventType.CANCELLED;
    }

    /**
     * 取消运行中的生成：先以乐观锁落 CANCELLED 终态（并发修改返回 409），再停本机
     * 模型流并触发终态后处理；已是终态时幂等成功，未运行（CREATED）返回 409。
     *
     * @param id 生成标识
     * @return 空结果
     */
    @PostMapping("/{id}/cancel")
    public Result<Void> cancel(@PathVariable String id) {
        GenerationRun g =
                generations
                        .find(id, tenant(), user())
                        .orElseThrow(() -> new IllegalArgumentException("generation not found"));
        if (g.status() == GenerationStatus.COMPLETED
                || g.status() == GenerationStatus.CANCELLED
                || g.status() == GenerationStatus.FAILED) return Result.success();
        if (g.status() != GenerationStatus.RUNNING) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "generation is not running");
        }
        GenerationRun cancelled =
                new GenerationRun(
                        g.id(),
                        g.conversationId(),
                        g.inputMessageId(),
                        g.assistantMessageId(),
                        g.speakerId(),
                        g.platform(),
                        g.model(),
                        GenerationStatus.CANCELLED,
                        g.promptTokens(),
                        g.completionTokens(),
                        g.latencyMs(),
                        g.errorCode(),
                        g.lastEventSequence(),
                        true,
                        g.version() + 1,
                        g.createdAt(),
                        java.time.Instant.now());
        cancelled =
                new GenerationRun(
                        cancelled.id(), cancelled.conversationId(), cancelled.inputMessageId(),
                        cancelled.assistantMessageId(), cancelled.speakerId(), cancelled.platform(),
                        cancelled.model(), cancelled.status(), cancelled.promptTokens(),
                        cancelled.completionTokens(), cancelled.latencyMs(), cancelled.errorCode(),
                        generations.nextEventSequence(id, tenant(), user()), cancelled.cancelRequested(),
                        cancelled.version(), cancelled.createdAt(), cancelled.updatedAt(),
                        cancelled.runtimeRunId());
        if (conversations == null
                || conversations.transitionRunningGeneration(
                                cancelled, g.version(), user(), java.util.List.of()) != 1)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "generation was modified");
        if (runner != null) {
            runner.cancel(id);
            runner.processTerminalPostProcessing(id);
        }
        return Result.success();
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

    private GenerationEvent projectRuntimeEvent(AiRunEvent event) {
        GenerationEventType type =
                switch (event.type()) {
                    case RUN_STARTED -> GenerationEventType.STARTED;
                    case MODEL_BLOCK_STARTED -> GenerationEventType.BLOCK_STARTED;
                    case MODEL_DELTA -> GenerationEventType.DELTA;
                    case MODEL_REASONING_DELTA -> GenerationEventType.REASONING_DELTA;
                    case MODEL_TOOL_CALL_DELTA -> GenerationEventType.TOOL_CALL;
                    case MODEL_BLOCK_COMPLETED -> GenerationEventType.BLOCK_COMPLETED;
                    case MODEL_COMPLETED -> GenerationEventType.BLOCK_COMPLETED;
                    case MODEL_USAGE -> GenerationEventType.USAGE;
                    case RUN_COMPLETED -> GenerationEventType.COMPLETED;
                    case RUN_CANCELLED -> GenerationEventType.CANCELLED;
                    case RUN_FAILED -> GenerationEventType.FAILED;
                    case TURN_STARTED,
                            TURN_COMPLETED,
                            STEP_STARTED,
                            STEP_COMPLETED,
                            PROMPT_ASSEMBLED,
                            RETRIEVAL_STARTED,
                            RETRIEVAL_COMPLETED,
                            MODEL_STARTED,
                            TOOL_REQUESTED,
                            TOOL_APPROVAL_REQUIRED,
                            TOOL_APPROVAL_DECIDED,
                            TOOL_COMPLETED,
                            MEMORY_READ,
                            MEMORY_WRITE -> GenerationEventType.METADATA;
                };
        String generationId =
                event.generationId() == null || event.generationId().isBlank()
                        ? event.runId()
                        : event.generationId();
        return new GenerationEvent(
                generationId,
                (int) Math.min(Integer.MAX_VALUE, event.seq()),
                type,
                event.payload(),
                event.createdAt());
    }
}

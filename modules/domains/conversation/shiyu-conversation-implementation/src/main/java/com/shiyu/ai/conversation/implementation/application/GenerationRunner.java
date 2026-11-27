package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.conversation.contract.api.GenerationAdmission;
import com.shiyu.ai.conversation.contract.api.GenerationUsageSink;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEventType;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 编排 生成 所属应用流程的输入、协作和业务结果。
 *
 * <p>本类只保留启动编排与运行注册：输入准备、runtime 链接、配额心跳、流事件处理与终态收尾分别由
 * {@link GenerationInputPreparer}、{@link GenerationRuntimeLinker}、
 * {@link GenerationReservationHeartbeat}、{@link GenerationStreamProcessor} 与
 * {@link GenerationFinisher} 承担，共享的单次运行状态放在 {@link GenerationExecutionContext}。
 */
@Service
public class GenerationRunner {
    /**
     * chatEngine 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final ChatEngine chatEngine;
    /**
     * generations 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final GenerationRepository generations;
    /**
     * conversations 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final ConversationRepository conversations;
    /**
     * usageSink 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final GenerationUsageSink usageSink;
    /**
     * admission 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final GenerationAdmission admission;
    /**
     * runtime 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final AiRuntimePort runtime;
    private final GenerationPostProcessingService postProcessing;
    private final ScheduledExecutorService scheduler;
    /**
     * 提示词服务，表示当前对象中的对应属性。
     */
    private final ConversationPromptService promptService;
    private final GenerationInputPreparer inputPreparer;
    private final GenerationRuntimeLinker runtimeLinker;
    private final GenerationStreamProcessor streamProcessor;
    private final GenerationFinisher finisher;
    private final ConcurrentMap<String, GenerationExecution> activeExecutions =
            new ConcurrentHashMap<>();

    /**
     * 执行 生成 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param chatEngine 用于完成本次业务处理的 chatEngine 参数。
     * @param generations 用于完成本次业务处理的 generations 参数。
     * @param conversations 用于完成本次业务处理的 conversations 参数。
     */
    public GenerationRunner(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations) {
        this(
                chatEngine,
                generations,
                conversations,
                new GenerationUsageSink() {},
                new GenerationAdmission() {},
                null,
                null,
                null,
                null);
    }

    /**
     * 执行 生成 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param chatEngine 用于完成本次业务处理的 chatEngine 参数。
     * @param generations 用于完成本次业务处理的 generations 参数。
     * @param conversations 用于完成本次业务处理的 conversations 参数。
     * @param usageSink 用于完成本次业务处理的 usageSink 参数。
     */
    public GenerationRunner(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations,
            GenerationUsageSink usageSink) {
        this(
                chatEngine,
                generations,
                conversations,
                usageSink,
                new GenerationAdmission() {},
                null,
                null,
                null,
                null);
    }

    /**
     * 执行 生成 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param chatEngine 用于完成本次业务处理的 chatEngine 参数。
     * @param generations 用于完成本次业务处理的 generations 参数。
     * @param conversations 用于完成本次业务处理的 conversations 参数。
     * @param usageSink 用于完成本次业务处理的 usageSink 参数。
     * @param admission 用于完成本次业务处理的 admission 参数。
     */
    public GenerationRunner(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations,
            GenerationUsageSink usageSink,
            GenerationAdmission admission) {
        this(chatEngine, generations, conversations, usageSink, admission, null, null, null, null);
    }

    /**
     * 执行 生成 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param chatEngine 用于完成本次业务处理的 chatEngine 参数。
     * @param generations 用于完成本次业务处理的 generations 参数。
     * @param conversations 用于完成本次业务处理的 conversations 参数。
     * @param usageSink 用于完成本次业务处理的 usageSink 参数。
     * @param admission 用于完成本次业务处理的 admission 参数。
     * @param runtime 用于完成本次业务处理的 runtime 参数。
     */
    public GenerationRunner(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations,
            GenerationUsageSink usageSink,
            GenerationAdmission admission,
            AiRuntimePort runtime) {
        this(chatEngine, generations, conversations, usageSink, admission, runtime, null, null, null);
    }

    /**
     * 执行 生成 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param chatEngine 用于完成本次业务处理的 chatEngine 参数。
     * @param generations 用于完成本次业务处理的 generations 参数。
     * @param conversations 用于完成本次业务处理的 conversations 参数。
     * @param usageSink 用于完成本次业务处理的 usageSink 参数。
     * @param admission 用于完成本次业务处理的 admission 参数。
     * @param runtime 用于完成本次业务处理的 runtime 参数。
     * @param promptService 用于完成本次业务处理的 promptService 参数。
     */
    public GenerationRunner(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations,
            GenerationUsageSink usageSink,
            GenerationAdmission admission,
            AiRuntimePort runtime,
            ConversationPromptService promptService) {
        this(
                chatEngine,
                generations,
                conversations,
                usageSink,
                admission,
                runtime,
                promptService,
                null,
                null);
    }

    public GenerationRunner(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations,
            GenerationUsageSink usageSink,
            GenerationAdmission admission,
            AiRuntimePort runtime,
            ConversationPromptService promptService,
            GenerationPostProcessingService postProcessing) {
        this(
                chatEngine,
                generations,
                conversations,
                usageSink,
                admission,
                runtime,
                promptService,
                postProcessing,
                null);
    }

    @Autowired
    public GenerationRunner(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations,
            GenerationUsageSink usageSink,
            GenerationAdmission admission,
            AiRuntimePort runtime,
            ConversationPromptService promptService,
            GenerationPostProcessingService postProcessing,
            @org.springframework.beans.factory.annotation.Qualifier("scheduledExecutorService")
                    ScheduledExecutorService scheduler) {
        this.chatEngine = chatEngine;
        this.generations = generations;
        this.conversations = conversations;
        this.usageSink = usageSink == null ? new GenerationUsageSink() {} : usageSink;
        this.admission = admission == null ? new GenerationAdmission() {} : admission;
        this.runtime = runtime;
        this.postProcessing = postProcessing;
        this.scheduler = scheduler;
        this.promptService =
                promptService == null ? new ConversationPromptService(null) : promptService;
        this.inputPreparer = new GenerationInputPreparer(conversations, this.promptService);
        this.runtimeLinker = new GenerationRuntimeLinker(generations, runtime);
        this.finisher =
                new GenerationFinisher(
                        generations, conversations, this.usageSink, this.admission, postProcessing);
        this.streamProcessor = new GenerationStreamProcessor(generations, runtime, finisher);
    }

    /**
     * 执行 生成 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param created 用于完成本次业务处理的 created 参数。
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     */
    public void start(GenerationRun created, TenantId tenantId, long ownerUserId) {
        Objects.requireNonNull(tenantId, "tenantId");
        long tenantValue = tenantId.value();
        ActorContext actor = new ActorContext(tenantId, new UserId(ownerUserId), false);
        GenerationInputPreparer.PreparedGeneration prepared =
                inputPreparer.prepare(created, tenantId, ownerUserId);
        GenerationExecution execution = new GenerationExecution();
        if (activeExecutions.putIfAbsent(created.id(), execution) != null) {
            throw new IllegalStateException("generation is already running");
        }
        GenerationRun running = created.transition(GenerationStatus.RUNNING);
        GenerationExecutionContext context =
                new GenerationExecutionContext(
                        generations, runtime, running, tenantValue, ownerUserId);
        AtomicBoolean startPersisted = new AtomicBoolean();
        AtomicBoolean reservationLostBeforeStart = new AtomicBoolean();
        GenerationReservationHeartbeat heartbeat =
                new GenerationReservationHeartbeat(admission, actor, scheduler);
        try {
            admission.reserve(actor, created, prepared.estimatedPromptTokens());
            execution.attachReservationHeartbeat(
                    heartbeat.attach(
                            execution,
                            context::currentRun,
                            startPersisted,
                            reservationLostBeforeStart,
                            () ->
                                    finisher.finishProviderTerminal(
                                            context,
                                            GenerationStatus.FAILED,
                                            "QUOTA_RESERVATION_EXPIRED")));
        } catch (RuntimeException reserveFailure) {
            activeExecutions.remove(created.id(), execution);
            execution.stopReservationHeartbeat();
            throw reserveFailure;
        }
        if (generations.update(running, created.version()) != 1) {
            execution.stopReservationHeartbeat();
            activeExecutions.remove(created.id(), execution);
            // 按引用建立的预留可能与成功通过条件更新的启动请求共享。
            throw new IllegalStateException("generation is already running");
        }
        context.appendProjection(
                running, context.nextSequence(), GenerationEventType.STARTED, "{}");
        startPersisted.set(true);
        if (reservationLostBeforeStart.get()) {
            execution.cancel();
            finisher.finishProviderTerminal(
                    context, GenerationStatus.FAILED, "QUOTA_RESERVATION_EXPIRED");
            execution.stopReservationHeartbeat();
            activeExecutions.remove(created.id(), execution);
            return;
        }
        if (runtime != null) {
            try {
                GenerationRuntimeLinker.LinkOutcome outcome =
                        runtimeLinker.link(running, created, prepared, tenantId, ownerUserId);
                if (outcome instanceof GenerationRuntimeLinker.LinkOutcome.Terminated terminated) {
                    context.setCurrentRun(terminated.latest());
                    activeExecutions.remove(created.id(), execution);
                    return;
                }
                GenerationRuntimeLinker.LinkOutcome.Linked linked =
                        (GenerationRuntimeLinker.LinkOutcome.Linked) outcome;
                context.setCurrentRun(linked.traced());
                context.setRuntimeRun(linked.runtimeRun());
            } catch (RuntimeException runtimeFailure) {
                activeExecutions.remove(created.id(), execution);
                try {
                    finisher.finishFailure(context, runtimeFailure);
                } finally {
                    execution.stopReservationHeartbeat();
                }
                return;
            }
        }
        if (execution.isCancelled()) {
            execution.stopReservationHeartbeat();
            activeExecutions.remove(created.id(), execution);
            return;
        }
        StringBuilder answer = new StringBuilder();
        try {
            Flux<ChatResponse> stream =
                    chatEngine.stream(
                            ChatRequest.builder()
                                    .platform(created.platform())
                                    .model(created.model())
                                    .tenantId(tenantValue)
                                    .userId(ownerUserId)
                                    .generationRunId(created.id())
                                    .messages(prepared.messages())
                                    .build());
            if (stream == null) throw new IllegalStateException("chat engine returned no stream");
            Disposable subscription =
                    stream.doFinally(ignored -> activeExecutions.remove(created.id(), execution))
                            .subscribe(
                                    value -> streamProcessor.onEvent(value, context, answer),
                                    error -> {
                                        try {
                                            finisher.finishFailure(context, error);
                                        } finally {
                                            execution.stopReservationHeartbeat();
                                        }
                                    },
                                    () -> {
                                        try {
                                            finisher.finishSuccess(context, answer.toString());
                                        } finally {
                                            execution.stopReservationHeartbeat();
                                        }
                                    });
            execution.attach(subscription);
        } catch (Throwable error) {
            activeExecutions.remove(created.id(), execution);
            try {
                finisher.finishFailure(context, error);
            } finally {
                execution.stopReservationHeartbeat();
            }
        }
    }

    /** 控制器完成终态转换后，处理排队的配额及用量清理。 */
    public void processTerminalPostProcessing(String generationId) {
        if (postProcessing != null) postProcessing.processGeneration(generationId);
    }

    /** 取消正在运行的 Provider 流。持久化终态由调用方负责。 */
    public void cancel(String generationId) {
        GenerationExecution execution = activeExecutions.get(generationId);
        if (execution != null) execution.cancel();
    }
}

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
 * 启动一次已创建的生成并驱动其流式执行直至终态，维护本机活跃运行注册表。
 *
 * <p>本类只保留启动编排与运行注册：输入准备、runtime 链接、配额心跳、流事件处理与终态收尾分别由
 * {@link GenerationInputPreparer}、{@link GenerationRuntimeLinker}、
 * {@link GenerationReservationHeartbeat}、{@link GenerationStreamProcessor} 与
 * {@link GenerationFinisher} 承担，共享的单次运行状态放在 {@link GenerationExecutionContext}。
 */
@Service
public class GenerationRunner {
    /** 模型聊天引擎，负责流式生成。 */
    private final ChatEngine chatEngine;
    /** 生成仓储，负责生成记录与事件落库。 */
    private final GenerationRepository generations;
    /** 会话仓储，负责消息与活跃叶维护。 */
    private final ConversationRepository conversations;
    /** 用量汇聚端口，终态时记录实际用量。 */
    private final GenerationUsageSink usageSink;
    /** 配额准入端口，启动前预留、运行中续期。 */
    private final GenerationAdmission admission;
    /** Agent runtime 端口，可为空表示不链接 runtime 运行记录。 */
    private final AiRuntimePort runtime;
    private final GenerationPostProcessingService postProcessing;
    private final ScheduledExecutorService scheduler;
    /** 提示词组装服务，启动前据此准备模型输入。 */
    private final ConversationPromptService promptService;
    private final GenerationInputPreparer inputPreparer;
    private final GenerationRuntimeLinker runtimeLinker;
    private final GenerationStreamProcessor streamProcessor;
    private final GenerationFinisher finisher;
    private final ConcurrentMap<String, GenerationExecution> activeExecutions =
            new ConcurrentHashMap<>();

    /**
     * 正式构造器：全部协作方在此一次组装，是本类唯一的装配点。
     *
     * <p>输入准备、runtime 链接、流处理与终态收尾四个协作者为包内组件，不单独注册为 Bean，
     * 在此按依赖顺序手动组装；用量与准入为空时回退为空操作实现，提示词服务为空时回退为
     * 无上下文的默认组装。测试与手工装配请用 {@link #builder}，不要再加伸缩构造器。
     *
     * @param chatEngine 模型聊天引擎，负责流式生成
     * @param generations 生成仓储，负责生成记录与事件落库
     * @param conversations 会话仓储，负责消息与活跃叶维护
     * @param usageSink 用量汇聚端口，可为空表示不记录用量
     * @param admission 配额准入端口，可为空表示不做配额预留
     * @param runtime Agent runtime 端口，可为空表示不链接 runtime 运行记录
     * @param promptService 提示词组装服务，可为空表示使用默认组装
     * @param postProcessing 终态后处理服务，可为空表示无后处理
     * @param scheduler 配额心跳调度器，可为空表示不启动续租心跳
     */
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
     * 创建测试与手工装配用的构建器；未设置的可选协作方与正式构造器的空值回退一致。
     *
     * @param chatEngine 模型聊天引擎
     * @param generations 生成仓储
     * @param conversations 会话仓储
     * @return 预置必填协作方的构建器
     */
    public static Builder builder(
            ChatEngine chatEngine,
            GenerationRepository generations,
            ConversationRepository conversations) {
        return new Builder(chatEngine, generations, conversations);
    }

    /** {@link GenerationRunner} 的构建器，仅供测试与手工装配，生产装配走正式构造器注入。 */
    public static final class Builder {
        private final ChatEngine chatEngine;
        private final GenerationRepository generations;
        private final ConversationRepository conversations;
        private GenerationUsageSink usageSink;
        private GenerationAdmission admission;
        private AiRuntimePort runtime;
        private ConversationPromptService promptService;
        private GenerationPostProcessingService postProcessing;
        private ScheduledExecutorService scheduler;

        private Builder(
                ChatEngine chatEngine,
                GenerationRepository generations,
                ConversationRepository conversations) {
            this.chatEngine = chatEngine;
            this.generations = generations;
            this.conversations = conversations;
        }

        /** 设置用量汇聚端口。 */
        public Builder usageSink(GenerationUsageSink usageSink) {
            this.usageSink = usageSink;
            return this;
        }

        /** 设置配额准入端口。 */
        public Builder admission(GenerationAdmission admission) {
            this.admission = admission;
            return this;
        }

        /** 设置 Agent runtime 端口。 */
        public Builder runtime(AiRuntimePort runtime) {
            this.runtime = runtime;
            return this;
        }

        /** 设置提示词组装服务。 */
        public Builder promptService(ConversationPromptService promptService) {
            this.promptService = promptService;
            return this;
        }

        /** 设置终态后处理服务。 */
        public Builder postProcessing(GenerationPostProcessingService postProcessing) {
            this.postProcessing = postProcessing;
            return this;
        }

        /** 设置配额心跳调度器。 */
        public Builder scheduler(ScheduledExecutorService scheduler) {
            this.scheduler = scheduler;
            return this;
        }

        /** 按已设置的协作方组装运行器，未设置项走正式构造器的空值回退。 */
        public GenerationRunner build() {
            return new GenerationRunner(
                    chatEngine,
                    generations,
                    conversations,
                    usageSink,
                    admission,
                    runtime,
                    promptService,
                    postProcessing,
                    scheduler);
        }
    }

    /**
     * 启动一次生成：准备模型输入、预留配额并挂续期心跳、以乐观锁把记录推进到 RUNNING
     * 并落 STARTED 事件、链接 runtime 运行记录，最后订阅模型流异步推进至终态。
     *
     * <p>同一生成重复启动（本机已注册或版本推进失败）抛 IllegalStateException；配额预留
     * 失败时注销注册后原样抛出，由调用方回滚已创建的记录；启动落库前预留已丢失则直接
     * 以 QUOTA_RESERVATION_EXPIRED 落失败终态，不再调用模型。
     *
     * @param created 已创建（CREATED 状态）的生成记录
     * @param tenantId 生成所属租户
     * @param ownerUserId 会话所有者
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
            cleanup(created.id(), execution);
            throw reserveFailure;
        }
        if (generations.update(running, created.version()) != 1) {
            cleanup(created.id(), execution);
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
            cleanup(created.id(), execution);
            return;
        }
        if (runtime != null) {
            try {
                GenerationRuntimeLinker.LinkOutcome outcome =
                        runtimeLinker.link(running, created, prepared, tenantId, ownerUserId);
                if (outcome instanceof GenerationRuntimeLinker.LinkOutcome.Terminated terminated) {
                    context.setCurrentRun(terminated.latest());
                    // 终态已落定，心跳下次续租检查到非 RUNNING 会自停，此处只注销运行注册。
                    activeExecutions.remove(created.id(), execution);
                    return;
                }
                GenerationRuntimeLinker.LinkOutcome.Linked linked =
                        (GenerationRuntimeLinker.LinkOutcome.Linked) outcome;
                context.setCurrentRun(linked.traced());
                context.setRuntimeRun(linked.runtimeRun());
            } catch (RuntimeException runtimeFailure) {
                finishAndCleanup(
                        () -> finisher.finishFailure(context, runtimeFailure),
                        created.id(),
                        execution);
                return;
            }
        }
        if (execution.isCancelled()) {
            cleanup(created.id(), execution);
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
            finishAndCleanup(() -> finisher.finishFailure(context, error), created.id(), execution);
        }
    }

    /**
     * 注销运行注册并停止配额心跳；两步均为幂等操作，终态路径统一走此处避免漏清理。
     *
     * @param generationId 生成标识
     * @param execution 本次生成的执行句柄
     */
    private void cleanup(String generationId, GenerationExecution execution) {
        activeExecutions.remove(generationId, execution);
        execution.stopReservationHeartbeat();
    }

    /**
     * 先注销运行注册，再执行终态收尾，最后停止配额心跳；收尾抛错时心跳仍被停止。
     *
     * @param finish 终态收尾动作（失败结算与用量记录）
     * @param generationId 生成标识
     * @param execution 本次生成的执行句柄
     */
    private void finishAndCleanup(
            Runnable finish, String generationId, GenerationExecution execution) {
        activeExecutions.remove(generationId, execution);
        try {
            finish.run();
        } finally {
            execution.stopReservationHeartbeat();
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

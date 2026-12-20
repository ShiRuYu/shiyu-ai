package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.conversation.contract.api.GenerationAdmission;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 生成运行的配额预留心跳：按续期间隔续租，预留丢失时通知调用方。
 *
 * <p>启动落库前丢失预留只记标记（调用方随后按终态收尾）；启动落库后丢失预留则取消执行并触发终态收尾。
 * 配额存储瞬时错误不中断心跳，下次续租重试。
 */
@Slf4j
final class GenerationReservationHeartbeat {
    private final GenerationAdmission admission;
    private final ActorContext actor;
    private final ScheduledExecutorService scheduler;
    private final long renewalIntervalMillis;

    GenerationReservationHeartbeat(
            GenerationAdmission admission,
            ActorContext actor,
            ScheduledExecutorService scheduler) {
        this.admission = admission;
        this.actor = actor;
        this.scheduler = scheduler;
        this.renewalIntervalMillis = Math.max(1L, admission.renewalIntervalMillis());
    }

    /**
     * 启动心跳并返回定时任务（scheduler 为空时返回 null，调用方按原样挂到执行句柄上即可）。
     *
     * @param execution 本次生成的执行句柄。
     * @param currentRun 当前运行记录。
     * @param startPersisted 启动是否已落库。
     * @param reservationLostBeforeStart 启动落库前是否已丢失预留（由调用方读取）。
     * @param onReservationExpired 启动落库后预留丢失时的终态收尾动作。
     */
    ScheduledFuture<?> attach(
            GenerationExecution execution,
            Supplier<GenerationRun> currentRun,
            AtomicBoolean startPersisted,
            AtomicBoolean reservationLostBeforeStart,
            Runnable onReservationExpired) {
        if (scheduler == null) return null;
        return scheduler.scheduleWithFixedDelay(
                () -> {
                    GenerationRun run = null;
                    try {
                        run = currentRun.get();
                        if (execution.isCancelled() || run.status() != GenerationStatus.RUNNING) {
                            execution.stopReservationHeartbeat();
                            return;
                        }
                        if (!startPersisted.get()) {
                            if (!admission.renew(actor, run)) {
                                reservationLostBeforeStart.set(true);
                            }
                            return;
                        }
                        if (!admission.renew(actor, run)) {
                            execution.cancel();
                            onReservationExpired.run();
                            execution.stopReservationHeartbeat();
                        }
                    } catch (RuntimeException renewalFailure) {
                        // 配额存储发生瞬时错误时记录后在下次心跳重试，不让异常停摆定时任务。
                        log.warn(
                                "生成配额预留心跳续租失败 generationId={} conversationId={}"
                                        + " tenantId={}",
                                run == null ? null : run.id(),
                                run == null ? null : run.conversationId(),
                                actor == null || actor.tenantId() == null
                                        ? null
                                        : actor.tenantId().value(),
                                renewalFailure);
                    }
                },
                0,
                renewalIntervalMillis,
                TimeUnit.MILLISECONDS);
    }
}

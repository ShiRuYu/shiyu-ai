package com.shiyu.ai.agent.implementation.policy;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.lifecycle.AgentStateMachine;
import com.shiyu.ai.agent.contract.node.DefaultNodeExecutionPolicy;
import com.shiyu.ai.agent.contract.node.NodeExecutionPolicy;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 验证执行状态转换表、重试上限与不可重试异常、重试等待中断，以及超时预算与非正超时的直跑语义。
 */
class AgentPolicyCoverageTest {

    @Test
    void validatesAllExecutionStateTransitionsAndTerminalHelpers() {
        assertTrue(
                AgentStateMachine.canTransition(ExecutionStatus.PENDING, ExecutionStatus.RUNNING));
        assertTrue(
                AgentStateMachine.canTransition(ExecutionStatus.RUNNING, ExecutionStatus.PAUSED));
        assertTrue(
                AgentStateMachine.canTransition(ExecutionStatus.PAUSED, ExecutionStatus.CANCELLED));
        assertFalse(
                AgentStateMachine.canTransition(
                        ExecutionStatus.COMPLETED, ExecutionStatus.RUNNING));
        assertFalse(AgentStateMachine.canTransition(null, ExecutionStatus.RUNNING));
        assertDoesNotThrow(
                () ->
                        AgentStateMachine.transition(
                                ExecutionStatus.RUNNING, ExecutionStatus.COMPLETED));
        assertThrows(
                IllegalStateException.class,
                () ->
                        AgentStateMachine.transition(
                                ExecutionStatus.FAILED, ExecutionStatus.RUNNING));

        assertTrue(ExecutionStatus.COMPLETED.isTerminal());
        assertTrue(ExecutionStatus.RUNNING.canPause());
        assertTrue(ExecutionStatus.PAUSED.canResume());
        assertFalse(ExecutionStatus.PENDING.isTerminal());
        assertFalse(ExecutionStatus.PENDING.canPause());
        assertFalse(ExecutionStatus.RUNNING.canResume());
    }

    @Test
    void retriesTransientFailuresAndStopsAtTheConfiguredLimit() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        AtomicInteger attempts = new AtomicInteger();
        String value =
                policy.executeWithRetry(
                        () -> {
                            if (attempts.incrementAndGet() < 3)
                                throw new IllegalStateException("transient");
                            return "ok";
                        },
                        new NodeExecutionPolicy.RetrySettings(3, 0, 2D),
                        error -> true,
                        null);
        assertEquals("ok", value);
        assertEquals(3, attempts.get());

        AtomicInteger exhausted = new AtomicInteger();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        policy.executeWithRetry(
                                () -> {
                                    exhausted.incrementAndGet();
                                    throw new IllegalArgumentException("permanent");
                                },
                                new NodeExecutionPolicy.RetrySettings(1, 0, 2D),
                                error -> true,
                                null));
        assertEquals(2, exhausted.get());
    }

    @Test
    void nonRetryableFailureThrowsImmediatelyAndListenerSeesEachAttempt() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        List<String> events = new ArrayList<>();
        NodeExecutionPolicy.AttemptListener listener =
                new NodeExecutionPolicy.AttemptListener() {
                    @Override
                    public void onFailure(int attempt, int maxRetries, Exception error) {
                        events.add("failure:" + attempt);
                    }

                    @Override
                    public void onRetry(int attempt, int maxRetries, long delayMs) {
                        events.add("retry:" + attempt + ":" + delayMs);
                    }
                };
        AtomicInteger attempts = new AtomicInteger();
        String value =
                policy.executeWithRetry(
                        () -> {
                            if (attempts.incrementAndGet() < 3)
                                throw new IllegalStateException("transient");
                            return "ok";
                        },
                        NodeExecutionPolicy.RetrySettings.fixedInterval(5, 1),
                        error -> true,
                        listener);
        assertEquals("ok", value);
        assertEquals(List.of("failure:0", "retry:1:1", "failure:1", "retry:2:1"), events);

        events.clear();
        AtomicInteger nonRetryableAttempts = new AtomicInteger();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        policy.executeWithRetry(
                                () -> {
                                    nonRetryableAttempts.incrementAndGet();
                                    throw new IllegalArgumentException("fatal");
                                },
                                NodeExecutionPolicy.RetrySettings.fixedInterval(5, 1),
                                error -> !(error instanceof IllegalArgumentException),
                                listener));
        assertEquals(1, nonRetryableAttempts.get());
        assertTrue(events.isEmpty(), "不可重试异常不应触发失败/重试回调");
    }

    @Test
    void retryWaitInterruptSurfacesAsRetryInterrupted() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        CountDownLatch firstAttemptFailed = new CountDownLatch(1);
        AtomicInteger outcome = new AtomicInteger();
        Thread caller =
                new Thread(
                        () -> {
                            try {
                                policy.executeWithRetry(
                                        () -> {
                                            firstAttemptFailed.countDown();
                                            throw new IllegalStateException("transient");
                                        },
                                        NodeExecutionPolicy.RetrySettings.fixedInterval(3, 10_000),
                                        error -> true,
                                        null);
                                outcome.set(1);
                            } catch (NodeExecutionPolicy.RetryInterruptedException expected) {
                                // 中断标记须恢复、原始中断异常须作 cause 保留，供上层取消判定与定位。
                                boolean flagRestored = Thread.currentThread().isInterrupted();
                                boolean causeKept =
                                        expected.getCause() instanceof InterruptedException;
                                outcome.set(flagRestored && causeKept ? 2 : 4);
                            } catch (Exception unexpected) {
                                outcome.set(3);
                            }
                        });
        caller.start();
        assertTrue(firstAttemptFailed.await(5, TimeUnit.SECONDS));
        Thread.sleep(100);
        caller.interrupt();
        caller.join(5000);
        assertFalse(caller.isAlive());
        assertEquals(2, outcome.get(), "重试等待被中断应抛 RetryInterruptedException");
    }

    @Test
    void mapsTimeoutAndExecutionFailureOutcomes() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        assertEquals(
                "ok",
                policy.executeWithTimeout(
                        () -> "ok", 1000, () -> new TimeoutException("节点执行超时: 1000ms")));
        assertThrows(
                TimeoutException.class,
                () ->
                        policy.executeWithTimeout(
                                () -> {
                                    Thread.sleep(100);
                                    return "late";
                                },
                                1,
                                () -> new TimeoutException("节点执行超时: 1ms")));
        // 任务异常解包抛根因，不保留 ExecutionException 无信息包装。
        IllegalStateException failure =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                policy.executeWithTimeout(
                                        () -> {
                                            throw new IllegalStateException("failed");
                                        },
                                        1000,
                                        () -> new TimeoutException("节点执行超时: 1000ms")));
        assertEquals("failed", failure.getMessage());
        assertThrows(
                AssertionError.class,
                () ->
                        policy.executeWithTimeout(
                                () -> {
                                    throw new AssertionError("fatal");
                                },
                                1000,
                                () -> new TimeoutException("节点执行超时: 1000ms")));
    }

    @Test
    void nonPositiveTimeoutRunsDirectlyOnCallerThread() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        String callerThread = Thread.currentThread().getName();
        String executingThread =
                policy.executeWithTimeout(
                        () -> Thread.currentThread().getName(),
                        0,
                        () -> new TimeoutException("不应触发"));
        assertEquals(callerThread, executingThread);
    }

    @Test
    void globalTimeoutUsesGlobalBudgetInsteadOfNodeBudget() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        // 全局预算 200ms：跑 1 秒的任务必须按全局超时失败，异常形态由调用方给出。
        TimeoutException globalTimeout =
                assertThrows(
                        TimeoutException.class,
                        () ->
                                policy.executeWithTimeout(
                                        () -> {
                                            Thread.sleep(1000);
                                            return "late";
                                        },
                                        200,
                                        () -> new TimeoutException("全局执行超时: 200ms")));
        assertTrue(globalTimeout.getMessage().contains("全局执行超时"));
        assertEquals(
                "ok",
                policy.executeWithTimeout(
                        () -> "ok", 5000, () -> new TimeoutException("全局执行超时: 5000ms")));
    }
}

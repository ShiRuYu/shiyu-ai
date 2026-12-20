package com.shiyu.ai.agent.implementation.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 验证 Execution 恢复保留持久化状态、暂停记录信号且恢复清除信号不阻塞、完成与取消竞态时首个终态获胜。
 */
class ExecutionTest {

    @Test
    void restorePreservesPersistedExecutionState() {
        LocalDateTime start = LocalDateTime.of(2026, 8, 5, 2, 30);
        LocalDateTime end = start.plusSeconds(2);
        Map<String, Object> input = Map.of("message", "hello");
        Map<String, Object> output = Map.of("answer", "world");

        Execution execution =
                Execution.restore(
                        "execution-1",
                        "agent-1",
                        "v1",
                        ExecutionStatus.COMPLETED,
                        input,
                        output,
                        null,
                        42L,
                        "session-1",
                        start,
                        end,
                        2_000L);

        assertEquals("execution-1", execution.getExecutionId());
        assertEquals("agent-1", execution.getAgentId());
        assertEquals("v1", execution.getVersion());
        assertEquals(ExecutionStatus.COMPLETED, execution.getStatus());
        assertSame(input, execution.getInput());
        assertSame(output, execution.getOutput());
        assertEquals(42L, execution.getUserId());
        assertEquals("session-1", execution.getSessionId());
        assertEquals(start, execution.getStartTime());
        assertEquals(end, execution.getEndTime());
        assertEquals(2_000L, execution.getDurationMs());
    }

    @Test
    void pauseRecordsSignalAndResumeClearsItWithoutBlocking() {
        Execution execution = new Execution("agent-1", "v1", Map.of());
        execution.start();

        execution.pause();
        assertEquals(ExecutionStatus.PAUSED, execution.getStatus());
        assertTrue(execution.isPauseRequested());
        // 已暂停时重复暂停只补记信号，不抛错
        execution.pause();
        assertEquals(ExecutionStatus.PAUSED, execution.getStatus());

        execution.markPauseUnwinding();
        assertTrue(execution.isPauseUnwinding());
        execution.resume();
        assertEquals(ExecutionStatus.RUNNING, execution.getStatus());
        assertFalse(execution.isPauseRequested());
        assertFalse(execution.isPauseUnwinding());

        execution.pause();
        assertTrue(execution.cancel());
        assertFalse(execution.isPauseRequested());
        assertThrows(IllegalStateException.class, execution::pause);
    }

    @Test
    void firstTerminalResultWinsWhenCompletionAndCancellationRace() {
        Execution cancelled = new Execution("agent-1", "v1", Map.of());
        cancelled.start();
        assertTrue(cancelled.cancel());
        assertFalse(cancelled.complete(Map.of("answer", "too late")));
        assertFalse(cancelled.fail("too late"));
        assertEquals(ExecutionStatus.CANCELLED, cancelled.getStatus());
        assertNull(cancelled.getOutput());
        assertThrows(IllegalStateException.class, cancelled::resume);

        Execution completed = new Execution("agent-1", "v1", Map.of());
        completed.start();
        assertTrue(completed.complete(Map.of("answer", "done")));
        assertFalse(completed.cancel());
        assertEquals(ExecutionStatus.COMPLETED, completed.getStatus());
        assertEquals("done", completed.getOutput().get("answer"));
        assertThrows(IllegalStateException.class, completed::pause);
    }
}

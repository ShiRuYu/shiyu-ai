package com.shiyu.ai.agent.implementation.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

/**
 * 验证执行引擎、持久化编码与 AI 运行记录三套状态的映射表保持稳定。
 */
class AgentExecutionStatusMapperTest {

    @Test
    void mapsExecutionStatusesToStoredCodesAndBack() {
        assertEquals(0, AgentExecutionStatusMapper.toStoredStatus(ExecutionStatus.PENDING));
        assertEquals(0, AgentExecutionStatusMapper.toStoredStatus(ExecutionStatus.RUNNING));
        assertEquals(1, AgentExecutionStatusMapper.toStoredStatus(ExecutionStatus.COMPLETED));
        assertEquals(2, AgentExecutionStatusMapper.toStoredStatus(ExecutionStatus.FAILED));
        assertEquals(3, AgentExecutionStatusMapper.toStoredStatus(ExecutionStatus.PAUSED));
        assertEquals(4, AgentExecutionStatusMapper.toStoredStatus(ExecutionStatus.CANCELLED));
        assertNull(AgentExecutionStatusMapper.toStoredStatus(null));

        assertEquals(ExecutionStatus.RUNNING, AgentExecutionStatusMapper.fromStoredStatus(0));
        assertEquals(ExecutionStatus.COMPLETED, AgentExecutionStatusMapper.fromStoredStatus(1));
        assertEquals(ExecutionStatus.FAILED, AgentExecutionStatusMapper.fromStoredStatus(2));
        assertEquals(ExecutionStatus.PAUSED, AgentExecutionStatusMapper.fromStoredStatus(3));
        assertEquals(ExecutionStatus.CANCELLED, AgentExecutionStatusMapper.fromStoredStatus(4));
        assertNull(AgentExecutionStatusMapper.fromStoredStatus(99));
        assertNull(AgentExecutionStatusMapper.fromStoredStatus(null));
    }

    @Test
    void resolvesLegacyRunningRecordsWithEndTime() {
        AgentExecutionBO completed = record(0, null);
        completed.setEndTime(LocalDateTime.now());
        assertEquals(ExecutionStatus.COMPLETED, AgentExecutionStatusMapper.resolveStatus(completed));

        AgentExecutionBO failed = record(0, "boom");
        failed.setEndTime(LocalDateTime.now());
        assertEquals(ExecutionStatus.FAILED, AgentExecutionStatusMapper.resolveStatus(failed));

        assertEquals(
                ExecutionStatus.RUNNING,
                AgentExecutionStatusMapper.resolveStatus(record(0, "boom")));
        assertEquals(
                ExecutionStatus.PAUSED,
                AgentExecutionStatusMapper.resolveStatus(record(3, null)));
    }

    @Test
    void mapsBetweenExecutionAndRuntimeStatuses() {
        assertEquals(
                ExecutionStatus.RUNNING,
                AgentExecutionStatusMapper.toExecutionStatus(AiRunStatus.CREATED));
        assertEquals(
                ExecutionStatus.RUNNING,
                AgentExecutionStatusMapper.toExecutionStatus(AiRunStatus.RUNNING));
        assertEquals(
                ExecutionStatus.COMPLETED,
                AgentExecutionStatusMapper.toExecutionStatus(AiRunStatus.COMPLETED));
        assertEquals(
                ExecutionStatus.FAILED,
                AgentExecutionStatusMapper.toExecutionStatus(AiRunStatus.FAILED));
        assertEquals(
                ExecutionStatus.CANCELLED,
                AgentExecutionStatusMapper.toExecutionStatus(AiRunStatus.CANCELLED));

        assertEquals(
                AiRunStatus.RUNNING,
                AgentExecutionStatusMapper.toRuntimeStatus(ExecutionStatus.PENDING));
        assertEquals(
                AiRunStatus.RUNNING,
                AgentExecutionStatusMapper.toRuntimeStatus(ExecutionStatus.RUNNING));
        assertEquals(
                AiRunStatus.RUNNING,
                AgentExecutionStatusMapper.toRuntimeStatus(ExecutionStatus.PAUSED));
        assertEquals(
                AiRunStatus.COMPLETED,
                AgentExecutionStatusMapper.toRuntimeStatus(ExecutionStatus.COMPLETED));
        assertEquals(
                AiRunStatus.FAILED,
                AgentExecutionStatusMapper.toRuntimeStatus(ExecutionStatus.FAILED));
        assertEquals(
                AiRunStatus.CANCELLED,
                AgentExecutionStatusMapper.toRuntimeStatus(ExecutionStatus.CANCELLED));
    }

    @Test
    void mapsOnlyTerminalExecutionStatusesToRuntimeTerminalStatuses() {
        assertNull(AgentExecutionStatusMapper.toTerminalRuntimeStatus(ExecutionStatus.PENDING));
        assertNull(AgentExecutionStatusMapper.toTerminalRuntimeStatus(ExecutionStatus.RUNNING));
        assertNull(AgentExecutionStatusMapper.toTerminalRuntimeStatus(ExecutionStatus.PAUSED));
        assertEquals(
                AiRunStatus.COMPLETED,
                AgentExecutionStatusMapper.toTerminalRuntimeStatus(ExecutionStatus.COMPLETED));
        assertEquals(
                AiRunStatus.FAILED,
                AgentExecutionStatusMapper.toTerminalRuntimeStatus(ExecutionStatus.FAILED));
        assertEquals(
                AiRunStatus.CANCELLED,
                AgentExecutionStatusMapper.toTerminalRuntimeStatus(ExecutionStatus.CANCELLED));
    }

    private static AgentExecutionBO record(Integer status, String errorMessage) {
        AgentExecutionBO bo = new AgentExecutionBO();
        bo.setStatus(status);
        bo.setErrorMessage(errorMessage);
        return bo;
    }
}

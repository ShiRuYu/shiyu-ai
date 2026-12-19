package com.shiyu.ai.agent.implementation.execution;

import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.agent.implementation.domain.enums.AgentExecutionStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;

/**
 * 集中维护执行引擎状态、持久化状态编码与 AI 运行状态之间的映射。
 *
 * <p>三套状态的受众不同：执行引擎需要区分等待与暂停，持久化编码保持历史稳定值，
 * AI 运行记录只暴露创建、运行和终态。所有转换均保持既有映射表，不在此处做状态迁移判定。
 */
public final class AgentExecutionStatusMapper {

    private AgentExecutionStatusMapper() {}

    /**
     * 将执行引擎状态转换为持久化编码。
     *
     * @param status 执行引擎状态，可为空
     * @return 对应的持久化编码；状态为空时返回 {@code null}
     */
    public static Integer toStoredStatus(ExecutionStatus status) {
        if (status == null) return null;
        return switch (status) {
            case PENDING, RUNNING -> AgentExecutionStatus.RUNNING.getCode();
            case PAUSED -> AgentExecutionStatus.PAUSED.getCode();
            case COMPLETED -> AgentExecutionStatus.SUCCESS.getCode();
            case FAILED -> AgentExecutionStatus.FAILED.getCode();
            case CANCELLED -> AgentExecutionStatus.CANCELLED.getCode();
        };
    }

    /**
     * 将持久化编码恢复为执行引擎状态。
     *
     * @param storedStatus 持久化状态编码，可为空或未知值
     * @return 对应的执行引擎状态；编码为空或未知时返回 {@code null}
     */
    public static ExecutionStatus fromStoredStatus(Integer storedStatus) {
        AgentExecutionStatus status = AgentExecutionStatus.fromCode(storedStatus);
        if (status == null) return null;
        return switch (status) {
            case RUNNING -> ExecutionStatus.RUNNING;
            case SUCCESS -> ExecutionStatus.COMPLETED;
            case FAILED -> ExecutionStatus.FAILED;
            case PAUSED -> ExecutionStatus.PAUSED;
            case CANCELLED -> ExecutionStatus.CANCELLED;
        };
    }

    /**
     * 从持久化执行记录解析权威执行状态。
     *
     * <p>历史记录可能仍保存运行中编码但已经写入结束时间，此时按是否存在错误消息
     * 恢复为完成或失败，与既有读取语义保持一致。
     *
     * @param bo 持久化执行记录
     * @return 解析后的执行引擎状态；状态编码未知时返回 {@code null}
     */
    public static ExecutionStatus resolveStatus(AgentExecutionBO bo) {
        ExecutionStatus status = fromStoredStatus(bo.getStatus());
        if (status == ExecutionStatus.RUNNING && bo.getEndTime() != null) {
            return bo.getErrorMessage() == null || bo.getErrorMessage().isBlank()
                    ? ExecutionStatus.COMPLETED
                    : ExecutionStatus.FAILED;
        }
        return status;
    }

    /**
     * 将 AI 运行状态转换为执行引擎状态。
     *
     * @param status AI 运行状态
     * @return 对应的执行引擎状态；创建中和运行中均映射为运行中
     */
    public static ExecutionStatus toExecutionStatus(AiRunStatus status) {
        return switch (status) {
            case COMPLETED -> ExecutionStatus.COMPLETED;
            case CANCELLED -> ExecutionStatus.CANCELLED;
            case FAILED -> ExecutionStatus.FAILED;
            case CREATED, RUNNING -> ExecutionStatus.RUNNING;
        };
    }

    /**
     * 将执行引擎状态转换为 AI 运行状态。
     *
     * @param status 执行引擎状态
     * @return 对应的 AI 运行状态；等待、运行和暂停均映射为运行中
     */
    public static AiRunStatus toRuntimeStatus(ExecutionStatus status) {
        return switch (status) {
            case COMPLETED -> AiRunStatus.COMPLETED;
            case FAILED -> AiRunStatus.FAILED;
            case CANCELLED -> AiRunStatus.CANCELLED;
            case PENDING, RUNNING, PAUSED -> AiRunStatus.RUNNING;
        };
    }

    /**
     * 将执行引擎终态转换为 AI 运行终态。
     *
     * @param status 执行引擎状态
     * @return 对应的 AI 运行终态；执行尚未终结时返回 {@code null}
     */
    public static AiRunStatus toTerminalRuntimeStatus(ExecutionStatus status) {
        return switch (status) {
            case COMPLETED -> AiRunStatus.COMPLETED;
            case FAILED -> AiRunStatus.FAILED;
            case CANCELLED -> AiRunStatus.CANCELLED;
            case PENDING, RUNNING, PAUSED -> null;
        };
    }
}

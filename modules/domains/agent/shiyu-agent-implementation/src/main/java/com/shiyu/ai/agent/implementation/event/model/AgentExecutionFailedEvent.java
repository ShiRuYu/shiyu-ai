package com.shiyu.ai.agent.implementation.event.model;

/**
 * Agent 执行失败事件：执行失败后由执行事件协调器发布，事件类型 {@code AGENT_EXECUTION_FAILED}；
 * 错误信息只携带稳定的公开失败代码，不暴露异常原文。当前由 {@code AgentEventListener} 异步记录告警日志。
 */
public class AgentExecutionFailedEvent extends DomainEvent {

    /** 本次执行的标识，与开始事件一致。 */
    private final String executionId;
    /** 被执行的 Agent 标识。 */
    private final String agentId;
    /** 公开失败代码，非异常原文。 */
    private final String errorMessage;

    /**
     * 构造执行失败事件。
     *
     * @param executionId 本次执行的标识
     * @param agentId 被执行的 Agent 标识
     * @param errorMessage 公开失败代码，非异常原文
     */
    public AgentExecutionFailedEvent(String executionId, String agentId, String errorMessage) {
        super("AGENT_EXECUTION_FAILED");
        this.executionId = executionId;
        this.agentId = agentId;
        this.errorMessage = errorMessage;
    }

    /** 返回本次执行的标识。 */
    public String getExecutionId() {
        return executionId;
    }

    /** 返回被执行的 Agent 标识。 */
    public String getAgentId() {
        return agentId;
    }

    /** 返回公开失败代码。 */
    public String getErrorMessage() {
        return errorMessage;
    }
}

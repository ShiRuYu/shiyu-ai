package com.shiyu.ai.agent.implementation.event.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.shiyu.ai.kernel.event.DomainEvent;

import java.util.Map;

/**
 * Agent 执行开始事件：执行进入运行状态后由执行事件协调器发布，事件类型 {@code AGENT_EXECUTION_STARTED}；
 * 当前由 {@code AgentEventListener} 记录日志；构造器带 {@code @JsonCreator}，
 * outbox/Kafka 投递的信封 JSON 可反序列化回本事件。
 */
public class AgentExecutionStartedEvent implements DomainEvent {

    /** 本次执行的标识。 */
    private final String executionId;
    /** 被执行的 Agent 标识。 */
    private final String agentId;
    /** 已绑定操作者信息的执行输入。 */
    private final Map<String, Object> input;

    /**
     * 构造执行开始事件。
     *
     * @param executionId 本次执行的标识
     * @param agentId 被执行的 Agent 标识
     * @param input 已绑定操作者信息的执行输入
     */
    @JsonCreator
    public AgentExecutionStartedEvent(
            @JsonProperty("executionId") String executionId,
            @JsonProperty("agentId") String agentId,
            @JsonProperty("input") Map<String, Object> input) {
        this.executionId = executionId;
        this.agentId = agentId;
        this.input = input;
    }

    /** 返回本次执行的标识。 */
    public String getExecutionId() {
        return executionId;
    }

    /** 返回被执行的 Agent 标识。 */
    public String getAgentId() {
        return agentId;
    }

    /** 返回执行输入。 */
    public Map<String, Object> getInput() {
        return input;
    }

    /** 返回事件类型字符串。 */
    @Override
    public String eventType() {
        return "AGENT_EXECUTION_STARTED";
    }
}

package com.shiyu.ai.agent.implementation.event.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.shiyu.ai.kernel.event.DomainEvent;

import java.util.Map;

/**
 * Agent 执行完成事件：执行成功完成后由执行事件协调器发布，事件类型 {@code AGENT_EXECUTION_COMPLETED}；
 * 当前由 {@code AgentEventListener} 记录日志与耗时；构造器带 {@code @JsonCreator}，
 * outbox/Kafka 投递的信封 JSON 可反序列化回本事件。
 */
public class AgentExecutionCompletedEvent implements DomainEvent {

    /** 本次执行的标识，与开始事件一致。 */
    private final String executionId;
    /** 被执行的 Agent 标识。 */
    private final String agentId;
    /** 对外公开的执行输出。 */
    private final Map<String, Object> output;
    /** 执行总耗时，单位毫秒。 */
    private final long durationMs;

    /**
     * 构造执行完成事件。
     *
     * @param executionId 本次执行的标识
     * @param agentId 被执行的 Agent 标识
     * @param output 对外公开的执行输出
     * @param durationMs 执行总耗时，单位毫秒
     */
    @JsonCreator
    public AgentExecutionCompletedEvent(
            @JsonProperty("executionId") String executionId,
            @JsonProperty("agentId") String agentId,
            @JsonProperty("output") Map<String, Object> output,
            @JsonProperty("durationMs") long durationMs) {
        this.executionId = executionId;
        this.agentId = agentId;
        this.output = output;
        this.durationMs = durationMs;
    }

    /** 返回本次执行的标识。 */
    public String getExecutionId() {
        return executionId;
    }

    /** 返回被执行的 Agent 标识。 */
    public String getAgentId() {
        return agentId;
    }

    /** 返回对外公开的执行输出。 */
    public Map<String, Object> getOutput() {
        return output;
    }

    /** 返回执行总耗时，单位毫秒。 */
    public long getDurationMs() {
        return durationMs;
    }

    /** 返回事件类型字符串。 */
    @Override
    public String eventType() {
        return "AGENT_EXECUTION_COMPLETED";
    }
}

package com.shiyu.ai.agent.implementation.runtime.port;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.kernel.context.ActorContext;

import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

/**
 * Agent 执行的对外入口：同步或流式执行（可指定版本）、暂停、恢复、取消，
 * 以及状态与历史查询；调用方身份决定租户与属主的可见范围。
 */
public interface AgentRuntime {

    /** 同步执行 Agent */
    Execution execute(ActorContext actor, String agentId, Map<String, Object> input);

    /** 按版本同步执行 Agent */
    Execution execute(
            ActorContext actor, String agentId, String version, Map<String, Object> input);

    /** 流式执行 Agent */
    Flux<Map<String, Object>> executeStream(
            ActorContext actor, String agentId, Map<String, Object> input);

    /** 按版本流式执行 Agent */
    Flux<Map<String, Object>> executeStream(
            ActorContext actor, String agentId, String version, Map<String, Object> input);

    /** 暂停执行 */
    void pause(ActorContext actor, String executionId);

    /** 恢复执行 */
    Execution resume(ActorContext actor, String executionId);

    /** 取消执行并返回持久化后生效的状态 */
    Execution cancel(ActorContext actor, String executionId);

    /** 查询执行状态 */
    ExecutionStatus getStatus(ActorContext actor, String executionId);

    /** 获取执行详情 */
    Execution getExecution(ActorContext actor, String executionId);

    /** 查询 Agent 执行历史 */
    List<Execution> getHistory(ActorContext actor, String agentId, int limit);

    /** 查询用户执行历史 */
    List<Execution> getUserHistory(ActorContext actor, Long userId, int limit);
}

package com.shiyu.ai.agent.contract;

import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 节点执行历史记录端口：{@code BaseNode} 在每个节点开始时落一条运行中记录、
 * 结束（成功或失败兜底）时回填结果，租户与用户取自调用方上下文。
 */
public interface ExecutionHistoryService {

    /**
     * 新建一条运行中（状态码 0）的节点执行记录，记录开始时间与输入快照。
     *
     * @param actor 调用方上下文，提供租户与用户标识
     * @param agentId 所属 Agent 标识，可为空
     * @param version Agent 版本号，可为空
     * @param sessionId 会话标识，可为空
     * @param nodeId 图中节点标识
     * @param nodeType 节点类型编码，可为空
     * @param inputData 节点输入的文本快照
     * @return 新生成的执行记录标识，供 {@link #completeExecution} 回填
     */
    String startExecution(
            ActorContext actor,
            String agentId,
            String version,
            String sessionId,
            String nodeId,
            String nodeType,
            String inputData);

    /**
     * 回填执行结果：写入输出、状态与错误信息，并按开始时间计算结束时间与耗时。
     * 记录不存在时抛 {@link IllegalStateException}。
     *
     * @param actor 调用方上下文，提供租户隔离范围
     * @param executionId {@link #startExecution} 返回的执行记录标识
     * @param outputData 节点输出的文本快照，失败时可为兜底结果或空
     * @param status 执行状态编码（成功 1、失败 2）
     * @param errorMessage 失败原因，成功时为空
     */
    void completeExecution(
            ActorContext actor,
            String executionId,
            String outputData,
            Integer status,
            String errorMessage);
}

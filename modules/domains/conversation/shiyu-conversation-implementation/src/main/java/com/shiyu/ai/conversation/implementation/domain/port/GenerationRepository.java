package com.shiyu.ai.conversation.implementation.domain.port;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEvent;
import com.shiyu.ai.conversation.implementation.domain.model.RecoveredGeneration;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * 生成运行与生成事件仓储端口。
 * 活动占位保证同一会话的同一输入消息至多有一个未终结生成；状态更新走 version 乐观锁，
 * 且只有 CREATED / RUNNING 可被更新、进入终态时释放占位；生成事件实际落到关联的 AI run 事件流。
 */
public interface GenerationRepository {
    /**
     * 在事务内登记新生成：先写入活动占位再插入生成记录。
     * 同一会话 + 输入消息已有未终结生成时抛 IllegalStateException；
     * 租户由所属会话反查并校验与当前上下文一致，会话不存在时抛 IllegalArgumentException。
     *
     * @param generation 待登记的生成运行（含输入消息、平台、模型与初始状态）
     */
    void insert(GenerationRun generation);

    /**
     * 删除属于指定租户及用户、且尚未开始执行的生成记录。
     *
     * @param id 生成记录标识
     * @param tenantId 记录所属租户标识
     * @param ownerUserId 生成或幂等记录所属用户标识
     *
     * @return 删除的记录数
     */
    default int deleteCreated(String id, TenantId tenantId, long ownerUserId) {
        return 0;
    }

    /**
     * 按生成 id 查询，经所属会话校验租户与属主。
     *
     * @param id 生成运行 id
     * @param tenantId 生成所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @return 命中的生成运行；不存在或所属会话不属于该用户时为空
     */
    Optional<GenerationRun> find(String id, TenantId tenantId, long ownerUserId);

    /**
     * 判断指定输入消息是否已有未终结生成（查活动占位，经所属会话校验属主）。
     *
     * @param conversationId 会话 id
     * @param inputMessageId 输入消息 id
     * @param tenantId 生成所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @return 存在活动占位时为 true
     */
    boolean hasRunning(
            String conversationId, String inputMessageId, TenantId tenantId, long ownerUserId);

    /**
     * 判断会话内是否存在任意未终结生成（查活动占位，经所属会话校验属主）。
     *
     * @param conversationId 会话 id
     * @param tenantId 生成所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @return 存在活动占位时为 true
     */
    boolean hasRunningConversation(String conversationId, TenantId tenantId, long ownerUserId);

    /**
     * 列出会话内的生成运行，按创建时间、id 升序；经所属会话校验租户与属主。
     *
     * @param conversationId 会话 id
     * @param tenantId 生成所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @param limit 最多返回条数，实现钳制到 1..1000
     * @return 生成运行列表，无数据时为空列表
     */
    List<GenerationRun> listConversation(
            String conversationId, TenantId tenantId, long ownerUserId, int limit);

    /**
     * 乐观锁更新生成状态、token 用量、延迟、错误码、事件序号与取消标记。
     * 仅 CREATED / RUNNING 可更新，有租户上下文时另按租户过滤；新 version 取 generation 自身的值，
     * runtimeRunId 非空时才覆盖原关联；更新成功且进入终态时释放活动占位。
     *
     * @param generation 待写入的生成最新状态
     * @param expectedVersion 库中应匹配的当前 version
     * @return 更新行数：1 表示成功，0 表示版本冲突或已进入终态
     */
    int update(GenerationRun generation, long expectedVersion);

    /** 刷新运行中生成的超时回收时间戳，不递增生成版本。 */
    default int touchRunning(String generationId, TenantId tenantId) {
        return 0;
    }

    /**
     * 把生成事件映射为 AI run 事件，追加到该生成关联的 runtime run 事件流，序号由 runtime 侧分配。
     * 生成不存在时抛 IllegalArgumentException，未关联 runtime run 时抛 IllegalStateException。
     *
     * @param event 待追加的事件（类型与载荷；其 sequence 不直接落库）
     * @param tenantId 生成所属租户
     */
    void appendEvent(GenerationEvent event, TenantId tenantId);

    /**
     * 按序号升序读取生成事件（runtime 事件类型反向映射，未知类型归为 METADATA）。
     *
     * @param generationId 生成运行 id
     * @param tenantId 生成所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @param afterSequence 只返回序号大于该值的事件，用于增量拉取
     * @param limit 最多返回条数，实现钳制到 1..1000
     * @return 事件列表，无新事件时为空列表
     */
    List<GenerationEvent> listEvents(
            String generationId, TenantId tenantId, long ownerUserId, int afterSequence, int limit);

    /**
     * 预估该生成的下一个事件序号（现有最大序号 + 1，无事件时为 0）。
     * 实际写入序号由 runtime 侧在追加时分配，并发下本值不保证与实际序号相等。
     *
     * @param generationId 生成运行 id
     * @param tenantId 生成所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @return 下一个事件序号
     */
    int nextEventSequence(String generationId, TenantId tenantId, long ownerUserId);

    /**
     * 将超时的生成记录转为失败，并返回成功回收的运行上下文。
     *
     * @param timeoutMs 判定运行超时的毫秒数。
     * @return 成功回收的生成记录及所属主体。
     */
    List<RecoveredGeneration> recoverStaleGenerations(long timeoutMs);
}

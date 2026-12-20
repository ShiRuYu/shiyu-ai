package com.shiyu.ai.conversation.implementation.domain.port;

import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Optional;

/**
 * 会话与消息仓储端口，并承载生成完成 / 终态转换与后处理任务领取的原子提交。
 * 查询一律按租户 + 属主过滤且不返回已软删（DELETED）会话；会话更新走 version 乐观锁；
 * 生成完成等组合操作为默认方法，未被实现覆盖时返回 0 或空，表示未提交。
 */
public interface ConversationRepository {
    /**
     * 插入一条新会话（纯插入不做 upsert，id 重复时抛数据访问异常）。
     *
     * @param conversation 待插入的会话，其租户须与当前租户上下文一致
     */
    void insertConversation(Conversation conversation);

    /**
     * 按 id + 租户 + 属主查询未软删的会话。
     *
     * @param id 会话 id
     * @param tenantId 会话所属租户
     * @param ownerUserId 会话属主用户 id
     * @return 命中的会话；不存在、非属主或已软删时为空（不区分原因）
     */
    Optional<Conversation> findConversation(String id, TenantId tenantId, long ownerUserId);

    /**
     * 分页列出属主未软删的会话，按更新时间倒序、id 升序。
     *
     * @param tenantId 会话所属租户
     * @param ownerUserId 会话属主用户 id
     * @param limit 最多返回条数，实现钳制到 1..100
     * @param offset 跳过条数，负数按 0 处理
     * @return 本页会话列表，无数据时为空列表
     */
    List<Conversation> listConversations(
            TenantId tenantId, long ownerUserId, int limit, int offset);

    /**
     * 列出以指定会话为父会话的全部未软删分支会话，按更新时间倒序、id 升序（不分页）。
     *
     * @param parentConversationId 父会话 id
     * @param tenantId 会话所属租户
     * @param ownerUserId 会话属主用户 id
     * @return 分支会话列表，无分支时为空列表
     */
    List<Conversation> listBranches(
            String parentConversationId, TenantId tenantId, long ownerUserId);

    /**
     * 乐观锁更新会话的标题、状态、活动叶消息、滚动摘要、版本与更新时间。
     * 仅当库中 version 等于 expectedVersion 且租户、属主匹配时才写入；
     * 新 version 取 conversation 自身的值，调用方须先递增。
     *
     * @param conversation 待写入的会话最新状态
     * @param expectedVersion 库中应匹配的当前 version
     * @return 更新行数：1 表示成功，0 表示版本冲突或会话不存在 / 非属主
     */
    int updateConversation(Conversation conversation, long expectedVersion);

    /**
     * 插入一条消息。消息本身不带租户，租户由所属会话行反查并校验与当前上下文一致；
     * 会话不存在时抛 IllegalArgumentException；不校验会话属主。
     *
     * @param message 待插入的消息（含父消息、内容分片、工具调用与序号）
     */
    void insertMessage(ConversationMessage message);

    /**
     * 按消息 id 查询消息，经所属会话校验租户与属主，软删会话的消息不可见。
     *
     * @param id 消息 id
     * @param tenantId 消息所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @return 命中的消息；不存在或所属会话不属于该用户时为空
     */
    Optional<ConversationMessage> findMessage(String id, TenantId tenantId, long ownerUserId);

    /**
     * 列出会话内最近的消息，按序号倒序、id 升序，经所属会话校验租户与属主，软删会话返回空。
     *
     * @param conversationId 会话 id
     * @param tenantId 消息所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @param limit 最多返回条数，实现钳制到 1..1000
     * @return 消息列表（最新在前），无数据时为空列表
     */
    List<ConversationMessage> listMessages(
            String conversationId, TenantId tenantId, long ownerUserId, int limit);

    /**
     * 软删会话：状态置为 DELETED 并递增 version，消息行保留不删。
     * 已软删、不存在或非属主时不更新。
     *
     * @param id 会话 id
     * @param tenantId 会话所属租户
     * @param ownerUserId 会话属主用户 id
     * @return 更新行数：1 表示已软删，0 表示未命中
     */
    int deleteConversation(String id, TenantId tenantId, long ownerUserId);

    /**
     * 物理删除单条消息，仅限属主会话内、无子消息且未被会话活动叶 / 分支起点引用的消息；
     * 被引用、不存在或非属主时不删除，也不级联删除子消息。
     *
     * @param id 消息 id
     * @param tenantId 消息所属租户
     * @param ownerUserId 所属会话的属主用户 id
     * @return 删除行数：1 表示已删除，0 表示未命中或仍被引用
     */
    int deleteMessage(String id, TenantId tenantId, long ownerUserId);

    /**
     * 按预期版本原子提交生成完成状态、助手消息、会话更新及运行事件。
     *
     * @param completed 待提交的生成完成状态
     * @param expectedGenerationVersion 生成记录应匹配的乐观锁版本
     * @param assistant 生成的助手消息
     * @param updatedConversation 待提交的会话最新状态
     * @param expectedConversationVersion 会话记录应匹配的乐观锁版本
     * @param runtimeEvents 随状态变更追加的运行事件类型
     *
     * @return 成功提交时返回 1；版本或运行状态已变化时返回 0
     */
    default int completeGeneration(
            com.shiyu.ai.conversation.contract.model.GenerationRun completed,
            long expectedGenerationVersion,
            ConversationMessage assistant,
            Conversation updatedConversation,
            long expectedConversationVersion,
            java.util.List<com.shiyu.ai.agent.contract.runtime.AiRunEventType> runtimeEvents) {
        return 0;
    }

    /**
     * 按预期版本将运行中的生成转为指定终态，并追加运行事件。
     *
     * @param terminal 待提交的生成终态
     * @param expectedGenerationVersion 生成记录应匹配的乐观锁版本
     * @param ownerUserId 生成或幂等记录所属用户标识
     * @param runtimeEvents 随状态变更追加的运行事件类型
     *
     * @return 成功转换时返回 1；版本或运行状态已变化时返回 0
     */
    default int transitionRunningGeneration(
            com.shiyu.ai.conversation.contract.model.GenerationRun terminal,
            long expectedGenerationVersion,
            long ownerUserId,
            java.util.List<com.shiyu.ai.agent.contract.runtime.AiRunEventType> runtimeEvents) {
        return 0;
    }

    /**
     * 领取指定生成的待执行后处理任务，并返回带领取凭据的任务状态。
     *
     * @param generationId 生成运行标识
     *
     * @return 成功领取的任务；不存在可领取任务时为空
     */
    default java.util.Optional<com.shiyu.ai.conversation.implementation.domain.model.GenerationPostProcessing>
            claimGenerationPostProcessing(String generationId) {
        return java.util.Optional.empty();
    }

    /**
     * 领取下一条已到执行时间的生成后处理任务。
     *
     * @return 成功领取的任务；暂无可领取任务时为空
     */
    default java.util.Optional<com.shiyu.ai.conversation.implementation.domain.model.GenerationPostProcessing>
            claimGenerationPostProcessingNext() {
        return java.util.Optional.empty();
    }

    /**
     * 仅在领取凭据仍有效时，推进生成后处理的指定步骤。
     *
     * @param generationId 生成运行标识
     * @param step 已完成的后处理步骤
     * @param claimToken 当前后处理领取凭据
     *
     * @return 成功推进时返回 1；领取凭据已失效时返回 0
     */
    default int completeGenerationPostProcessing(
            String generationId,
            com.shiyu.ai.conversation.implementation.domain.model.GenerationPostProcessing.Step step,
            String claimToken) {
        return 0;
    }

    /**
     * 释放当前领取的后处理任务，并安排延迟重试。
     *
     * @param generationId 生成运行标识
     * @param claimToken 当前后处理领取凭据
     * @param retryDelayMillis 再次允许领取前的等待毫秒数
     *
     * @return 成功释放时返回 1；领取凭据已失效时返回 0
     */
    default int releaseGenerationPostProcessing(
            String generationId, String claimToken, long retryDelayMillis) {
        return 0;
    }

}

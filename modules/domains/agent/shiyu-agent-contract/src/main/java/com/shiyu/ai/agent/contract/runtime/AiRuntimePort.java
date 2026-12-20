package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * AI 运行（{@link AiRun}）生命周期端口：创建运行并转入 RUNNING、追加事件、
 * 记录 token 用量、置终态，以及按（租户、所有者用户）隔离查询；
 * 只做运行台账，不执行模型调用本身。
 */
public interface AiRuntimePort {
    /**
     * 创建运行记录并转入 RUNNING，同时追加 RUN_STARTED 事件；
     * 事件写入失败时把运行置为 FAILED 后向上抛错。提示词只保存 SHA-256 哈希。
     *
     * @param context 租户、所有者及应用/会话/生成/执行关联；appId 与 appVersionId
     *                须同时提供且版本可运行，traceId 为空时自动生成
     * @param source 运行来源（对话、生成、Agent、知识、记忆、工具、API）
     * @param sourceId 来源侧业务标识，可为空
     * @param model 拟使用的模型名，可为空
     * @param prompt 本次提示词，仅用于计算哈希，为 null 时按空串处理
     * @return 已进入 RUNNING 的运行记录
     */
    AiRun startRun(
            AiRunContext context, AiRunSource source, String sourceId, String model, String prompt);

    /**
     * 把运行置为终态并追加对应终态事件；重复置同一终态幂等，
     * 已是不同终态时抛 {@link IllegalStateException}。
     *
     * @param id 运行记录标识
     * @param tenantId 租户标识
     * @param ownerUserId 所有者用户标识
     * @param terminal 目标终态，只能是 COMPLETED/FAILED/CANCELLED，否则抛 {@link IllegalArgumentException}
     * @param errorCode 失败或取消原因码，可为空
     * @return 置终态后的运行记录
     */
    AiRun finish(
            String id, TenantId tenantId, long ownerUserId, AiRunStatus terminal, String errorCode);

    /**
     * 增量拉取运行事件，供断点续读或流式回放。
     *
     * @param id 运行记录标识
     * @param tenantId 租户标识
     * @param ownerUserId 所有者用户标识
     * @param afterSeq 只返回序号严格大于此值的事件，首次拉取传 0
     * @param limit 最多返回条数，实现内收敛到 1..1000
     * @return 按 seq 升序的事件列表，无新事件时为空列表
     */
    List<AiRunEvent> events(
            String id, TenantId tenantId, long ownerUserId, long afterSeq, int limit);

    /**
     * 按运行记录标识查询运行记录，不存在或不属于该租户/用户时抛 {@link IllegalArgumentException}。
     *
     * @param id 运行记录标识
     * @param tenantId 租户标识
     * @param ownerUserId 所有者用户标识
     * @return 命中的运行记录
     */
    AiRun requireRun(String id, TenantId tenantId, long ownerUserId);

    /**
     * 按关联的生成记录标识查询运行记录，不存在或不属于该租户/用户时抛 {@link IllegalArgumentException}。
     *
     * @param generationId 关联的生成记录标识
     * @param tenantId 租户标识
     * @param ownerUserId 所有者用户标识
     * @return 命中的运行记录
     */
    AiRun requireGenerationRun(String generationId, TenantId tenantId, long ownerUserId);

    /**
     * 把运行记录关联到生成记录；已关联同一生成时幂等，
     * 已关联其他生成时抛 {@link IllegalStateException}。
     *
     * @param run 运行记录，不能为 null
     * @param generationId 生成记录标识，不能为空白
     * @return 关联后重新读到的运行记录
     */
    AiRun linkGeneration(AiRun run, String generationId);

    /**
     * 按关联的 Agent 执行记录标识查询运行记录，不存在或不属于该租户/用户时抛 {@link IllegalArgumentException}。
     *
     * @param executionId 关联的 Agent 执行记录标识
     * @param tenantId 租户标识
     * @param ownerUserId 所有者用户标识
     * @return 命中的运行记录
     */
    AiRun requireExecutionRun(String executionId, TenantId tenantId, long ownerUserId);

    /**
     * 覆盖写入本次运行的 token 用量与成本快照（非累加）；
     * 运行已置终态时抛 {@link IllegalStateException}。
     *
     * @param id 运行记录标识
     * @param tenantId 租户标识
     * @param ownerUserId 所有者用户标识
     * @param promptTokens 输入 token 数，负数按 0 处理
     * @param completionTokens 输出 token 数，负数按 0 处理
     * @param estimated 用量是否为估算值（非供应商回执）
     * @param costSnapshot 成本快照文本，可为空
     * @return 更新用量后的运行记录
     */
    AiRun recordUsage(
            String id,
            TenantId tenantId,
            long ownerUserId,
            long promptTokens,
            long completionTokens,
            boolean estimated,
            String costSnapshot);

    /**
     * 向运行事件流追加一条事件。
     *
     * @param run 运行记录，提供标识、租户与所有者
     * @param type 事件类型
     * @param payload 事件载荷 JSON，为 null 时按空对象写入
     * @param redacted 载荷是否已脱敏
     * @return 分配的事件序号（该运行内单调递增）
     */
    long append(AiRun run, AiRunEventType type, String payload, boolean redacted);

    /**
     * 向运行事件流追加一条带轮次/步骤/供应商请求关联标识的事件。
     *
     * @param run 运行记录，提供标识、租户与所有者
     * @param type 事件类型
     * @param payload 事件载荷 JSON，为 null 时按空对象写入
     * @param redacted 载荷是否已脱敏
     * @param turnId 所属对话轮次标识，可为空
     * @param stepId 所属执行步骤标识，可为空
     * @param providerRequestId 模型供应商请求标识，可为空
     * @return 分配的事件序号（该运行内单调递增）
     */
    long append(
            AiRun run,
            AiRunEventType type,
            String payload,
            boolean redacted,
            String turnId,
            String stepId,
            String providerRequestId);
}

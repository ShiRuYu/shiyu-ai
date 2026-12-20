package com.shiyu.ai.agent.implementation.runtime.service;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApproval;
import com.shiyu.ai.common.foundation.utils.JSONUtils;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.tooling.contract.api.ToolService.ToolExecutionContext;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 工具执行管线：先写 TOOL_REQUESTED 审计事件（脱敏摘要与参数 SHA-256），
 * 高风险工具须先审批或认领已批准记录，执行后写 TOOL_COMPLETED；
 * 执行抛错时外部副作用视为不确定，禁止自动重放。
 */
public final class ToolExecutionPipeline {
    /** AI 运行服务，追加 Run 事件并按标识查 Run。 */
    private final AiRuntimeService runtime;
    /** 高风险工具审批的申请与认领服务。 */
    private final ToolApprovalService approvals;

    /**
     * 注入运行事件服务与审批服务。
     *
     * @param runtime AI 运行服务，不可为空
     * @param approvals 工具审批服务，不可为空
     */
    public ToolExecutionPipeline(AiRuntimeService runtime, ToolApprovalService approvals) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.approvals = Objects.requireNonNull(approvals, "approvals");
    }

    /**
     * 执行工具（不向执行器传执行上下文的便捷重载）；
     * 高风险且未带 approvalId 时只创建审批并返回待审批，不真正执行。
     *
     * @param run 当前 AI Run
     * @param request 工具名、参数、脱敏摘要、高风险标记与审批标识
     * @param executor 接收参数 Map 的实际工具执行函数
     * @return 完成结果或待审批状态
     */
    public Result execute(
            AiRun run, Request request, Function<Map<String, Object>, Object> executor) {
        Objects.requireNonNull(executor, "executor");
        return executeWithContext(run, request, (arguments, context) -> executor.apply(arguments));
    }

    /**
     * 执行工具，并向执行器传递与审批关联的稳定操作标识。
     *
     * @param run 当前运行
     * @param request 工具请求
     * @param executor 接收参数和执行上下文的工具执行器
     * @return 执行结果或待审批状态
     */
    public Result executeWithContext(
            AiRun run,
            Request request,
            BiFunction<Map<String, Object>, ToolExecutionContext, Object> executor) {
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(executor, "executor");
        Map<String, String> approvalEnvelope = new TreeMap<>();
        approvalEnvelope.put("summary", request.argumentsRedacted() == null
                ? "{}" : request.argumentsRedacted());
        approvalEnvelope.put("argumentsSha256", argumentsHash(request.arguments()));
        String redactedArgs = JSONUtils.toJsonString(approvalEnvelope);
        runtime.append(run, AiRunEventType.TOOL_REQUESTED, redactedArgs, true);
        ToolApproval approval = null;
        if (request.highRisk()) {
            if (request.approvalId() == null || request.approvalId().isBlank()) {
                approval =
                        approvals.request(
                                run.id(),
                                run.tenantId(),
                                run.ownerUserId().value(),
                                request.toolName(),
                                redactedArgs);
                runtime.append(
                        run,
                        AiRunEventType.TOOL_APPROVAL_REQUIRED,
                        "{\"approvalId\":\"" + approval.id() + "\"}",
                        true);
                return Result.approvalRequired(approval);
            }
            approval = approvals.claimForExecution(
                    request.approvalId(), run.tenantId(), run.ownerUserId().value(),
                    run.id(), request.toolName(), redactedArgs);
        }
        ToolExecutionContext executionContext = new ToolExecutionContext(
                approval == null ? request.approvalId() : approval.id());
        Object value;
        try {
            value = executor.apply(request.arguments(), executionContext);
        } catch (RuntimeException ex) {
            ToolSideEffectStatus outcome = ToolSideEffectStatus.UNCERTAIN;
            try {
                runtime.append(
                        run,
                        AiRunEventType.TOOL_COMPLETED,
                        "{\"toolName\":\"" + escape(request.toolName())
                                + "\",\"success\":false,\"outcome\":\"FAILED\""
                                + ",\"sideEffectStatus\":\"" + outcome.name()
                                + "\",\"automaticReplay\":false}",
                        true);
            } catch (RuntimeException auditFailure) {
                if (auditFailure != ex) ex.addSuppressed(auditFailure);
            }
            throw new ToolExecutionFailureException(outcome,
                    "tool execution failed; external side effect is uncertain", ex);
        }
        String payload =
                "{\"toolName\":\"" + escape(request.toolName()) + "\",\"success\":true}";
        runtime.append(run, AiRunEventType.TOOL_COMPLETED, payload, true);
        if (approval != null) {
            approval = approvals.completeClaimed(
                    approval.id(), run.tenantId(), run.ownerUserId().value());
        }
        return Result.completed(value, approval);
    }

    /**
     * 按 runId 查 Run 后执行工具（不向执行器传执行上下文的便捷重载）；
     * Run 不存在或租户/所有者不匹配时抛错。
     *
     * @param runId AI Run 标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @param request 工具名、参数、脱敏摘要、高风险标记与审批标识
     * @param executor 接收参数 Map 的实际工具执行函数
     * @return 完成结果或待审批状态
     */
    public Result executeById(
            String runId,
            TenantId tenantId,
            long ownerUserId,
            Request request,
            Function<Map<String, Object>, Object> executor) {
        Objects.requireNonNull(executor, "executor");
        return executeByIdWithContext(
                runId,
                tenantId,
                ownerUserId,
                request,
                (arguments, context) -> executor.apply(arguments));
    }

    /**
     * 按运行标识执行工具，并向执行器传递稳定操作标识。
     *
     * @param runId 运行记录标识
     * @param tenantId 租户标识
     * @param ownerUserId 所有者用户标识
     * @param request 工具请求
     * @param executor 接收参数和执行上下文的工具执行器
     * @return 执行结果或待审批状态
     */
    public Result executeByIdWithContext(
            String runId,
            TenantId tenantId,
            long ownerUserId,
            Request request,
            BiFunction<Map<String, Object>, ToolExecutionContext, Object> executor) {
        return executeWithContext(
                runtime.requireRun(
                        runId,
                        Objects.requireNonNull(tenantId, "tenantId must not be null"),
                        ownerUserId),
                request,
                executor);
    }

    private static String escape(String value) {
        return Objects.toString(value, "").replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String argumentsHash(Map<String, Object> arguments) {
        try {
            byte[] canonical = JSONUtils.toJsonString(canonicalize(arguments))
                    .getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private static Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, item) -> sorted.put(String.valueOf(key), canonicalize(item)));
            return sorted;
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(ToolExecutionPipeline::canonicalize).toList();
        }
        return value;
    }

    /** 外部工具调用失败后可能已经产生副作用；调用方必须人工核对，不得自动重放。 */
    public enum ToolSideEffectStatus {
        UNCERTAIN
    }

    /** 表示工具调用失败且其外部副作用无法确认。 */
    public static final class ToolExecutionFailureException extends IllegalStateException {
        @java.io.Serial private static final long serialVersionUID = 1L;
        private final ToolSideEffectStatus outcome;

        public ToolExecutionFailureException(
                ToolSideEffectStatus outcome, String message, Throwable cause) {
            super(message, cause);
            this.outcome = Objects.requireNonNull(outcome, "outcome");
        }

        public ToolSideEffectStatus outcome() {
            return outcome;
        }
    }

    /**
     * 工具调用请求：工具名不可空白，arguments 为空时按空 Map 处理且防御性拷贝。
     *
     * @param toolName 工具名
     * @param arguments 工具参数
     * @param argumentsRedacted 参数脱敏摘要，写入审批与审计事件
     * @param highRisk 是否高风险（决定是否走审批）
     * @param approvalId 已批准审批记录标识，未审批时为空
     */
    public record Request(
            String toolName,
            Map<String, Object> arguments,
            String argumentsRedacted,
            boolean highRisk,
            String approvalId) {
        public Request {
            if (toolName == null || toolName.isBlank())
                throw new IllegalArgumentException("tool name is required");
            arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
        }
    }

    /**
     * 工具执行结果。
     *
     * @param status 待审批或已完成
     * @param value 工具返回值，待审批时为空
     * @param approval 关联审批记录，非高风险工具为空
     */
    public record Result(Status status, Object value, ToolApproval approval) {
        static Result approvalRequired(ToolApproval approval) {
            return new Result(Status.APPROVAL_REQUIRED, null, approval);
        }

        static Result completed(Object value, ToolApproval approval) {
            return new Result(Status.COMPLETED, value, approval);
        }

        /** APPROVAL_REQUIRED：已创建审批、尚未执行；COMPLETED：已执行完成。 */
        public enum Status {
            APPROVAL_REQUIRED,
            COMPLETED
        }
    }
}

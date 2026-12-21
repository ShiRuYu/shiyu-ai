package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.implementation.execution.AgentExecutionStatusMapper;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;

/**
 * Agent 执行与 AI 运行记录（AiRun）之间的桥：执行启动时创建 Run 并写入开始事件，
 * 执行中追加事件，终态时按执行状态收尾 Run。运行服务未装配或租户、属主缺失时
 * 降级为不记录（返回 null 或 0）；但带应用标识的准入失败会向上抛错，不静默放行。
 */
@Slf4j
final class AgentRuntimeEventBridge {
    /** AI 运行服务；为空时本桥所有方法降级为不记录。 */
    private final AiRuntimeService runtime;

    AgentRuntimeEventBridge(AiRuntimeService runtime) {
        this.runtime = runtime;
    }

    AiRun executionRun(ActorContext actor, String executionId) {
        if (runtime == null) return null;
        try {
            return runtime.requireExecutionRun(executionId,
                    actor.tenantId(), actor.userId().value());
        } catch (IllegalArgumentException absent) {
            return null;
        }
    }

    AiRun start(Execution execution, Map<String, Object> input) {
        if (runtime == null) return null;
        long tenant = number(input == null ? null : input.get("tenantId"));
        long owner =
                execution.getUserId() == null
                        ? number(input == null ? null : input.get("userId"))
                        : execution.getUserId();
        if (tenant <= 0 || owner <= 0) return null;
        AiRun run = null;
        boolean startedEventAppended = false;
        try {
            String appId = string(input == null ? null : input.get(FieldKey.APP_ID.key()));
            String appVersionId = string(input == null ? null : input.get(FieldKey.APP_VERSION_ID.key()));
            String conversationId = string(input == null ? null : input.get(FieldKey.CONVERSATION_ID.key()));
            run = runtime.startRun(
                            new AiRunContext(
                                    new TenantId(tenant),
                                    owner,
                                    appId,
                                    appVersionId,
                                    conversationId,
                                    null,
                                    execution.getExecutionId(),
                                    null,
                                    Map.of("agentId", execution.getAgentId())),
                            AiRunSource.AGENT,
                            execution.getAgentId(),
                            modelOf(input),
                            JSONUtils.toJsonString(input));
            runtime.append(run, AiRunEventType.MODEL_STARTED, modelStartedPayload(input), true);
            startedEventAppended = true;
            return runtime.requireRun(run.id(), run.tenantId(), run.ownerUserId().value());
        } catch (RuntimeException failure) {
            if (run != null) {
                try {
                    runtime.finish(run.id(), run.tenantId(), run.ownerUserId().value(),
                            AiRunStatus.FAILED, "RUN_EVENT_WRITE_FAILED");
                } catch (RuntimeException cleanupFailure) {
                    if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
                    log.warn(
                            "运行记录事件失败后终止运行记录失败: runId={}",
                            run.id(),
                            cleanupFailure);
                }
            }
            if (startedEventAppended) {
                throw new IllegalStateException("runtime run could not be loaded after admission", failure);
            }
            if (input != null && input.get(FieldKey.APP_ID.key()) != null) {
                throw new IllegalStateException("runtime admission failed", failure);
            }
            return null;
        }
    }

    long append(AiRun run, AiRunEventType type, String payload) {
        if (run == null || runtime == null) return 0;
        return runtime.append(run, type, payload, true);
    }

    long lastSequence(AiRun run) {
        if (run == null || runtime == null) return 0;
        return runtime.requireRun(run.id(), run.tenantId(), run.ownerUserId().value())
                .lastEventSeq();
    }

    AiRun finish(AiRun run, Execution execution) {
        if (run == null || runtime == null) return null;
        AiRunStatus status =
                AgentExecutionStatusMapper.toTerminalRuntimeStatus(execution.getStatus());
        if (status == null) {
            throw new IllegalStateException("agent execution is not terminal");
        }
        String errorCode = status == AiRunStatus.FAILED
                ? "AGENT_EXECUTION_FAILED"
                : status == AiRunStatus.CANCELLED ? "CLIENT_CANCELLED" : null;
        if (status == AiRunStatus.FAILED) {
            // 错误码存 AiRun，根因摘要随终态事件载荷一并落库，Trace 可直接展示；
            // execution 表仍保留同一文案供执行详情回查。
            log.error(
                    "Agent 执行失败收尾运行记录: runId={}, executionId={}, agentId={},"
                            + " errorMessage={}",
                    run.id(),
                    execution.getExecutionId(),
                    execution.getAgentId(),
                    execution.getErrorMessage());
        }
        String errorDetail =
                status == AiRunStatus.FAILED ? execution.getErrorMessage() : null;
        try {
            return runtime.finish(
                    run.id(), run.tenantId(), run.ownerUserId().value(), status, errorCode,
                    errorDetail);
        } catch (RuntimeException finishFailure) {
            AiRun current =
                    runtime.requireRun(run.id(), run.tenantId(), run.ownerUserId().value());
            if (current.status() == status) {
                if (!java.util.Objects.equals(current.errorCode(), errorCode)) throw finishFailure;
            } else if (current.status() != AiRunStatus.COMPLETED
                    && current.status() != AiRunStatus.CANCELLED
                    && current.status() != AiRunStatus.FAILED) {
                return runtime.finish(
                        run.id(), run.tenantId(), run.ownerUserId().value(), status, errorCode,
                        errorDetail);
            }
            return runtime.finish(
                    run.id(),
                    run.tenantId(),
                    run.ownerUserId().value(),
                    current.status(),
                    current.errorCode(),
                    current.status() == status ? errorDetail : null);
        }
    }

    /** 输入显式指定的模型（model/modelName）；未指定时为空，实际模型由默认平台解析。 */
    private static String modelOf(Map<String, Object> input) {
        if (input == null) return null;
        String model = string(input.get(FieldKey.MODEL.key()));
        if (model == null || model.isBlank()) model = string(input.get("modelName"));
        return model == null || model.isBlank() ? null : model;
    }

    private static String modelStartedPayload(Map<String, Object> input) {
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        String platform = input == null ? null : string(input.get(FieldKey.PLATFORM.key()));
        payload.put("platform", platform == null || platform.isBlank() ? "default" : platform);
        String model = modelOf(input);
        if (model != null) payload.put("model", model);
        return JSONUtils.toJsonString(payload);
    }

    static long number(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                // 事件数据非数字时按 0 处理，属预期容错。
            }
        }
        return 0;
    }

    static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}

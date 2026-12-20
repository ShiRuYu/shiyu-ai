package com.shiyu.ai.agent.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.extern.slf4j.Slf4j;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import reactor.core.publisher.Flux;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;

/**
 * Agent 执行接口（/api/agent/executions）：同步/流式执行与暂停、恢复、取消、状态与历史查询。各端点需 agent:execute 权限，执行归属由当前登录主体的租户限定；失败统一返回脱敏提示，不透传内部异常信息。
 */
@Slf4j
@Tag(name = "Execution", description = "Agent Execution")
@RestController
@RequestMapping("/api/agent/executions")
public class ExecutionController {

    /**
     * Agent 运行时入口（执行、流式执行与生命周期控制）。
     */
    private final AgentRuntime agentRuntime;

    /**
     * 创建 Agent 执行入口。
     *
     * @param agentRuntime Agent 运行时入口。
     */
    public ExecutionController(AgentRuntime agentRuntime) {
        this.agentRuntime = agentRuntime;
    }


    /**
     * 同步执行 Agent 并等待完成：入参中强制写入 agentId、新生成的会话标识与当前主体上下文，覆盖同名键。需 agent:execute 权限。
     *
     * @param agentId Agent 业务标识。
     * @param input 执行入参，可为空。
     * @return 含 executionId、status、output、durationMs 的结果；失败时返回脱敏失败提示。
     */
    @Operation(summary = "Execute Agent")
    @SaCheckPermission("agent:execute")
    @PostMapping("/execute")
    public Result<Map<String, Object>> execute(
            @RequestParam String agentId,
            @RequestBody(required = false) Map<String, Object> input) {
        try {
            Map<String, Object> enrichedInput = new HashMap<>();
            if (input != null) enrichedInput.putAll(input);
            enrichedInput.put(FieldKey.AGENT_ID.key(), agentId);
            enrichedInput.put(FieldKey.SESSION_ID.key(), UUID.randomUUID().toString());
            enrichedInput.put(FieldKey.KNOWLEDGE_ACCESS_CONTEXT.key(), actor());

            Execution execution = agentRuntime.execute(actor(), agentId, enrichedInput);

            Map<String, Object> result = new HashMap<>();
            result.put("executionId", execution.getExecutionId());
            result.put("status", execution.getStatus().name());
            result.put("output", execution.getOutput());
            result.put("durationMs", execution.getDurationMs());

            return Result.success(result);
        } catch (Exception e) {
            log.error(
                    "Agent 执行失败: agentIdPresent={}, errorType={}, errorMessageLength={}",
                    agentId != null,
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return failure("执行", agentId, e);
        }
    }

    /**
     * 流式执行 Agent（SSE）：入参注入规则同同步执行，每帧包装为统一结果。需 agent:execute 权限。
     *
     * @param agentId Agent 业务标识。
     * @param input 执行入参，可为空。
     * @return 事件流，每帧含 executionId 与原始输出数据；出错时以一帧失败结果收尾。
     */
    @Operation(summary = "Execute Agent Stream")
    @SaCheckPermission("agent:execute")
    @PostMapping(value = "/execute-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<Result<Map<String, Object>>> executeStream(
            @RequestParam String agentId,
            @RequestBody(required = false) Map<String, Object> input) {
        Map<String, Object> enrichedInput = new HashMap<>();
        if (input != null) enrichedInput.putAll(input);
        enrichedInput.put(FieldKey.AGENT_ID.key(), agentId);
        enrichedInput.put(FieldKey.SESSION_ID.key(), UUID.randomUUID().toString());
        enrichedInput.put(FieldKey.KNOWLEDGE_ACCESS_CONTEXT.key(), actor());

        return agentRuntime
                .executeStream(actor(), agentId, enrichedInput)
                .map(
                        output -> {
                            Map<String, Object> result = new HashMap<>();
                            result.put("executionId", output.get("executionId"));
                            result.put("data", output);
                            return Result.success(result);
                        })
                .onErrorResume(
                        e -> {
                            log.error(
                                    "Agent 流式执行失败: agentIdPresent={}, errorType={},"
                                            + " errorMessageLength={}",
                                    agentId != null,
                                    e.getClass().getSimpleName(),
                                    e.getMessage() == null ? 0 : e.getMessage().length());
                            return Flux.just(failure("流式执行", agentId, e));
                        });
    }

    /**
     * 暂停运行中的执行（协作式停在节点边界并保存检查点）。需 agent:execute 权限。
     *
     * @param executionId 执行标识。
     * @return 暂停结果；失败时返回脱敏失败提示。
     */
    @Operation(summary = "Pause Execution")
    @SaCheckPermission("agent:execute")
    @PostMapping("/pause")
    public Result<Void> pause(@RequestParam String executionId) {
        try {
            agentRuntime.pause(actor(), executionId);
            return Result.success();
        } catch (Exception e) {
            return failure("暂停", executionId, e);
        }
    }

    /**
     * 恢复已暂停的执行并等待其推进到下一状态。需 agent:execute 权限。
     *
     * @param executionId 执行标识。
     * @return 含 executionId、status、output、durationMs 的结果；失败时返回脱敏失败提示。
     */
    @Operation(summary = "Resume Execution")
    @SaCheckPermission("agent:execute")
    @PostMapping("/resume")
    public Result<Map<String, Object>> resume(@RequestParam String executionId) {
        try {
            Execution execution = agentRuntime.resume(actor(), executionId);
            Map<String, Object> result = new HashMap<>();
            result.put("executionId", execution.getExecutionId());
            result.put("status", execution.getStatus().name());
            result.put("output", execution.getOutput());
            result.put("durationMs", execution.getDurationMs());
            return Result.success(result);
        } catch (Exception e) {
            return failure("恢复执行", executionId, e);
        }
    }

    /**
     * 取消执行并中断运行中节点。需 agent:execute 权限。
     *
     * @param executionId 执行标识。
     * @return 取消结果；失败时返回脱敏失败提示。
     */
    @Operation(summary = "Cancel Execution")
    @SaCheckPermission("agent:execute")
    @PostMapping("/cancel")
    public Result<Void> cancel(@RequestParam String executionId) {
        try {
            agentRuntime.cancel(actor(), executionId);
            return Result.success();
        } catch (Exception e) {
            return failure("取消", executionId, e);
        }
    }

    /**
     * 查询执行当前状态。需 agent:execute 权限。
     *
     * @param executionId 执行标识。
     * @return 含 executionId 与 status 的映射；记录不存在时返回 NOT_FOUND。
     */
    @Operation(summary = "Get Execution Status")
    @SaCheckPermission("agent:execute")
    @GetMapping("/status")
    public Result<Map<String, Object>> getStatus(@RequestParam String executionId) {
        ExecutionStatus status = agentRuntime.getStatus(actor(), executionId);
        if (status == null) {
            return Result.fail(BizResultCode.NOT_FOUND, "执行记录不存在");
        }
        return Result.success(Map.of("executionId", executionId, "status", status.name()));
    }

    /**
     * 查询执行详情：含 Agent、版本、入参、输出与起止时间；失败原因只回脱敏文案。需 agent:execute 权限。
     *
     * @param executionId 执行标识。
     * @return 执行详情映射；记录不存在时返回 NOT_FOUND。
     */
    @Operation(summary = "Get Execution Details")
    @SaCheckPermission("agent:execute")
    @GetMapping("/detail")
    public Result<Map<String, Object>> getExecution(@RequestParam String executionId) {
        Execution execution = agentRuntime.getExecution(actor(), executionId);
        if (execution == null) {
            return Result.fail(BizResultCode.NOT_FOUND, "执行记录不存在");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("executionId", execution.getExecutionId());
        result.put("agentId", execution.getAgentId());
        result.put("version", execution.getVersion());
        result.put("status", execution.getStatus().name());
        result.put("input", execution.getInput());
        result.put("output", execution.getOutput());
        result.put("errorMessage", publicErrorMessage(execution));
        result.put("startTime", execution.getStartTime());
        result.put("endTime", execution.getEndTime());
        result.put("durationMs", execution.getDurationMs());
        return Result.success(result);
    }

    /**
     * 查询某 Agent 最近的执行历史摘要。需 agent:execute 权限。
     *
     * @param agentId Agent 业务标识。
     * @param limit 返回条数，默认 20，实际钳制在 1~100。
     * @return 历史摘要列表，含状态、耗时、开始时间与脱敏错误文案。
     */
    @Operation(summary = "Get Execution History")
    @SaCheckPermission("agent:execute")
    @GetMapping("/history")
    public Result<List<Map<String, Object>>> getHistory(
            @RequestParam String agentId, @RequestParam(defaultValue = "20") int limit) {
        List<Execution> executions =
                agentRuntime.getHistory(actor(), agentId, Math.max(1, Math.min(limit, 100)));
        List<Map<String, Object>> result =
                executions.stream()
                        .map(
                                exec -> {
                                    Map<String, Object> item = new HashMap<>();
                                    item.put("executionId", exec.getExecutionId());
                                    item.put("status", exec.getStatus().name());
                                    item.put("durationMs", exec.getDurationMs());
                                    item.put("startTime", exec.getStartTime());
                                    item.put("errorMessage", publicErrorMessage(exec));
                                    return item;
                                })
                        .collect(Collectors.toList());
        return Result.success(result);
    }

    private ActorContext actor() {
        return ActorContextHttpAdapter.currentActor();
    }

    private String publicErrorMessage(Execution execution) {
        return execution.getStatus() == ExecutionStatus.FAILED ? "执行失败，请稍后重试" : null;
    }

    private <T> Result<T> failure(String operation, String resourceId, Throwable exception) {
        log.error(
                "Agent{}失败: resourceIdPresent={}, errorType={}, errorMessageLength={}",
                operation,
                resourceId != null,
                exception.getClass().getSimpleName(),
                exception.getMessage() == null ? 0 : exception.getMessage().length());
        return Result.fail(operation + "失败，请稍后重试");
    }
}

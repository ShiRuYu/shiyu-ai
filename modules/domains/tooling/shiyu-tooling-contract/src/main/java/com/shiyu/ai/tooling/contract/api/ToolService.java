package com.shiyu.ai.tooling.contract.api;

import java.util.Map;

/**
 * 按名称执行已注册工具的统一入口：实现负责查找工具、校验参数并封装结果或错误。
 * 外部或未知工具默认需要审批，见 {@link #requiresApproval(String)}。
 */
public interface ToolService {

    /**
     * 按名称执行工具。工具不存在或参数不合规时以失败结果返回，不抛异常。
     *
     * @param toolName 已注册的工具名称
     * @param parameters 工具入参，键为参数名
     * @return 执行结果；失败时 success 为 false，errorMessage 说明原因
     */
    ToolExecutionResult execute(String toolName, Map<String, Object> parameters);

    /**
     * 在执行上下文中调用工具。旧实现默认忽略上下文；需要外部幂等或状态核查的适配器应显式实现此方法。
     *
     * @param toolName 工具名称
     * @param parameters 工具参数
     * @param context 本次工具执行上下文
     * @return 工具执行结果
     */
    default ToolExecutionResult execute(
            String toolName, Map<String, Object> parameters, ToolExecutionContext context) {
        return execute(toolName, parameters);
    }

    /** 外部工具或未知工具需要审批，除非具体实现能证明其安全。 */
    default boolean requiresApproval(String toolName) {
        return true;
    }

    /** 稳定标识一次经审批的工具操作，供适配器向远端传递幂等键或查询执行状态。 */
    record ToolExecutionContext(String operationId) {}

    /**
     * 工具执行结果：失败不抛异常，统一以 success=false 加 errorMessage 返回。
     *
     * @param success 是否执行成功
     * @param result 工具返回值，失败时为 null；类型由具体工具决定
     * @param errorMessage 失败原因，成功时为 null
     */
    record ToolExecutionResult(boolean success, Object result, String errorMessage) {}
}

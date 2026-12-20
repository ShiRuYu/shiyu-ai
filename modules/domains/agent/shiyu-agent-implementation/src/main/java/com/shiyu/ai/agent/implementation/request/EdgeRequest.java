package com.shiyu.ai.agent.implementation.request;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.util.Map;

/**
 * 向草稿版本图配置新增一条边的请求体。未带 conditionType 时写普通边；带 conditionType 时按条件路由写入，覆盖该源节点原有路由配置。
 */
@Data
public class EdgeRequest {

    /**
     * 边的源节点 ID，须为图中已存在的节点。
     */
    @NotBlank(message = "源节点不能为空")
    private String sourceNodeId;

    /**
     * 普通边的目标节点 ID；条件路由模式下不使用，去向由 conditionMappings 与 defaultTarget 决定。
     */
    @NotBlank(message = "目标节点不能为空")
    private String targetNodeId;

    /**
     * 边类型标记：normal（普通边）或 conditional（条件路由），不区分大小写；为空时按 conditionType
     * 是否存在判定，非空时须与之相符，未知取值或冲突时拒绝新增。图配置本身以 edges 与
     * conditionalEdges 两个表区分边类型，不单独保存该标记。
     */
    private String edgeType;

    /**
     * 条件路由映射：条件取值（意图编码或分数区间等）到目标节点 ID；仅条件路由模式使用，为空时按空映射保存。
     */
    private Map<String, String> conditionMappings;

    /**
     * 条件路由未命中任何映射时的默认目标节点 ID。
     */
    private String defaultTarget;

    /**
     * 条件路由类型（如意图路由、分数路由）；非空即按条件路由处理，为空则按普通边处理。
     */
    private String conditionType;
}

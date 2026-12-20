package com.shiyu.ai.agent.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 图结构配置的响应形态：nodes、edges、conditionalEdges 均为以节点 ID 为键的原始映射，供编辑器回显。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GraphConfigVO {

    /**
     * 图名称。
     */
    private String name;

    /**
     * 图用途说明。
     */
    private String description;

    /**
     * 执行入口节点 ID。
     */
    private String startNode;

    /**
     * 执行结束节点 ID。
     */
    private String endNode;

    /**
     * 节点配置表：键为节点 ID，值为该节点的原始配置映射。
     */
    private Map<String, Object> nodes;

    /**
     * 普通边表：键为源节点 ID，值为后继节点 ID 列表。
     */
    private Map<String, Object> edges;

    /**
     * 条件路由表：键为源节点 ID，值为该节点的分流配置映射。
     */
    private Map<String, Object> conditionalEdges;
}

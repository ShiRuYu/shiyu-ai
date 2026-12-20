package com.shiyu.ai.agent.implementation.request;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * Agent 版本的整图配置请求体，用于整体替换草稿版本的图配置或做保存前校验。nodes、edges、conditionalEdges 均以节点 ID 为键。
 */
@Data
public class GraphConfigRequest {

    /**
     * 图名称。
     */
    private String name;

    /**
     * 图用途说明。
     */
    private String description;

    /**
     * 执行入口节点 ID，须存在于 nodes 中。
     */
    private String startNode;

    /**
     * 执行结束节点 ID，须存在于 nodes 中。
     */
    private String endNode;

    /**
     * 节点配置表：键为节点 ID，值为该节点的类型与运行参数。
     */
    private Map<String, NodeConfigDTO> nodes;

    /**
     * 普通边表：键为源节点 ID，值为其后继节点 ID 列表。
     */
    private Map<String, List<String>> edges;

    /**
     * 条件路由表：键为源节点 ID，值为该节点的条件分流配置。
     */
    private Map<String, ConditionalEdgeDTO> conditionalEdges;

    /**
     * 图中单个节点的配置：节点类型决定执行逻辑，properties/config 承载该类型专属参数。
     */
    @Data
    public static class NodeConfigDTO {
        /**
         * 节点展示名称。
         */
        private String nodeName;
        /**
         * 节点用途说明。
         */
        private String description;
        /**
         * 节点类型编码，须为已注册的节点类型（如 LLM、条件、意图等）。
         */
        private String nodeType;
        /**
         * 是否启用该节点；为空时加载按启用处理。
         */
        private Boolean enabled;
        /**
         * 节点执行超时（毫秒）；为空时加载按默认 30000 处理。
         */
        private Long timeout;
        /**
         * 节点失败后的重试次数；为空时加载按默认 0（不重试）处理。
         */
        private Integer retryCount;
        /**
         * 两次重试之间的间隔（毫秒）；为空时加载按默认 1000 处理。
         */
        private Long retryInterval;
        /**
         * 节点出错策略，如 THROW（抛错终止）；为空时加载按 THROW 处理。
         */
        private String errorStrategy;
        /**
         * 节点执行日志级别。
         */
        private String logLevel;
        /**
         * 节点业务属性（如提示词、模型、工具等类型专属入参），随图配置一并持久化。
         */
        private Map<String, Object> properties;
        /**
         * 节点附加配置，与 properties 合并后供节点运行时读取；同名键以 config 为准。
         */
        private Map<String, Object> config;
    }

    /**
     * 条件节点的分流配置：按条件取值经 nodeMappings 路由，未命中时走 defaultTarget。
     */
    @Data
    public static class ConditionalEdgeDTO {
        /**
         * 条件未命中任何映射时的默认目标节点 ID。
         */
        private String defaultTarget;
        /**
         * 条件取值到目标节点 ID 的映射表。
         */
        private Map<String, String> nodeMappings;
        /**
         * 条件判定方式，如意图编码匹配或分数区间路由，决定 nodeMappings 键的解释方式。
         */
        private String conditionType;
    }
}

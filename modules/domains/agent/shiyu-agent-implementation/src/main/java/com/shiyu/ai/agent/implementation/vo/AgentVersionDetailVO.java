package com.shiyu.ai.agent.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Agent 版本详情响应：含解析后的图配置与画布配置，供图编辑器回显。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentVersionDetailVO {

    /**
     * 版本主键 ID。
     */
    private Long id;

    /**
     * 所属 Agent 的业务标识。
     */
    private String agentId;

    /**
     * 版本号，如 v1.0.0。
     */
    private String versionNumber;

    /**
     * 版本变更说明。
     */
    private String description;

    /**
     * 版本状态码：0 草稿、1 已发布、2 已归档。
     */
    private Integer status;

    /**
     * 版本状态的中文描述，与 status 对应。
     */
    private String statusDesc;

    /**
     * 解析后的图结构配置；版本尚无图配置时为空。
     */
    private GraphConfigVO graphConfig;

    /**
     * 画布布局配置 JSON 原文（节点坐标等前端布局信息），不参与执行。
     */
    private String canvasConfig;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;

    /**
     * 最近修改时间。
     */
    private LocalDateTime updateTime;

    /**
     * 图结构配置的回显形态：nodes、edges、conditionalEdges 均为以节点 ID 为键的原始映射，结构与保存时一致。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GraphConfigVO {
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
}

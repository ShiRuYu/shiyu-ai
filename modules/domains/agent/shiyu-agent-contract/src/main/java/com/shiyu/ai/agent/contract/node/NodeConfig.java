package com.shiyu.ai.agent.contract.node;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.HashMap;
import java.util.Map;

/**
 * 单个图节点的运行配置：节点标识与类型、启停开关、单次执行超时、失败重试
 * （次数与间隔）、错误处理策略（THROW/IGNORE/DEFAULT）与日志级别；
 * 类型专属参数放 {@code properties} 或由各节点配置子类扩展字段。
 */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public class NodeConfig {

    /** 节点唯一标识 */
    @Builder.Default private String nodeId = "";

    /** 节点名称 */
    @Builder.Default private String nodeName = "";

    /** 节点描述 */
    @Builder.Default private String description = "";

    /** 节点类型 */
    @Builder.Default private NodeType nodeType = NodeType.DEFAULT;

    /** 是否启用 */
    @Builder.Default private Boolean enabled = true;

    /** 超时时间 (毫秒) */
    @Builder.Default private Long timeout = 30000L;

    /** 重试次数 */
    @Builder.Default private Integer retryCount = 0;

    /** 重试间隔 (毫秒) */
    @Builder.Default private Long retryInterval = 1000L;

    /** 自定义配置参数 */
    @Builder.Default private Map<String, Object> properties = new HashMap<>();

    /** 错误处理策略 */
    @Builder.Default private String errorStrategy = "THROW";

    /** 日志级别 */
    @Builder.Default private String logLevel = "INFO";
}

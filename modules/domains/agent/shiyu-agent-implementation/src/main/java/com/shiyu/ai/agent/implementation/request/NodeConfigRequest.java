package com.shiyu.ai.agent.implementation.request;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.util.Map;

/**
 * 向草稿版本图配置新增或修改单个节点的请求体。新增时以 nodeId 为键写入（同 ID 覆盖）；修改时仅非空字段生效。
 */
@Data
public class NodeConfigRequest {

    /**
     * 节点 ID，图内唯一，也是边与条件路由引用的键。
     */
    @NotBlank(message = "节点标识不能为空")
    private String nodeId;

    /**
     * 节点展示名称。
     */
    @NotBlank(message = "节点名称不能为空")
    private String nodeName;

    /**
     * 节点类型编码，须为已注册的节点类型；修改时为空表示不变更类型。
     */
    @NotBlank(message = "节点类型不能为空")
    private String nodeType;

    /**
     * 节点用途说明。
     */
    private String description;

    /**
     * 是否启用该节点；修改时为空表示不变更。
     */
    private Boolean enabled;

    /**
     * 节点执行超时（毫秒）；新增时为空保存为默认 30000。
     */
    private Long timeout;

    /**
     * 节点失败后的重试次数；新增时为空保存为默认 0（不重试）。
     */
    private Integer retryCount;

    /**
     * 两次重试之间的间隔（毫秒）；新增时为空保存为默认 1000，修改时为空表示不变更。
     */
    private Long retryInterval;

    /**
     * 节点出错策略，如 THROW（抛错终止）；新增时为空保存为 THROW。
     */
    private String errorStrategy;

    /**
     * 节点执行日志级别（如 INFO、DEBUG），随节点配置持久化；新增时为空保存为默认 INFO，修改时为空表示不变更。
     */
    private String logLevel;

    /**
     * 节点业务属性，随节点配置持久化并供运行时读取；新增时为空保存为空映射，修改时为空表示不变更。
     * 与 config 合并时同名键以 config 为准。
     */
    private Map<String, Object> properties;

    /**
     * 节点类型专属参数（如提示词、模型、工具），随节点配置持久化并供运行时读取。
     */
    private Map<String, Object> config;
}

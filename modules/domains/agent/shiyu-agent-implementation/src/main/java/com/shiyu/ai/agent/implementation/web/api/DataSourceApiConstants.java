package com.shiyu.ai.agent.implementation.web.api;

/**
 * 节点配置表单远程下拉的数据源接口路径常量，供节点类型元数据引用，前端按此拉取选项。
 */
public final class DataSourceApiConstants {

    private DataSourceApiConstants() {}

    /** AI平台管理（已启用平台列表） */
    public static final String PLATFORM_ENABLED = "/api/model/platforms/enabled";

    /** 按平台编码获取模型列表 */
    public static final String MODEL_BY_PLATFORM = "/api/model/model-configurations/platform/by-code?platformCode={platform}";

    /** Agent 列表（全部） */
    public static final String AGENT_LIST_ALL = "/api/agent/agents/options";
}

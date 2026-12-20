package com.shiyu.ai.agent.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Agent 摘要响应，用于分页列表与新增/修改后的回显，不含版本列表。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentVO {

    /**
     * Agent 定义主键 ID。
     */
    private Long id;

    /**
     * Agent 业务标识，执行与版本接口以此定位。
     */
    private String agentId;

    /**
     * Agent 展示名称。
     */
    private String name;

    /**
     * Agent 用途说明。
     */
    private String description;

    /**
     * 当前激活版本号；未激活过版本时为空。
     */
    private String currentVersion;

    /**
     * 启停状态：1 表示启用，其他值视为停用。
     */
    private Integer status;

    /** 扩展字段：该 Agent 当前版本所需的接口入参定义 */
    private Map<String, Object> extInfo;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;

    /**
     * 最近修改时间。
     */
    private LocalDateTime updateTime;
}

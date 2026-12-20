package com.shiyu.ai.agent.implementation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Agent 版本摘要响应，用于版本列表与复制/新建后的回显，不含图配置。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentVersionVO {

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
     * 创建时间。
     */
    private LocalDateTime createTime;

    /**
     * 最近修改时间。
     */
    private LocalDateTime updateTime;
}

package com.shiyu.ai.agent.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Agent 某版本的配置快照：graphConfig 为图结构 JSON、canvasConfig 为画布布局，
 * status 区分草稿/已发布/已归档，extInfo 保存该版本聚合的节点入参定义。
 */
@Data
public class AgentVersionBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;
    /** 所属租户标识。 */
    private Long tenantId;
    /** 所属 Agent 业务标识。 */
    private String agentId;
    /** 版本号。 */
    private String versionNumber;
    /** 版本说明。 */
    private String description;
    /** 版本状态编码（0 草稿、1 已发布、2 已归档）。 */
    private Integer status;
    /** 版本状态中文说明。 */
    private String statusDesc;
    /** 图结构配置 JSON（节点与边）。 */
    private String graphConfig;
    /** 画布布局配置，供编辑器还原节点位置。 */
    private String canvasConfig;

    /** 扩展字段：版本所有节点的入参定义 JSON */
    private String extInfo;

    /** 逻辑删除标记，查询只取未删除行。 */
    private String delFlag;
    /** 创建人。 */
    private String createBy;
    /** 创建时间。 */
    private LocalDateTime createTime;
    /** 最后修改人。 */
    private String updateBy;
    /** 最后修改时间。 */
    private LocalDateTime updateTime;
}

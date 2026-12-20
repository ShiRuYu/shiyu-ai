package com.shiyu.ai.agent.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.BaseEntity;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * Agent 定义主记录，与版本快照分离：以 agentId 为业务键，
 * currentVersion 指向当前生效版本，status 为 1 时才可被加载运行；
 * 创建/更新审计字段继承自 BaseEntity。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AgentDefBO extends BaseEntity {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;
    /** 所属租户标识。 */
    private Long tenantId;
    /** Agent 业务标识，图与版本均以此关联。 */
    private String agentId;
    /** Agent 名称。 */
    private String name;
    /** Agent 用途说明。 */
    private String description;
    /** 所属用户标识。 */
    private Long ownerId;
    /** 当前生效版本号。 */
    private String currentVersion;

    /** 扩展字段：聚合的节点入参定义 JSON */
    private String extInfo;

    /** 启用状态：1 为活跃且可被加载运行，创建时默认 1。 */
    private Integer status;
}

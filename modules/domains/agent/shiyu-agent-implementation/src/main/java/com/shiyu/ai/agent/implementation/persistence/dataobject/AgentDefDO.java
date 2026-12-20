package com.shiyu.ai.agent.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.common.mybatis.model.TenantEntity;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * agent_def 表行：智能体定义主记录，一行一个智能体，版本明细在 agent_version 表。
 * agentId 为智能体业务标识，currentVersion 指向当前生效的版本号，extInfo 存 JSON 形式的扩展配置。
 * 租户、审计与状态字段继承自 TenantEntity/BaseEntity：tenantId 隔离租户，status=1 表示启用，delFlag=0 表示未删除（删除走逻辑删除置 1）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "agent_def")
@AutoMapper(target = AgentDefBO.class, reverseConvertGenerate = true)
public class AgentDefDO extends TenantEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 自增主键。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 智能体业务标识，版本与意图均以此归属。
     */
    private String agentId;

    /**
     * 智能体名称，管理端分页按此模糊搜索、启用列表按此排序。
     */
    private String name;

    /**
     * 智能体用途说明。
     */
    private String description;

    /**
     * 当前生效的版本号，对应 agent_version.version_number。
     */
    private String currentVersion;

    /**
     * JSON 形式的扩展配置文本。
     */
    private String extInfo;
}

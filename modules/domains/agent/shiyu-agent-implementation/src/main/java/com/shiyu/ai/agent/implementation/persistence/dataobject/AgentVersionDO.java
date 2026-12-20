package com.shiyu.ai.agent.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.common.mybatis.model.TenantEntity;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * agent_version 表行：智能体的一个已保存版本，同一 agentId 可有多行，以 versionNumber 区分。
 * graphConfig 存可执行的图结构 JSON，canvasConfig 存画布编辑态 JSON，extInfo 存各节点入参定义的 JSON。
 * 租户、审计与状态字段继承自 TenantEntity/BaseEntity：查询均带 tenantId 与 delFlag=0，删除走逻辑删除置 delFlag=1，列表按 createTime 倒序取最新版本在前。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table(value = "agent_version")
@AutoMapper(target = AgentVersionBO.class, reverseConvertGenerate = true)
public class AgentVersionDO extends TenantEntity {

    /**
     * 自增主键。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属智能体的业务标识。
     */
    private String agentId;

    /**
     * 版本号，与 agent_def.current_version 对应。
     */
    private String versionNumber;

    /**
     * 本版本的变更说明。
     */
    private String description;

    /**
     * 可执行图结构的 JSON 文本，加载运行时解析为节点与边。
     */
    private String graphConfig;

    /**
     * 画布编辑态的 JSON 文本，供前端回显布局。
     */
    private String canvasConfig;

    /** 扩展字段：版本所有节点的入参定义 (JSON) */
    private String extInfo;
}

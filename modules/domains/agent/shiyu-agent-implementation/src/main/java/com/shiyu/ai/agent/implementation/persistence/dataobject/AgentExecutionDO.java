package com.shiyu.ai.agent.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.common.mybatis.model.TenantEntity;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * agent_execution 表行：智能体的一次运行记录，从启动到成功、失败、暂停或取消的整个生命周期共用一行。
 * executionId 为执行业务标识，agentId 与 version 确定所跑的智能体及版本，userId、sessionId 标记发起用户与会话，lastCheckpointId 指向最近一次持久化的检查点。
 * 继承 TenantEntity：tenantId 隔离租户；此处的 status 是执行状态码（0 运行中、1 成功、2 失败、3 已暂停、4 已取消），暂停/恢复靠对该列的条件更新（CAS）防并发抢占。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("agent_execution")
@AutoMapper(target = AgentExecutionBO.class, reverseConvertGenerate = true)
public class AgentExecutionDO extends TenantEntity {

    /**
     * 自增主键。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 执行业务标识，状态 CAS 更新与检查点关联的定位键。
     */
    private String executionId;

    /**
     * 所跑智能体的业务标识。
     */
    private String agentId;

    /**
     * 所跑的智能体版本号。
     */
    private String version;

    /**
     * 发起执行的用户标识。
     */
    private Long userId;

    /**
     * 所属会话标识，同一会话可有多轮执行。
     */
    private String sessionId;

    /**
     * 执行推进到的节点标识。
     */
    private String nodeId;

    /**
     * 上述节点的类型编码。
     */
    private String nodeType;

    /** 与本次执行持久关联的最近一个检查点标识。 */
    private String lastCheckpointId;

    /**
     * 执行入参的文本记录。
     */
    private String inputData;

    /**
     * 执行产出的文本记录。
     */
    private String outputData;

    /**
     * 失败时的错误信息，成功时为空。
     */
    private String errorMessage;

    /**
     * 执行开始时间，历史列表的排序键。
     */
    private LocalDateTime startTime;

    /**
     * 执行结束时间，未结束时为空。
     */
    private LocalDateTime endTime;

    /**
     * 执行总耗时，单位毫秒。
     */
    private Long durationMs;
}

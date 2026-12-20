package com.shiyu.ai.agent.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.agent.implementation.domain.model.AgentCheckpointBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * agent_checkpoint 表行：一次执行在某个节点留下的状态快照，供暂停后恢复续跑时还原图状态。
 * checkpointId 为检查点业务标识，executionId 与 nodeId 定位其所属执行与产生节点，stateData 存状态的 JSON 文本。
 * 本类不继承 TenantEntity，tenantId 单独以 @Column(tenantId = true) 标注；仓储写入时强制覆写、查询与删除时显式带 tenant_id 条件。表无 status/delFlag，删除为物理删除。
 */
@Data
@Table("agent_checkpoint")
@AutoMapper(target = AgentCheckpointBO.class, reverseConvertGenerate = true)
public class AgentCheckpointDO implements Serializable {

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
     * 所属租户标识，仓储写入时强制覆写、查询时作过滤条件。
     */
    @Column(tenantId = true)
    private Long tenantId;

    /**
     * 检查点业务标识，按标识查询与删除的定位键。
     */
    private String checkpointId;

    /**
     * 所属执行的业务标识。
     */
    private String executionId;

    /**
     * 产生该快照的节点标识。
     */
    private String nodeId;

    /**
     * 图状态快照的 JSON 文本，恢复续跑时解析还原。
     */
    private String stateData;

    /**
     * 快照创建时间，取最近快照时作排序键。
     */
    private LocalDateTime createTime;
}

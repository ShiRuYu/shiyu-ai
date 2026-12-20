package com.shiyu.ai.agent.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.agent.implementation.domain.model.NodeExecutionBO;
import com.shiyu.ai.common.mybatis.model.TenantEntity;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * agent_node_execution 表行：一次执行中单个节点的运行记录，一次执行可对应多行。
 * executionId 归属到具体执行，nodeId 与 nodeType 定位节点，inputData/outputData 存节点入参与出参，errorMessage 存失败原因，retryCount 为已重试次数。
 * 租户、审计与状态字段继承自 TenantEntity/BaseEntity；仓储按 tenant_id + execution_id 查询并按 startTime 升序排列，还原节点执行顺序。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("agent_node_execution")
@AutoMapper(target = NodeExecutionBO.class, reverseConvertGenerate = true)
public class NodeExecutionDO extends TenantEntity {

    /**
     * 自增主键，条件更新的定位键之一。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属执行的业务标识。
     */
    private String executionId;

    /**
     * 节点标识。
     */
    private String nodeId;

    /**
     * 节点类型编码。
     */
    private String nodeType;

    /**
     * 节点入参的文本记录。
     */
    private String inputData;

    /**
     * 节点出参的文本记录。
     */
    private String outputData;

    /**
     * 节点失败时的错误信息。
     */
    private String errorMessage;

    /**
     * 节点开始时间，按执行查询时的排序键。
     */
    private LocalDateTime startTime;

    /**
     * 节点结束时间，未结束时为空。
     */
    private LocalDateTime endTime;

    /**
     * 节点耗时，单位毫秒。
     */
    private Long durationMs;

    /**
     * 该节点已重试次数。
     */
    private Integer retryCount;

    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}

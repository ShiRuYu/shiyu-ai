package com.shiyu.ai.agent.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 单个节点在一次执行中的运行记录：保存输入/输出、状态、错误、
 * 起止时间与重试次数，按执行标识查询整条链路的节点明细。
 */
@Data
public class NodeExecutionBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属租户标识。 */
    private Long tenantId;

    /** 所属执行标识。 */
    private String executionId;

    /** 节点标识。 */
    private String nodeId;

    /** 节点类型编码。 */
    private String nodeType;

    /** 执行状态编码（0 运行中、1 成功、2 失败、3 暂停、4 取消）。 */
    private Integer status;

    /** 状态中文说明。 */
    private String statusDesc;

    /** 节点输入快照。 */
    private String inputData;

    /** 节点输出快照。 */
    private String outputData;

    /** 失败时的错误信息。 */
    private String errorMessage;

    /** 节点开始时间。 */
    private LocalDateTime startTime;

    /** 节点结束时间。 */
    private LocalDateTime endTime;

    /** 节点耗时（毫秒）。 */
    private Long durationMs;

    /** 已重试次数。 */
    private Integer retryCount;

    /** 记录创建时间。 */
    private LocalDateTime createTime;
}

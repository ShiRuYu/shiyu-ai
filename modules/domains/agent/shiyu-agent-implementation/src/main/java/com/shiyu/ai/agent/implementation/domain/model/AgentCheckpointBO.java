package com.shiyu.ai.agent.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 图执行检查点的持久化行：暂停时按（执行、节点）保存公开状态的 JSON 快照，
 * 恢复时据此重建图状态；新格式在 JSON 内另含下一节点与类型提示。
 */
@Data
public class AgentCheckpointBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属租户标识。 */
    private Long tenantId;

    /** 检查点业务标识，恢复时按此查询。 */
    private String checkpointId;

    /** 所属执行标识。 */
    private String executionId;

    /** 保存检查点时所在的节点标识。 */
    private String nodeId;

    /** 公开图状态的 JSON 快照，新格式含下一节点与类型提示。 */
    private String stateData;

    /** 检查点保存时间。 */
    private LocalDateTime createTime;
}

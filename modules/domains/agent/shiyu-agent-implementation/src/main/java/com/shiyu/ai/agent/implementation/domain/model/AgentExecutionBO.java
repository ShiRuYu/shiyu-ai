package com.shiyu.ai.agent.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 单次节点执行历史行：节点开始时以运行中状态落库，结束时回填输出、
 * 状态（见 status 字段编码）、错误信息与耗时，供执行历史查询。
 */
@Data
public class AgentExecutionBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** ID */
    private Long id;

    /** 执行记录的唯一标识。 */
    private String executionId;

    /** 智能体标识。 */
    private String agentId;

    /** 版本号 */
    private String version;

    /** 用户 ID */
    private Long userId;

    /** 租户 ID */
    private Long tenantId;

    /** 会话 ID */
    private String sessionId;

    /** 节点 ID */
    private String nodeId;

    /** 节点类型 */
    private String nodeType;

    /** 与本次执行持久关联的最近一个检查点标识。 */
    private String lastCheckpointId;

    /** 输入数据（JSON） */
    private String inputData;

    /** 输出数据（JSON） */
    private String outputData;

    /** 状态（0运行中 1成功 2失败 3暂停 4取消） */
    private Integer status;

    /** 状态描述 */
    private String statusDesc;

    /** 错误信息 */
    private String errorMessage;

    /** 开始时间 */
    private LocalDateTime startTime;

    /** 结束时间 */
    private LocalDateTime endTime;

    /** 执行时长（毫秒） */
    private Long durationMs;

    /** 创建时间 */
    private LocalDateTime createTime;
}

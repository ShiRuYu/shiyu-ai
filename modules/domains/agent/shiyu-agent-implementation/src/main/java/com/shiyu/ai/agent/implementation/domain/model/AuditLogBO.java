package com.shiyu.ai.agent.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 审计日志行：审计事件被异步监听后落库，记录操作者、动作、目标、
 * 结果与耗时，写入失败只记日志不影响主流程。
 */
@Data
public class AuditLogBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 事件幂等键（信封 eventId），唯一索引防至少一次投递重投重复落库；可空。 */
    private String eventId;
    /** 所属租户标识。 */
    private Long tenantId;
    /** 操作用户标识。 */
    private Long userId;
    /** 审计动作名。 */
    private String action;
    /** 被操作对象类型。 */
    private String targetType;
    /** 被操作对象标识。 */
    private String targetId;
    /** 动作详情。 */
    private String detail;
    /** 操作来源 IP。 */
    private String ip;
    /** 执行结果。 */
    private String result;
    /** 失败时的错误信息。 */
    private String errorMsg;
    /** 动作耗时（毫秒）。 */
    private Long durationMs;
    /** 审计记录写入时间。 */
    private LocalDateTime createTime;
}

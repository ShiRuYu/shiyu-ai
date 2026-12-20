package com.shiyu.ai.governance.implementation.usage.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 一次模型调用的用量记录（领域对象），用量类型为 LLM 或 EMBEDDING 等。
 *
 * <p>以 tenantId 隔离租户统计；sourceType + sourceId 标识产生用量的业务事件，
 * 落库时与 tenantId 组成唯一键做幂等去重，correlationId 关联同一业务事件的链路。
 * 类型专属明细（平台/模型/token/费用等）放在 extInfo JSON 中，通用口径
 * （inputTokens/outputTokens/cost）同时冗余为结构化字段供聚合与配额统计。
 */
@Data
public class UsageRecordBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 记录主键，写入时由服务生成无连字符 UUID。 */
    private String id;

    /** 用量类型：LLM / EMBEDDING */
    private String usageType;

    /** 延迟（毫秒），所有类型通用 */
    private Long latencyMs;

    /** 用户 ID */
    private Long userId;

    /** 租户 ID，用于隔离用量与配额统计 */
    private Long tenantId;

    /** 产生用量的业务来源类型。 */
    private String sourceType;

    /** 产生用量的业务来源标识。 */
    private String sourceId;

    /** 用于幂等关联同一业务事件的关联标识。 */
    private String correlationId;

    /** 本次调用消耗的输入 token 数量。 */
    private Long inputTokens;

    /** 本次调用产生的输出 token 数量。 */
    private Long outputTokens;

    /** 本次调用产生的费用。 */
    private BigDecimal cost;

    /** 用量事件发生时间。 */
    private LocalDateTime occurredAt;

    /** 会话标识。 */
    private String sessionId;

    /** 类型专属字段（JSON），如 LLM 的 platform/model/tokens/cost，EMBEDDING 的 textLength/vectorCount */
    private String extInfo;

    /** 创建时间 */
    private LocalDateTime createTime;
}

package com.shiyu.ai.governance.implementation.usage.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.governance.implementation.usage.domain.model.UsageRecordBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * {@code governance_usage_record} 表的持久化对象，与 {@link UsageRecordBO} 自动互转。
 *
 * <p>tenantId 标注为租户列参与 MyBatis-Flex 租户隔离；表中
 * (tenant_id, source_type, source_id) 唯一约束是用量写入幂等去重的依据，
 * 重复写入同一业务事件会触发唯一键冲突。
 */
@Data
@Table("governance_usage_record")
@AutoMapper(target = UsageRecordBO.class, reverseConvertGenerate = true)
public class UsageRecordDO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 记录主键。 */
    @Id private String id;

    /** 用量类型：LLM / EMBEDDING */
    private String usageType;

    /** 延迟（毫秒），所有类型通用 */
    private Long latencyMs;

    /** 用户 ID */
    private Long userId;

    /** 租户 ID，用于隔离用量与配额统计 */
    @Column(tenantId = true)
    private Long tenantId;

    /** 产生用量的业务来源类型，与 tenantId、sourceId 组成幂等唯一键。 */
    private String sourceType;
    /** 产生用量的业务来源标识，与 tenantId、sourceType 组成幂等唯一键。 */
    private String sourceId;
    /** 关联同一业务事件的链路标识。 */
    private String correlationId;
    /** 本次调用消耗的输入 token 数。 */
    private Long inputTokens;
    /** 本次调用产生的输出 token 数。 */
    private Long outputTokens;
    /** 本次调用费用；费用未知时落 0，是否已知以 extInfo 的 costKnown 为准。 */
    private java.math.BigDecimal cost;
    /** 用量事件发生时间（UTC）。 */
    private LocalDateTime occurredAt;

    /** 会话 ID */
    private String sessionId;

    /** 类型专属字段（JSON），如 LLM 的 platform/model/tokens/cost，EMBEDDING 的 textLength/vectorCount */
    private String extInfo;

    /** 创建时间 */
    private LocalDateTime createTime;
}

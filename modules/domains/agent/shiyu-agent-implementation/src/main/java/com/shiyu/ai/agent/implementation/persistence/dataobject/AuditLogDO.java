package com.shiyu.ai.agent.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * observation_audit_log 表行：一条操作审计记录，只追加写入、本模块内不回读。
 * userId 为操作人，action 与 targetType/targetId 描述做了什么、作用于哪个对象，result/errorMsg/durationMs 记录成败与耗时，ip 为来源地址。
 * 本类不继承 TenantEntity，tenantId 单独以 @Column(tenantId = true) 标注；仓储写入前校验租户上下文一致且 userId 为正数，并强制覆写 tenantId。
 */
@Data
@Table("observation_audit_log")
@AutoMapper(target = AuditLogBO.class, reverseConvertGenerate = true)
public class AuditLogDO implements Serializable {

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
     * 所属租户标识，仓储写入时强制覆写。
     */
    /**
     * 事件幂等键（信封 eventId），唯一索引防重投重复落库；历史行可空。
     */
    private String eventId;
    @Column(tenantId = true)
    private Long tenantId;
    /**
     * 操作人用户标识，写入时要求为正数。
     */
    private Long userId;
    /**
     * 操作动作名称。
     */
    private String action;
    /**
     * 被操作对象的类型。
     */
    private String targetType;
    /**
     * 被操作对象的标识。
     */
    private String targetId;
    /**
     * 操作细节文本。
     */
    private String detail;
    /**
     * 操作来源 IP 地址。
     */
    private String ip;
    /**
     * 操作结果标记。
     */
    private String result;
    /**
     * 失败时的错误信息。
     */
    private String errorMsg;
    /**
     * 操作耗时，单位毫秒。
     */
    private Long durationMs;
    /**
     * 审计记录创建时间。
     */
    private LocalDateTime createTime;
}

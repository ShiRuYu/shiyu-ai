package com.shiyu.ai.knowledge.implementation.web.response;

import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeAuditLogBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审计日志的接口返回体，由 KnowledgeAuditLogBO 经 AutoMapper 映射，字段与审计记录一一对应。
 */
@Data
@AutoMapper(target = KnowledgeAuditLogBO.class)
public class KnowledgeAuditResponse {
    /**
     * 审计记录 ID。
     */
    private Long id;
    /**
     * 记录所属租户 ID。
     */
    private Long tenantId;
    /**
     * 操作发生的知识空间 ID，可为空。
     */
    private Long spaceId;
    /**
     * 被操作资源类型（如 SPACE/DOCUMENT）。
     */
    private String resourceType;
    /**
     * 被操作资源 ID。
     */
    private Long resourceId;
    /**
     * 动作编码（如 CREATE/DELETE/APPROVE）。
     */
    private String action;
    /**
     * 动作明细的 JSON 串，可为空。
     */
    private String detailJson;
    /**
     * 记录状态。
     */
    private Integer status;
    /**
     * 逻辑删除标记。
     */
    private Integer delFlag;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}

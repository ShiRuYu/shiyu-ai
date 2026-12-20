package com.shiyu.ai.agent.implementation.runtime.model;

import com.shiyu.ai.agent.contract.runtime.*;

import java.time.Instant;
import java.util.List;

/**
 * 提示词模板快照：按租户与所有者隔离，status 为 DRAFT/PUBLISHED，
 * variables 为声明或从正文提取的变量名列表；持久化于 AGENT_PROMPT_TEMPLATE 表。
 *
 * @param id 模板标识
 * @param tenantId 所属租户标识
 * @param ownerUserId 所有者用户标识
 * @param name 模板名称
 * @param template 含 {{变量}} 占位符的模板正文
 * @param variables 变量名列表
 * @param status 状态：DRAFT 或 PUBLISHED
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record PromptTemplate(
        String id,
        long tenantId,
        long ownerUserId,
        String name,
        String template,
        List<String> variables,
        String status,
        Instant createdAt,
        Instant updatedAt) {}

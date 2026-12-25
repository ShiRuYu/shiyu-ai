package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.common.foundation.utils.Ids;
import com.shiyu.ai.agent.implementation.runtime.model.PromptTemplate;
import com.shiyu.ai.agent.implementation.runtime.port.PromptTemplateRepository;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;
import com.shiyu.ai.kernel.context.TenantId;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 提示词模板服务：按租户与所有者隔离保存草稿/已发布模板到
 * AGENT_PROMPT_TEMPLATE 表（重启不丢），支持 {{变量}} 提取与预览渲染。
 */
@Service
public class PromptService {
    private static final Pattern VARIABLE =
            Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");

    /** 提示词模板仓储，模板落库读写均经此端口。 */
    private final PromptTemplateRepository templates;

    /**
     * 注入提示词模板仓储。
     *
     * @param templates 提示词模板仓储
     */
    public PromptService(PromptTemplateRepository templates) {
        this.templates = templates;
    }

    /**
     * 列出该租户下所有者的全部模板（不分草稿/已发布状态）。
     *
     * @param tenantId 租户标识，不可为空
     * @param ownerUserId 所有者用户标识
     * @return 模板列表，无匹配时为空列表
     */
    public List<PromptTemplate> list(TenantId tenantId, long ownerUserId) {
        requireTenant(tenantId);
        return templates.list(tenantId, ownerUserId);
    }

    /**
     * 新建 DRAFT 状态模板并落库。
     *
     * @param tenantId 租户标识，不可为空
     * @param ownerUserId 所有者用户标识
     * @param name 模板名称
     * @param template 含 {{变量}} 占位符的模板正文
     * @param variables 声明的变量名列表；为空时从 template 自动提取并去重
     * @return 新建草稿（含生成的标识与时间戳）
     */
    public PromptTemplate create(
            TenantId tenantId,
            long ownerUserId,
            String name,
            String template,
            List<String> variables) {
        long value = requireTenant(tenantId);
        Instant now = Instant.now();
        List<String> resolved =
                variables == null || variables.isEmpty()
                        ? extract(template)
                        : List.copyOf(variables);
        PromptTemplate prompt =
                new PromptTemplate(
                        Ids.hyphenated(),
                        value,
                        ownerUserId,
                        name,
                        template,
                        resolved,
                        "DRAFT",
                        now,
                        now);
        templates.insert(prompt);
        return prompt;
    }

    /**
     * 把模板状态改为 PUBLISHED 并刷新更新时间；
     * 模板不存在或租户/所有者不匹配时抛 IllegalArgumentException。
     *
     * @param id 模板标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @return 发布后的模板
     */
    public PromptTemplate publish(String id, TenantId tenantId, long ownerUserId) {
        PromptTemplate current = require(id, tenantId, ownerUserId);
        PromptTemplate value =
                new PromptTemplate(
                        current.id(),
                        current.tenantId(),
                        current.ownerUserId(),
                        current.name(),
                        current.template(),
                        current.variables(),
                        "PUBLISHED",
                        current.createdAt(),
                        Instant.now());
        if (templates.publish(value) != 1) {
            throw new IllegalArgumentException("prompt not found");
        }
        return value;
    }

    /**
     * 预览渲染：把 {{变量}} 替换为 variables 中对应值，缺失值替换为空串；
     * 占位符外的空白（含紧跟占位符的空白）原样保留。
     *
     * @param template 模板正文，为空时按空串处理
     * @param variables 变量取值，为空时全部按缺失处理
     * @return 渲染文本、按 TokenEstimator 口径估算的 token 数及模板变量列表
     */
    public PromptPreview preview(String template, Map<String, Object> variables) {
        String rendered = template == null ? "" : template;
        Matcher matcher = VARIABLE.matcher(rendered);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            Object value = variables == null ? null : variables.get(matcher.group(1));
            matcher.appendReplacement(
                    output, Matcher.quoteReplacement(value == null ? "" : String.valueOf(value)));
        }
        matcher.appendTail(output);
        return new PromptPreview(
                output.toString(), estimateTokens(output.toString()), extract(template));
    }

    /**
     * 删除模板；不存在或租户/所有者不匹配时抛 IllegalArgumentException。
     *
     * @param id 模板标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     */
    public void delete(String id, TenantId tenantId, long ownerUserId) {
        requireTenant(tenantId);
        if (templates.delete(id, tenantId, ownerUserId) != 1) {
            throw new IllegalArgumentException("prompt not found");
        }
    }

    private PromptTemplate require(String id, TenantId tenantId, long ownerUserId) {
        requireTenant(tenantId);
        return templates
                .find(id, tenantId, ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("prompt not found"));
    }

    private static long requireTenant(TenantId tenantId) {
        return Objects.requireNonNull(tenantId, "tenantId must not be null").value();
    }

    private List<String> extract(String template) {
        List<String> result = new ArrayList<>();
        if (template == null) return result;
        Matcher matcher = VARIABLE.matcher(template);
        while (matcher.find()) {
            String variable = matcher.group(1);
            if (!result.contains(variable)) {
                result.add(variable);
            }
        }
        return result;
    }

    private long estimateTokens(String value) {
        return TokenEstimator.estimateTokens(value);
    }

    /**
     * 预览结果。
     *
     * @param content 渲染后的文本
     * @param estimatedTokens 按 TokenEstimator 口径估算的 token 数
     * @param variables 模板中提取的变量名（去重、按出现顺序）
     */
    public record PromptPreview(String content, long estimatedTokens, List<String> variables) {}
}

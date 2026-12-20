package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeAuditService;
import com.shiyu.ai.knowledge.implementation.web.response.KnowledgeAuditResponse;

import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识平台审计日志查询端点（/api/knowledge/audits），类级要求 knowledge:list；只按当前租户分页读取，不提供写入。
 */
@RestController
@RequestMapping("/api/knowledge/audits")
@RequiredArgsConstructor
@Tag(name = "知识平台审计")
@SaCheckPermission("knowledge:list")
public class KnowledgeAuditController {

    /**
     * 审计日志分页查询服务。
     */
    private final KnowledgeAuditService auditService;

    /**
     * 分页列出当前租户的审计日志，可按知识空间过滤；pageSize 上限 100。
     *
     * @param pageNum 页码，从 1 开始，缺省 1
     * @param pageSize 每页条数，缺省 20，上限截断为 100
     * @param spaceId 知识空间 ID，为空时不限空间
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 审计日志分页，含资源、动作与明细 JSON
     */
    @GetMapping
    public Result<PageData<KnowledgeAuditResponse>> page(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) Long spaceId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(
                auditService.page(
                        ActorContextHttpAdapter.currentActor(),
                        pageNum,
                        Math.min(pageSize, 100),
                        spaceId));
    }
}

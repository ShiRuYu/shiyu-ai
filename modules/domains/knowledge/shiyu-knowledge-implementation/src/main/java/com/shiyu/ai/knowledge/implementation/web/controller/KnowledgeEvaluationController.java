package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.CaseView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.CreateCaseRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.RunRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.RunResult;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识检索评测端点（/api/knowledge/evaluations）：评测用例分页、创建、删除与整空间跑批。
 * 分页要求 knowledge:list，创建/跑批/删除要求 knowledge:edit；服务层另按空间角色校验。
 */
@RestController
@RequestMapping("/api/knowledge/evaluations")
@RequiredArgsConstructor
@Tag(name = "知识评测")
public class KnowledgeEvaluationController {

    /**
     * 评测用例维护与跑批计算服务。
     */
    private final KnowledgeEvaluationService service;

    /**
     * 分页列出指定空间的评测用例；需该空间 VIEWER，pageSize 上限 100。
     *
     * @param spaceId 知识空间 ID，必填
     * @param pageNum 页码，从 1 开始，缺省 1
     * @param pageSize 每页条数，缺省 20，上限截断为 100
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 评测用例分页
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping
    public Result<PageData<KnowledgeEvaluationService.CaseView>> page(
            @RequestParam Long spaceId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.page(currentActor(), pageNum, pageSize, spaceId));
    }

    /**
     * 在指定空间新建评测用例（问题、期望命中文档与期望答案）；需该空间 EDITOR。
     *
     * @param request 空间 ID、问题、期望文档 ID 串与期望答案
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 新建的评测用例视图
     */
    @PostMapping
    @SaCheckPermission("knowledge:edit")
    public Result<KnowledgeEvaluationService.CaseView> create(
            @RequestBody @Valid KnowledgeEvaluationService.CreateCaseRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.create(currentActor(), request));
    }

    /**
     * 对指定空间的全部评测用例（最多 1000 条）逐条跑检索并汇总 Recall@K、MRR 与引用准确率；需该空间 VIEWER。
     *
     * @param request 空间 ID 与 topK（缺省 5，截断到 1~100）
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 跑批结果，含用例数、平均指标与逐条明细
     */
    @PostMapping("/run")
    @SaCheckPermission("knowledge:edit")
    public Result<KnowledgeEvaluationService.RunResult> run(
            @RequestBody @Valid KnowledgeEvaluationService.RunRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.run(currentActor(), request));
    }

    /**
     * 删除评测用例；用例不存在时抛 ServiceException，需其所在空间 EDITOR。
     *
     * @param id 评测用例 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("knowledge:edit")
    public Result<Void> delete(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.delete(currentActor(), id);
        return Result.success();
    }

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }
}

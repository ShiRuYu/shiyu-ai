package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeJobService.JobView;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeJobService;

import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文档摄取与索引重建任务端点（/api/knowledge/ingestion-jobs）：分页、详情、取消与重试。
 * 读取要求 knowledge:document:list，取消/重试要求 knowledge:edit；服务层另按空间角色 VIEWER/EDITOR 校验。
 */
@RestController
@RequestMapping("/api/knowledge/ingestion-jobs")
@RequiredArgsConstructor
@Tag(name = "知识任务")
public class KnowledgeJobController {

    /**
     * 摄取/重建任务的查询、取消与重试服务。
     */
    private final KnowledgeJobService service;

    /**
     * 分页列出当前租户的摄取与索引重建任务，可按空间与任务状态过滤；pageSize 上限 100。
     *
     * @param pageNum 页码，从 1 开始，缺省 1
     * @param pageSize 每页条数，缺省 20，上限截断为 100
     * @param spaceId 知识空间 ID，为空时不限空间
     * @param status 任务状态编码，为空时不过滤
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 任务视图分页
     */
    @SaCheckPermission("knowledge:document:list")
    @GetMapping
    public Result<PageData<KnowledgeJobService.JobView>> page(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) Long spaceId,
            @RequestParam(required = false) String status,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(
                service.page(currentActor(), pageNum, Math.min(pageSize, 100), spaceId, status));
    }

    /**
     * 按 ID 读取任务详情（阶段、进度与错误信息）；需任务所在空间 VIEWER。
     *
     * @param id 任务 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 任务视图
     */
    @SaCheckPermission("knowledge:document:list")
    @GetMapping("/{id}")
    public Result<KnowledgeJobService.JobView> get(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.get(currentActor(), id));
    }

    /**
     * 取消未终结的任务，需任务所在空间 EDITOR；已成功或已取消的任务拒绝取消，状态并发变化时提示刷新。
     *
     * @param id 任务 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @PostMapping("/{id}/cancel")
    @SaCheckPermission("knowledge:edit")
    public Result<Void> cancel(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.cancel(currentActor(), id);
        return Result.success();
    }

    /**
     * 重试失败或已取消的任务：重置为 PENDING/QUEUED 并清进度与错误，需任务所在空间 EDITOR；其他状态拒绝。
     *
     * @param id 任务 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @PostMapping("/{id}/retry")
    @SaCheckPermission("knowledge:edit")
    public Result<Void> retry(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.retry(currentActor(), id);
        return Result.success();
    }

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }
}

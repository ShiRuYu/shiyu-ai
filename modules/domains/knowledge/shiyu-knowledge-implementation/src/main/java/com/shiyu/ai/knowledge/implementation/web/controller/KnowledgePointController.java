package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService.CreatePointRequest;
import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService.PointView;
import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService.UpdatePointRequest;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;
import com.shiyu.ai.knowledge.implementation.web.response.KnowledgeGraphResponse;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.infrastructure.point.KnowledgePointService;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识点端点：空间内分页、详情、图谱邻居、创建、更新与删除。
 * 读取要求 knowledge:list，创建要求 knowledge:create，更新要求 knowledge:edit，删除要求 knowledge:delete；
 * 服务层另按空间角色 VIEWER/EDITOR 校验。
 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@Tag(name = "知识点")
public class KnowledgePointController {

    /**
     * 知识点的查询、图谱组装与增删改服务。
     */
    private final KnowledgePointService service;

    /**
     * 按空间分页列出知识点，可按关键词与分类过滤；需该空间 VIEWER，pageSize 上限 100。
     *
     * @param spaceId 知识空间 ID
     * @param pageNum 页码，从 1 开始，缺省 1
     * @param pageSize 每页条数，缺省 20，上限截断为 100
     * @param keyword 名称/编码等关键词，为空时不过滤
     * @param category 分类，为空时不过滤
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 知识点视图分页
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/spaces/{spaceId}/points")
    public Result<PageData<KnowledgePointService.PointView>> page(
            @PathVariable Long spaceId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(
                service.page(currentActor(), spaceId, pageNum, pageSize, keyword, category));
    }

    /**
     * 按 ID 读取知识点详情；需其所在空间 VIEWER。
     *
     * @param id 知识点 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 知识点视图
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/points/{id}")
    public Result<KnowledgePointService.PointView> get(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.get(currentActor(), id));
    }

    /**
     * 组装知识点的图谱邻居：自身加上直接前置、后续与相关知识点。
     *
     * @param id 知识点 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 图谱响应，含中心知识点与三类邻居列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/points/{id}/graph")
    public Result<com.shiyu.ai.knowledge.implementation.web.response.KnowledgeGraphResponse> graph(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.graph(currentActor(), id));
    }

    /**
     * 在指定空间新建知识点；空间内编码不得重复，需该空间 EDITOR。
     *
     * @param spaceId 知识空间 ID
     * @param request 编码、名称、描述、难度等级、分类与标签
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 新建的知识点视图
     */
    @PostMapping("/spaces/{spaceId}/points")
    @SaCheckPermission("knowledge:create")
    public Result<KnowledgePointService.PointView> create(
            @PathVariable Long spaceId,
            @RequestBody @Valid KnowledgePointService.CreatePointRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.create(currentActor(), spaceId, request));
    }

    /**
     * 按非空字段更新知识点的名称、描述、难度、分类与标签，未传字段保持不变；需其所在空间 EDITOR。
     *
     * @param id 知识点 ID
     * @param request 要更新的字段，空字段不生效
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 更新后的知识点视图
     */
    @PutMapping("/points/{id}")
    @SaCheckPermission("knowledge:edit")
    public Result<KnowledgePointService.PointView> update(
            @PathVariable Long id,
            @RequestBody @Valid KnowledgePointService.UpdatePointRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.update(currentActor(), id, request));
    }

    /**
     * 删除知识点，并同步移除其图谱节点、全部知识关系与文档关联；需其所在空间 EDITOR。
     *
     * @param id 知识点 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @DeleteMapping("/points/{id}")
    @SaCheckPermission("knowledge:delete")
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

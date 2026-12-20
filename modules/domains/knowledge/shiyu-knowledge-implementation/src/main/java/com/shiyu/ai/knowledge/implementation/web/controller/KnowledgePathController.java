package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.infrastructure.path.KnowledgePathService;

import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * 知识点学习路径只读端点：目标知识点的拓扑学习顺序、未掌握前置与两点间路径；类级要求 knowledge:list，服务层另按空间 VIEWER 校验。
 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@Tag(name = "知识路径")
@SaCheckPermission("knowledge:list")
public class KnowledgePathController {

    /**
     * 基于知识图谱的路径与前置计算服务。
     */
    private final KnowledgePathService service;

    /**
     * 生成到达目标知识点的学习路径：对其前置依赖做拓扑排序，目标排在最后。
     *
     * @param pointId 目标知识点 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 按学习先后排列的知识点 ID 列表
     */
    @GetMapping("/points/{pointId}/path")
    public Result<List<Long>> path(
            @PathVariable Long pointId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.generatePath(currentActor(), pointId));
    }

    /**
     * 列出目标知识点尚未掌握的前置知识：拓扑顺序中剔除目标自身与已掌握集合。
     *
     * @param pointId 目标知识点 ID
     * @param masteredIds 已掌握的知识点 ID 集合，为空时返回全部前置
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 尚未掌握的前置知识点 ID 列表，按学习先后排列
     */
    @GetMapping("/points/{pointId}/prerequisites")
    public Result<List<Long>> prerequisites(
            @PathVariable Long pointId,
            @RequestParam(required = false, defaultValue = "") Set<Long> masteredIds,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(
                service.findMissingPrerequisites(currentActor(), pointId, masteredIds));
    }

    /**
     * 查找两个知识点之间的一条关系路径；两点须属于同一知识空间，无通路时返回空列表。
     *
     * @param fromId 起点知识点 ID
     * @param toId 终点知识点 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 从起点到终点的知识点 ID 列表
     */
    @GetMapping("/points/path")
    public Result<List<Long>> findPath(
            @RequestParam Long fromId,
            @RequestParam Long toId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.findPath(currentActor(), fromId, toId));
    }

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }
}

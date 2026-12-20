package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeRelationService.RelationView;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeRelationService;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.constraints.NotNull;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识点之间有向关系的维护端点：列出某点的入/出关系、新增一条关系、按类型删除一条关系。
 * 读取要求 knowledge:list，增删要求 knowledge:relation；服务层另按空间角色 VIEWER/EDITOR 校验。
 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@Tag(name = "知识关系")
public class KnowledgeRelationController {

    /**
     * 知识关系的查询、新增（含防环校验）与删除服务。
     */
    private final KnowledgeRelationService service;

    /**
     * 列出与知识点相连的全部关系（含以其为源与为目标的，去重）；需其所在空间 VIEWER。
     *
     * @param pointId 知识点 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 关系视图列表，无关系时为空列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/points/{pointId}/relations")
    public Result<List<KnowledgeRelationService.RelationView>> list(
            @PathVariable Long pointId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.list(currentActor(), pointId));
    }

    /**
     * 新增一条知识点关系：请求体 sourceId 须与路径 pointId 一致，两点须同空间且不得自指，
     * 前置关系还须不形成循环依赖；权重缺省 1.0。
     *
     * @param pointId 源知识点 ID
     * @param request 源/目标知识点 ID、关系类型与可选权重
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @PostMapping("/points/{pointId}/relations")
    @SaCheckPermission("knowledge:relation")
    public Result<Void> create(
            @PathVariable Long pointId,
            @RequestBody RelationRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        if (!pointId.equals(request.sourceId())) {
            throw new ServiceException("sourceId 必须与路径中的 pointId 一致");
        }
        service.addRelation(
                currentActor(),
                request.sourceId(),
                request.targetId(),
                request.type(),
                request.weight());
        return Result.success();
    }

    /**
     * 删除源到目标的指定类型关系，并同步移除图谱边；需源知识点所在空间 EDITOR。
     *
     * @param pointId 源知识点 ID
     * @param targetId 目标知识点 ID
     * @param type 关系类型（PRE/NEXT/INCLUDE/RELATED/SIMILAR/BELONG）
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @DeleteMapping("/points/{pointId}/relations/{targetId}")
    @SaCheckPermission("knowledge:relation")
    public Result<Void> delete(
            @PathVariable Long pointId,
            @PathVariable Long targetId,
            RelationType type,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.removeRelation(currentActor(), pointId, targetId, type);
        return Result.success();
    }

    /**
     * 新增知识关系的请求：sourceId 须与路径 pointId 一致，targetId 为目标知识点，type 为关系类型，weight 可选。
     */
    public record RelationRequest(
            @NotNull Long sourceId,
            @NotNull Long targetId,
            @NotNull RelationType type,
            Double weight) {}

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }
}

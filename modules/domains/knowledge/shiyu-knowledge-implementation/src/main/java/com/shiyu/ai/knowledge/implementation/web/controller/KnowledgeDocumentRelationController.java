package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService.DocumentRelationRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService.DocumentRelationView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService.DocumentSummary;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识点与文档、文档与文档之间关联的维护端点。
 * 读取要求 knowledge:list，整体替换要求 knowledge:edit；服务层另按空间角色 VIEWER/EDITOR 校验，
 * 且被关联双方须属于同一空间（文档间关联还须同一租户）。
 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@Tag(name = "知识点文档关系")
public class KnowledgeDocumentRelationController {

    /**
     * 文档关联的查询与整体替换服务。
     */
    private final KnowledgeDocumentRelationService service;

    /**
     * 列出与知识点关联的同空间文档摘要；需知识点所在空间 VIEWER。
     *
     * @param pointId 知识点 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 关联文档摘要列表，无关联时为空列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/points/{pointId}/documents")
    public Result<List<KnowledgeDocumentRelationService.DocumentSummary>> list(
            @PathVariable Long pointId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.listDocuments(currentActor(), pointId));
    }

    /**
     * 整体替换知识点关联的文档集合：先删旧关联再按给定集合重建，空集合即清空；需空间 EDITOR。
     *
     * @param pointId 知识点 ID
     * @param request 目标文档 ID 集合（去重、忽略空值）与统一的关系类型
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @PutMapping("/points/{pointId}/documents")
    @SaCheckPermission("knowledge:edit")
    public Result<Void> replace(
            @PathVariable Long pointId,
            @RequestBody @Valid ReplaceRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.replaceDocuments(
                currentActor(), pointId, request.documentIds(), request.relationType());
        return Result.success();
    }

    /**
     * 列出文档已关联的知识点 ID；需文档所在空间 VIEWER。
     *
     * @param documentId 文档 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 已关联的知识点 ID 列表，无关联时为空列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/documents/{documentId}/points")
    public Result<List<Long>> listPoints(
            @PathVariable Long documentId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.listPointIds(currentActor(), documentId));
    }

    /**
     * 整体替换文档关联的知识点集合：先删旧关联再按给定集合重建，空集合即清空；需空间 EDITOR。
     *
     * @param documentId 文档 ID
     * @param request 目标知识点 ID 集合（去重、忽略空值）与统一的关系类型
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @PutMapping("/documents/{documentId}/points")
    @SaCheckPermission("knowledge:edit")
    public Result<Void> replacePoints(
            @PathVariable Long documentId,
            @RequestBody @Valid ReplacePointsRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.replacePoints(
                currentActor(), documentId, request.pointIds(), request.relationType());
        return Result.success();
    }

    /**
     * 列出文档指向其他文档的关联（含目标文档标识与关系类型）；需文档所在空间 VIEWER。
     *
     * @param documentId 源文档 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 文档间关联视图列表，无关联时为空列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/documents/{documentId}/relations")
    public Result<List<KnowledgeDocumentRelationService.DocumentRelationView>>
            listDocumentRelations(
                    @PathVariable Long documentId,
                    @RequestHeader(
                                    value = KnowledgeApiVersion.HEADER,
                                    defaultValue = KnowledgeApiVersion.CURRENT)
                            String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.listDocumentRelations(currentActor(), documentId));
    }

    /**
     * 整体替换文档指向其他文档的关联集合；目标不得为文档自身，且须与源文档同租户、同空间，需空间 EDITOR。
     *
     * @param documentId 源文档 ID
     * @param request 目标文档 ID 与各自关系类型的列表，空列表即清空
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @PutMapping("/documents/{documentId}/relations")
    @SaCheckPermission("knowledge:edit")
    public Result<Void> replaceDocumentRelations(
            @PathVariable Long documentId,
            @RequestBody @Valid ReplaceDocumentRelationsRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.replaceDocumentRelations(currentActor(), documentId, request.relations());
        return Result.success();
    }

    /**
     * 按知识点替换关联文档的请求：documentIds 为目标文档集合，relationType 为统一关系类型。
     */
    public record ReplaceRequest(@NotNull List<Long> documentIds, String relationType) {}

    /**
     * 按文档替换关联知识点的请求：pointIds 为目标知识点集合，relationType 为统一关系类型。
     */
    public record ReplacePointsRequest(@NotNull List<Long> pointIds, String relationType) {}

    /**
     * 替换文档间关联的请求：relations 为目标文档 ID 与关系类型的列表。
     */
    public record ReplaceDocumentRelationsRequest(
            @NotNull List<KnowledgeDocumentRelationService.DocumentRelationRequest> relations) {}

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }
}

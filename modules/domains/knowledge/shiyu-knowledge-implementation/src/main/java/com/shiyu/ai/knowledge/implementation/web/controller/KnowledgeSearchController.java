package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService.HybridHit;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识检索与索引重建端点：空间内混合检索要求 knowledge:list 且需空间 VIEWER，
 * 重建索引要求 knowledge:index:rebuild 且需空间 ADMIN。
 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@Tag(name = "知识检索")
public class KnowledgeSearchController {

    /**
     * 混合检索执行与空间索引重建服务。
     */
    private final KnowledgeIndexService indexService;
    /**
     * 检索/重建前的空间角色校验（VIEWER/ADMIN）。
     */
    private final KnowledgeSpaceService spaceService;

    /**
     * 在指定空间内检索：先校验空间 VIEWER，再按模式（缺省 HYBRID）做混合检索；模式不支持时抛 ServiceException。
     *
     * @param request 空间 ID、查询文本、检索模式、topK（缺省 5）、相似度阈值（缺省 0）与是否重排
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 检索响应，含空间 ID、实际模式与命中列表
     */
    @SaCheckPermission("knowledge:list")
    @PostMapping("/search")
    public Result<SearchResponse> search(
            @RequestBody @Valid SearchRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        ActorContext actor = currentActor();
        spaceService.requireAccess(
                request.spaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        String mode =
                request.mode() == null || request.mode().isBlank()
                        ? "HYBRID"
                        : request.mode().trim().toUpperCase(java.util.Locale.ROOT);
        RetrievalMode retrievalMode = RetrievalMode.fromCode(mode);
        if (retrievalMode == null) {
            throw new ServiceException("不支持的检索模式: " + request.mode());
        }
        double threshold = request.threshold() == null ? 0D : request.threshold();
        List<KnowledgeIndexService.HybridHit> hits =
                indexService.hybridSearch(
                        actor,
                        request.spaceId(),
                        request.query(),
                        retrievalMode,
                        request.topK() == null ? 5 : request.topK(),
                        threshold,
                        Boolean.TRUE.equals(request.rerank()));
        return Result.success(new SearchResponse(request.spaceId(), mode, hits));
    }

    /**
     * 同步重建指定空间的索引并发布新版本；需该空间 ADMIN，已有重建在进行时抛 ServiceException。
     *
     * @param request 要重建索引的知识空间 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 成功发布的索引版本
     */
    @PostMapping("/index-jobs/rebuild")
    @SaCheckPermission("knowledge:index:rebuild")
    public Result<Long> rebuild(
            @RequestBody @Valid RebuildRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        ActorContext actor = currentActor();
        spaceService.requireAccess(request.spaceId(), KnowledgeSpaceService.SpaceRole.ADMIN, actor);
        return Result.success(indexService.rebuild(actor.tenantId(), request.spaceId()));
    }

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }

    /**
     * 空间内检索请求：spaceId 与 query 必填，mode 缺省 HYBRID，topK 取 1~100，threshold 取 0~1，rerank 表示是否重排。
     */
    public record SearchRequest(
            @NotNull Long spaceId,
            @NotBlank String query,
            String mode,
            @Min(1) @Max(100) Integer topK,
            @jakarta.validation.constraints.DecimalMin("0.0")
                    @jakarta.validation.constraints.DecimalMax("1.0")
                    Double threshold,
            Boolean rerank) {}

    /**
     * 检索响应：spaceId 为检索空间，mode 为实际生效模式，hits 为命中列表。
     */
    public record SearchResponse(
            Long spaceId, String mode, List<KnowledgeIndexService.HybridHit> hits) {}

    /**
     * 索引重建请求：spaceId 为要重建索引的知识空间 ID。
     */
    public record RebuildRequest(@NotNull Long spaceId) {}
}

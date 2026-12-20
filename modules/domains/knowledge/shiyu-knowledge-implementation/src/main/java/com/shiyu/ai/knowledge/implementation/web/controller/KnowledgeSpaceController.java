package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.CreateSpaceRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.DifficultyScaleView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.MemberRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.MemberView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.UpdateSpaceRequest;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;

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

import java.util.List;

/**
 * 知识空间端点（/api/knowledge/spaces）：分页、可见空间选项、详情、难度量表、创建、更新、删除、成员维护与默认空间确保。
 * 读取要求 knowledge:list，创建与默认空间要求 knowledge:create，更新与成员替换要求 knowledge:edit，删除要求 knowledge:delete；
 * 服务层对更新/删除/成员另要求空间 ADMIN。
 */
@RestController
@RequestMapping("/api/knowledge/spaces")
@RequiredArgsConstructor
@Tag(name = "知识空间")
public class KnowledgeSpaceController {

    /**
     * 知识空间与成员的查询、维护服务。
     */
    private final KnowledgeSpaceService service;

    /**
     * 分页列出当前租户内调用者可见的知识空间，可按关键词与领域编码过滤；pageSize 上限 100。
     *
     * @param pageNum 页码，从 1 开始，缺省 1
     * @param pageSize 每页条数，缺省 20，上限截断为 100
     * @param keyword 名称/编码等关键词，为空时不过滤
     * @param domainCode 领域编码（如 EDUCATION），为空时不过滤
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 知识空间视图分页
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping
    public Result<PageData<KnowledgeSpaceService.SpaceView>> page(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String domainCode,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(
                service.page(
                        currentActor(), pageNum, Math.min(pageSize, 100), keyword, domainCode));
    }

    /**
     * 列出调用者有 VIEWER 及以上权限的全部启用空间，供下拉选择；无版本头校验。
     *
     * @return 可见知识空间视图列表，无可见空间时为空列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/options")
    public Result<List<KnowledgeSpaceService.SpaceView>> options() {
        return Result.success(service.accessibleSpaces(currentActor()));
    }

    /**
     * 按 ID 读取知识空间详情；需该空间 VIEWER。
     *
     * @param id 知识空间 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 知识空间视图
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/{id}")
    public Result<KnowledgeSpaceService.SpaceView> get(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.get(currentActor(), id));
    }

    /**
     * 读取空间绑定的难度量表及其等级列表；需该空间 VIEWER，未配置有效量表时抛 ServiceException。
     *
     * @param id 知识空间 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 难度量表视图，含等级列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/{id}/difficulty-scale")
    public Result<KnowledgeSpaceService.DifficultyScaleView> difficultyScale(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.difficultyScale(currentActor(), id));
    }

    /**
     * 新建知识空间：租户内编码不得重复，访问/审核/绑定模式等未传时取服务层缺省值。
     *
     * @param request 编码、名称、领域、描述、访问/审核/绑定模式与难度量表等
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 新建的知识空间视图
     */
    @PostMapping
    @SaCheckPermission("knowledge:create")
    public Result<KnowledgeSpaceService.SpaceView> create(
            @RequestBody @Valid KnowledgeSpaceService.CreateSpaceRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.create(currentActor(), request));
    }

    /**
     * 按非空字段更新空间的名称、描述、领域、访问/审核/绑定模式、量表与索引配置；需该空间 ADMIN。
     *
     * @param id 知识空间 ID
     * @param request 要更新的字段，空字段不生效
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 更新后的知识空间视图
     */
    @PutMapping("/{id}")
    @SaCheckPermission("knowledge:edit")
    public Result<KnowledgeSpaceService.SpaceView> update(
            @PathVariable Long id,
            @RequestBody @Valid KnowledgeSpaceService.UpdateSpaceRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.update(currentActor(), id, request));
    }

    /**
     * 删除知识空间，需该空间 ADMIN；默认空间不可删，仍含知识点或文档时拒绝，须先清空内容。
     *
     * @param id 知识空间 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @DeleteMapping("/{id}")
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

    /**
     * 列出空间的成员授权（主体类型、主体 ID 与空间角色）；需该空间 ADMIN。
     *
     * @param id 知识空间 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 成员授权列表，无成员时为空列表
     */
    @SaCheckPermission("knowledge:list")
    @GetMapping("/{id}/members")
    public Result<List<KnowledgeSpaceService.MemberView>> members(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.members(currentActor(), id));
    }

    /**
     * 整体替换空间成员授权，需该空间 ADMIN；替换后至少保留一名 ADMIN，主体类型与角色须为支持值。
     *
     * @param id 知识空间 ID
     * @param members 新的成员授权列表（主体类型、主体 ID、空间角色）
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @PutMapping("/{id}/members")
    @SaCheckPermission("knowledge:edit")
    public Result<Void> replaceMembers(
            @PathVariable Long id,
            @RequestBody @Valid List<KnowledgeSpaceService.MemberRequest> members,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        service.replaceMembers(currentActor(), id, members);
        return Result.success();
    }

    /**
     * 确保当前租户的默认知识空间存在：已存在则补齐领域编码并归并遗留数据，不存在则按租户可见、直发模式创建。
     *
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 默认知识空间视图
     */
    @SaCheckPermission("knowledge:create")
    @PostMapping("/default")
    public Result<KnowledgeSpaceService.SpaceView> ensureDefault(
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(service.ensureDefaultSpace(currentActor()));
    }

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }
}

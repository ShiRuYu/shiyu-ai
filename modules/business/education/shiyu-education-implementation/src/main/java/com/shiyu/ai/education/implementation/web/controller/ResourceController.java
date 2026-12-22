package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.ResourceService;
import com.shiyu.ai.education.implementation.web.dto.ResourceResponse;
import com.shiyu.ai.education.implementation.web.request.ResourceRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 学习资源接口（{@code /api/education/resource}）：资源条目（名称、类型、链接等元数据）
 * 的增删改查与按学科/类型筛选；文件内容本身经教育资源内容接口打开。
 * 读操作要求 {@code edu:resource:list}，新建与修改要求 {@code edu:resource:upload}，
 * 删除要求 {@code edu:resource:delete}；数据限于登录租户。
 */
@Slf4j
@RestController
@RequestMapping("/resource")
@RequiredArgsConstructor
public class ResourceController {

    /** 学习资源服务。 */
    private final ResourceService resourceService;

    /**
     * 按 ID 取资源详情，限当前租户。
     *
     * @param id 资源 ID
     * @return 资源信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:resource:list")
    @GetMapping("/{id}")
    public Result<ResourceResponse> getById(@PathVariable Long id) {
        return Result.success(resourceService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 分页列出当前租户的学习资源。
     *
     * @param pageNum 页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 资源分页数据（含总数）
     */
    @SaCheckPermission("edu:resource:list")
    @GetMapping
    public Result<PageData<ResourceResponse>> list(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(
                resourceService.page(ActorContextHttpAdapter.currentActor(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize)));
    }

    /**
     * 按学科编码列出资源，不分页。
     *
     * @param subjectCode 学科编码，如 {@code MATH}
     * @return 该学科下的资源列表
     */
    @SaCheckPermission("edu:resource:list")
    @GetMapping("/subject")
    public Result<List<ResourceResponse>> listBySubjectCode(@RequestParam String subjectCode) {
        return Result.success(
                resourceService.listBySubjectCode(
                        ActorContextHttpAdapter.currentActor(), subjectCode));
    }

    /**
     * 按资源类型列出资源，不分页；类型口径与资源 type 字段一致。
     *
     * @param type 资源类型编码
     * @return 该类型的资源列表
     */
    @SaCheckPermission("edu:resource:list")
    @GetMapping("/type")
    public Result<List<ResourceResponse>> listByType(@RequestParam String type) {
        return Result.success(
                resourceService.listByType(ActorContextHttpAdapter.currentActor(), type));
    }

    /**
     * 新建资源条目，名称、类型与链接必填，状态为空时默认 1；
     * 本接口只登记元数据，不接收文件上传。
     *
     * @param request 名称、类型、学科年级、难度、封面、链接与描述等字段
     * @return 新建的资源（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:resource:upload")
    public Result<ResourceResponse> create(@Valid @RequestBody ResourceRequest request) {
        return Result.success(
                resourceService.create(ActorContextHttpAdapter.currentActor(), request));
    }

    /**
     * 修改资源条目；路径 ID 覆盖请求体 id，资源不存在时抛业务异常。
     *
     * @param id 资源 ID
     * @param request 修改后的资源字段，名称、类型与链接必填
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:resource:upload")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody ResourceRequest request) {
        request.setId(id);
        resourceService.update(ActorContextHttpAdapter.currentActor(), request);
        return Result.success();
    }

    /**
     * 删除资源条目并级联清理知识点关联，限当前租户；资源不存在时抛业务异常，不删除存储中的文件内容。
     *
     * @param id 资源 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:resource:delete")
    public Result<Void> delete(@PathVariable Long id) {
        resourceService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

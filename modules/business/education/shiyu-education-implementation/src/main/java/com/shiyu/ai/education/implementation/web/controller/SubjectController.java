package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.SubjectService;
import com.shiyu.ai.education.implementation.web.dto.SubjectResponse;
import com.shiyu.ai.education.implementation.web.request.SubjectRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 学科接口（{@code /api/education/subject}）：学科字典的增删改查，及按编码、
 * 学段查询。读操作要求 {@code edu:subject:list}，写操作分别要求
 * {@code create/edit/delete} 权限；数据限于登录租户。学科编码是课程、教材、
 * 题目等处 subjectCode 的取值来源。
 */
@Slf4j
@RestController
@RequestMapping("/subject")
@RequiredArgsConstructor
public class SubjectController {

    /** 学科服务。 */
    private final SubjectService subjectService;

    /**
     * 按 ID 取学科详情，限当前租户。
     *
     * @param id 学科 ID
     * @return 学科信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:subject:list")
    @GetMapping("/{id}")
    public Result<SubjectResponse> getById(@PathVariable Long id) {
        return Result.success(subjectService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 按学科编码取学科，如 {@code MATH}。
     *
     * @param code 学科编码
     * @return 学科信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:subject:list")
    @GetMapping("/code")
    public Result<SubjectResponse> getByCode(@RequestParam String code) {
        return Result.success(
                subjectService.getByCode(ActorContextHttpAdapter.currentActor(), code));
    }

    /**
     * 分页列出当前租户的学科。
     *
     * @param pageNum 页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 学科分页数据（含总数）
     */
    @SaCheckPermission("edu:subject:list")
    @GetMapping
    public Result<PageData<SubjectResponse>> list(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(
                subjectService.page(ActorContextHttpAdapter.currentActor(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize)));
    }

    /**
     * 按学段列出学科，不分页；学段口径与学科 gradeLevel 字段一致。
     *
     * @param gradeLevel 学段标识
     * @return 该学段的学科列表
     */
    @SaCheckPermission("edu:subject:list")
    @GetMapping("/grade-level")
    public Result<List<SubjectResponse>> listByGradeLevel(@RequestParam String gradeLevel) {
        return Result.success(
                subjectService.listByGradeLevel(
                        ActorContextHttpAdapter.currentActor(), gradeLevel));
    }

    /**
     * 新建学科，编码与名称必填，状态为空时默认 1。
     *
     * @param request 编码、名称、学段、描述、图标、排序与状态
     * @return 新建的学科（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:subject:create")
    public Result<SubjectResponse> create(@Valid @RequestBody SubjectRequest request) {
        return Result.success(
                subjectService.create(ActorContextHttpAdapter.currentActor(), request));
    }

    /**
     * 修改学科字段；路径 ID 覆盖请求体 id，学科不存在时抛业务异常。
     *
     * @param id 学科 ID
     * @param request 修改后的学科字段，编码与名称必填
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:subject:edit")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody SubjectRequest request) {
        request.setId(id);
        subjectService.update(ActorContextHttpAdapter.currentActor(), request);
        return Result.success();
    }

    /**
     * 删除学科，限当前租户；学科不存在或编码仍被课程、教材、题目等引用时拒绝删除。
     *
     * @param id 学科 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:subject:delete")
    public Result<Void> delete(@PathVariable Long id) {
        subjectService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

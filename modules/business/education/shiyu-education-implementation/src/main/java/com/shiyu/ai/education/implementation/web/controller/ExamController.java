package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.ExamService;
import com.shiyu.ai.education.implementation.web.dto.ExamResponse;
import com.shiyu.ai.education.implementation.web.request.ExamRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 考试接口（{@code /api/education/exam}）：考试的增删改查与按学科/教师筛选，
 * 只管考试本身的配置，不管组卷与作答。读操作要求 {@code edu:exam:list}，
 * 写操作分别要求 {@code create/edit/delete} 权限；数据限于登录租户，
 * 且仅草稿状态（status=0）的考试可改可删。
 */
@Slf4j
@RestController
@RequestMapping("/exam")
@RequiredArgsConstructor
public class ExamController {

    /** 考试服务。 */
    private final ExamService examService;

    /**
     * 按 ID 取考试详情，限当前租户。
     *
     * @param id 考试 ID
     * @return 考试信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:exam:list")
    @GetMapping("/{id}")
    public Result<ExamResponse> getById(@PathVariable Long id) {
        return Result.success(examService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 分页列出当前租户的考试。
     *
     * @param pageNum 页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 考试分页数据（含总数）
     */
    @SaCheckPermission("edu:exam:list")
    @GetMapping
    public Result<PageData<ExamResponse>> list(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(
                examService.page(ActorContextHttpAdapter.currentActor(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize)));
    }

    /**
     * 按学科编码列出考试，不分页。
     *
     * @param subjectCode 学科编码，如 {@code MATH}
     * @return 该学科下的考试列表
     */
    @SaCheckPermission("edu:exam:list")
    @GetMapping("/subject")
    public Result<List<ExamResponse>> listBySubjectCode(@RequestParam String subjectCode) {
        return Result.success(
                examService.listBySubjectCode(ActorContextHttpAdapter.currentActor(), subjectCode));
    }

    /**
     * 列出某位教师名下的考试，不分页。
     *
     * @param teacherId 教师 ID
     * @return 该教师的考试列表
     */
    @SaCheckPermission("edu:exam:list")
    @GetMapping("/teacher")
    public Result<List<ExamResponse>> listByTeacherId(@RequestParam Long teacherId) {
        return Result.success(
                examService.listByTeacherId(ActorContextHttpAdapter.currentActor(), teacherId));
    }

    /**
     * 新建考试，状态强制置为草稿（status=0），请求体中的 status 不生效；
     * 名称、类型、学科、年级、时长与总分必填。
     *
     * @param request 考试名称、类型、学科、年级、教师、时长、总分与起止时间
     * @return 新建的草稿考试（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:exam:create")
    public Result<ExamResponse> create(@Valid @RequestBody ExamRequest request) {
        return Result.success(examService.create(ActorContextHttpAdapter.currentActor(), request));
    }

    /**
     * 修改草稿考试的配置字段；已发布等非草稿状态拒绝修改并抛业务异常，
     * 考试不存在时抛业务异常。路径 ID 覆盖请求体 id。
     *
     * @param id 考试 ID
     * @param request 修改后的考试字段，必填项同新建
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:exam:edit")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody ExamRequest request) {
        request.setId(id);
        examService.update(ActorContextHttpAdapter.currentActor(), request);
        return Result.success();
    }

    /**
     * 删除草稿考试并级联清理试卷组成；非草稿状态、不存在或已有学生作答时拒绝删除并抛业务异常。
     *
     * @param id 考试 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:exam:delete")
    public Result<Void> delete(@PathVariable Long id) {
        examService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

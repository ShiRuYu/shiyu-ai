package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.QuestionService;
import com.shiyu.ai.education.implementation.web.dto.QuestionResponse;
import com.shiyu.ai.education.implementation.web.request.QuestionRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 题库接口（{@code /api/education/question}）：题目的增删改查与按学科年级、
 * 难度、题型筛选。读操作要求 {@code edu:question:list}，写操作分别要求
 * {@code create/edit/delete} 权限；数据限于登录租户。题目分公开练习题与
 * 考试私有题（purpose），私有题不应经练习渠道下发。
 */
@Slf4j
@RestController
@RequestMapping("/question")
@RequiredArgsConstructor
public class QuestionController {

    /** 题目服务。 */
    private final QuestionService questionService;

    /**
     * 分页列出当前租户的题目。
     *
     * @param pageNum 页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 题目分页数据（含总数）
     */
    @SaCheckPermission("edu:question:list")
    @GetMapping
    public Result<PageData<QuestionResponse>> list(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(
                questionService.page(ActorContextHttpAdapter.currentActor(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize)));
    }

    /**
     * 按 ID 取题目详情（含答案与解析），限当前租户；因含答案，仅应开放给
     * 有题库管理权限的角色。
     *
     * @param id 题目 ID
     * @return 题目信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:question:list")
    @GetMapping("/{id}")
    public Result<QuestionResponse> getById(@PathVariable Long id) {
        return Result.success(questionService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 按学科列出题目，可再按年级收窄；年级不传时不限年级。不分页。
     *
     * @param subjectCode 学科编码，如 {@code MATH}
     * @param grade 年级数值，可空
     * @return 符合条件的题目列表
     */
    @SaCheckPermission("edu:question:list")
    @GetMapping("/subject-grade")
    public Result<List<QuestionResponse>> listBySubjectAndGrade(
            @RequestParam String subjectCode, @RequestParam(required = false) Integer grade) {
        return Result.success(
                questionService.listBySubjectAndGrade(
                        ActorContextHttpAdapter.currentActor(), subjectCode, grade));
    }

    /**
     * 按难度列出题目，不分页。
     *
     * @param difficulty 难度数值，与题目 difficulty 字段同口径
     * @return 该难度的题目列表
     */
    @SaCheckPermission("edu:question:list")
    @GetMapping("/difficulty")
    public Result<List<QuestionResponse>> listByDifficulty(@RequestParam Integer difficulty) {
        return Result.success(
                questionService.listByDifficulty(
                        ActorContextHttpAdapter.currentActor(), difficulty));
    }

    /**
     * 按题型列出题目，题型须为 {@code CHOICE/FILL/SOLVE/JUDGE/ESSAY/EXPERIMENT}
     * 之一，无效值由服务层抛业务异常。不分页。
     *
     * @param type 题型编码
     * @return 该题型的题目列表
     */
    @SaCheckPermission("edu:question:list")
    @GetMapping("/type")
    public Result<List<QuestionResponse>> listByType(@RequestParam String type) {
        return Result.success(
                questionService.listByType(ActorContextHttpAdapter.currentActor(), type));
    }

    /**
     * 新建题目。标题、题型、学科、年级、难度与答案必填；purpose 为空时
     * 按公开练习题（PRACTICE）保存，状态为空时默认 1。
     *
     * @param request 题干、题型、用途、学科年级、难度、选项、答案与解析等字段
     * @return 新建的题目（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:question:create")
    public Result<QuestionResponse> create(@Valid @RequestBody QuestionRequest request) {
        return Result.success(
                questionService.create(ActorContextHttpAdapter.currentActor(), request));
    }

    /**
     * 修改题目字段；purpose 创建后不可变更，传入与现值不同的用途会抛业务异常，
     * 须新建题目。路径 ID 覆盖请求体 id，题目不存在时抛业务异常。
     *
     * @param id 题目 ID
     * @param request 修改后的题目字段，必填项同新建
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:question:edit")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody QuestionRequest request) {
        request.setId(id);
        questionService.update(ActorContextHttpAdapter.currentActor(), request);
        return Result.success();
    }

    /**
     * 删除题目并级联清理知识点关联，限当前租户；题目不存在或已被试卷/学习记录引用时拒绝删除。
     *
     * @param id 题目 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:question:delete")
    public Result<Void> delete(@PathVariable Long id) {
        questionService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

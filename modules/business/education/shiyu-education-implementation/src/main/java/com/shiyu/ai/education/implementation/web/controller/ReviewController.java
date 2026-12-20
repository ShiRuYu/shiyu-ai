package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.ReviewService;
import com.shiyu.ai.education.implementation.application.StudentAccessGuard;
import com.shiyu.ai.education.implementation.web.dto.CompleteReviewRequest;
import com.shiyu.ai.education.implementation.web.dto.ReviewTaskResponse;
import com.shiyu.ai.education.implementation.web.request.ReviewRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 复习任务接口（{@code /api/education/review}）：按知识点安排的复习任务的增删改查、
 * 今日任务与完成登记。全部端点共用 {@code edu:review:list} 权限（含写操作）；
 * 租户取自登录上下文，{@code studentId} 由调用方传入，经 {@code StudentAccessGuard} 校验绑定：
 * 平台管理员与 {@code super}/{@code admin} 角色可代查，其余登录用户仅可访问本人
 * （档案 {@code userId}）或其子女（档案 {@code parentId}）的数据。
 */
@Slf4j
@RestController
@RequestMapping("/review")
@RequiredArgsConstructor
public class ReviewController {

    /** 复习任务服务。 */
    private final ReviewService reviewService;

    /** 学生数据访问守卫：校验 studentId 与登录用户的绑定关系。 */
    private final StudentAccessGuard studentAccessGuard;

    /**
     * 按 ID 取复习任务详情，限当前租户。
     *
     * @param id 复习任务 ID
     * @return 复习任务信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:review:list")
    @GetMapping("/{id}")
    public Result<ReviewTaskResponse> getById(@PathVariable Long id) {
        return Result.success(reviewService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 列出指定学生今日到期的复习任务。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 今日复习任务列表
     */
    @SaCheckPermission("edu:review:list")
    @GetMapping("/today")
    public Result<List<ReviewTaskResponse>> listTodayTasks(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(reviewService.listTodayTasks(actor, studentId));
    }

    /**
     * 按状态列出指定学生的复习任务，状态编码：0 待复习、1 复习中、2 已完成、
     * 3 未通过、4 已过期。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @param status 复习状态编码，必填
     * @return 该状态下的复习任务列表
     */
    @SaCheckPermission("edu:review:list")
    @GetMapping
    public Result<List<ReviewTaskResponse>> list(
            @RequestParam Long studentId, @RequestParam Integer status) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(
                reviewService.listByStudentAndStatus(actor, studentId, status));
    }

    /**
     * 新建复习任务，学生与知识点必填；复习日期为空默认今天，轮次为空默认第 1 轮，
     * 状态为空默认待复习（0）。学生 ID 取自请求体。幂等去重：同租户同学生同知识点
     * 同复习日期已有任务时不新增，返回已存任务，重复提交不产生重复任务。
     *
     * @param request 学生、知识点、复习日期、轮次、状态与结果分数
     * @return 新建的复习任务（含生成的 ID）；去重命中时为已存任务
     */
    @PostMapping
    @SaCheckPermission("edu:review:list")
    public Result<ReviewTaskResponse> create(@Valid @RequestBody ReviewRequest request) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, request.getStudentId());
        return Result.success(reviewService.create(actor, request));
    }

    /**
     * 修改复习任务；请求体中为空的字段保持原值（含完成时间，非空才覆盖）。
     * 路径 ID 覆盖请求体 id，任务不存在时抛错。
     *
     * @param id 复习任务 ID
     * @param request 要修改的字段，学生与知识点仍须非空（校验要求）
     * @return 无业务数据，成功时仅返回成功状态
     */
    @SaCheckPermission("edu:review:list")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody ReviewRequest request) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, request.getStudentId());
        request.setId(id);
        reviewService.update(actor, request);
        return Result.success();
    }

    /**
     * 登记复习完成：将任务置为已完成（状态 2），写入结果分数与当前完成时间；
     * 任务不存在时静默无操作。
     *
     * @param id 复习任务 ID，查询参数传入
     * @param request 完成结果，取其中的 resultScore 作为结果分数
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PostMapping("/complete")
    @SaCheckPermission("edu:review:list")
    public Result<Void> complete(
            @RequestParam Long id, @Valid @RequestBody CompleteReviewRequest request) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, request.studentId());
        reviewService.complete(actor, id, request.resultScore());
        return Result.success();
    }

    /**
     * 删除复习任务，限当前租户。
     *
     * @param id 复习任务 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @SaCheckPermission("edu:review:list")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        reviewService.delete(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

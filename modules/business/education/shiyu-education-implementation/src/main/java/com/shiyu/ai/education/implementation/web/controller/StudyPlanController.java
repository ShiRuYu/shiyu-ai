package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.StudyPlanService;
import com.shiyu.ai.education.implementation.application.StudentAccessGuard;
import com.shiyu.ai.education.implementation.web.dto.DailyTaskResponse;
import com.shiyu.ai.education.implementation.web.dto.StudyPlanResponse;
import com.shiyu.ai.education.implementation.web.request.StudyPlanRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 学习计划接口（{@code /api/education/study-plan}）：计划的增删改查、进行中计划与
 * 今日任务查询。全部端点共用 {@code edu:plan:list} 权限（含写操作）；
 * 租户取自登录上下文，{@code studentId} 由调用方传入，经 {@code StudentAccessGuard} 校验绑定：
 * 平台管理员与 {@code super}/{@code admin} 角色可代查，其余登录用户仅可访问本人
 * （档案 {@code userId}）或其子女（档案 {@code parentId}）的数据。
 */
@Slf4j
@RestController
@RequestMapping("/study-plan")
@RequiredArgsConstructor
public class StudyPlanController {

    /** 学习计划服务，含计划下每日任务的查询。 */
    private final StudyPlanService studyPlanService;

    /** 学生数据访问守卫：校验 studentId 与登录用户的绑定关系。 */
    private final StudentAccessGuard studentAccessGuard;

    /**
     * 按 ID 取学习计划详情，限当前租户。
     *
     * @param id 学习计划 ID
     * @return 计划信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:plan:list")
    @GetMapping("/{id}")
    public Result<StudyPlanResponse> getById(@PathVariable Long id) {
        return Result.success(studyPlanService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 列出指定学生的全部学习计划（不限状态）。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 该生的学习计划列表
     */
    @SaCheckPermission("edu:plan:list")
    @GetMapping("/student")
    public Result<List<StudyPlanResponse>> listByStudentId(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(studyPlanService.listByStudentId(actor, studentId));
    }

    /**
     * 列出指定学生进行中的学习计划（状态为进行中）。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 进行中的学习计划列表
     */
    @SaCheckPermission("edu:plan:list")
    @GetMapping("/active")
    public Result<List<StudyPlanResponse>> listActiveByStudent(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(studyPlanService.listActiveByStudent(actor, studentId));
    }

    /**
     * 汇总指定学生全部计划下今日到期的每日任务；该生无计划时返回空列表。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 今日任务列表（含知识点、计划日期与状态）
     */
    @SaCheckPermission("edu:plan:list")
    @GetMapping("/today-tasks")
    public Result<List<DailyTaskResponse>> getTodayTasks(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(studyPlanService.getTodayTasks(actor, studentId));
    }

    /**
     * 新建学习计划，学生 ID 必填；状态强制置为进行中，请求体中的 status 不生效，
     * 起止日期为空时不写入。学生 ID 取自请求体。
     *
     * @param request 学生、计划名称与起止日期
     * @return 新建的学习计划（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:plan:list")
    public Result<StudyPlanResponse> create(@Valid @RequestBody StudyPlanRequest request) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, request.getStudentId());
        return Result.success(studyPlanService.create(actor, request));
    }

    /**
     * 修改学习计划的名称、起止日期与状态，为空的字段保持原值；status 为数字字符串
     * （0 进行中、1 已完成、2 已放弃），非数字会抛转换异常。学生归属不可经本接口变更。
     * 路径 ID 覆盖请求体 id，计划不存在时抛业务异常。
     *
     * @param id 学习计划 ID
     * @param request 要修改的字段，学生 ID 仍须非空（校验要求）
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:plan:list")
    public Result<Void> update(
            @PathVariable Long id, @Valid @RequestBody StudyPlanRequest request) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, request.getStudentId());
        request.setId(id);
        studyPlanService.update(actor, request);
        return Result.success();
    }

    /**
     * 删除学习计划并级联清理计划项，限当前租户；计划不存在时抛业务异常。
     *
     * @param id 学习计划 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:plan:list")
    public Result<Void> delete(@PathVariable Long id) {
        studyPlanService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

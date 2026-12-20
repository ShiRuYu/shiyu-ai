package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.AnalyticsService;
import com.shiyu.ai.education.implementation.application.StudentAccessGuard;
import com.shiyu.ai.education.implementation.web.dto.*;
import com.shiyu.ai.education.implementation.web.dto.StudyRecordResponse;
import com.shiyu.ai.education.implementation.web.request.StudyRecordRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 学习分析接口（{@code /api/education/analytics}），类级要求 {@code edu:analytics} 权限。
 * 租户取自登录上下文；{@code studentId} 由调用方传入，经 {@code StudentAccessGuard} 校验绑定：
 * 平台管理员与 {@code super}/{@code admin} 角色可代查，其余登录用户仅可访问本人
 * （档案 {@code userId}）或其子女（档案 {@code parentId}）的数据。
 */
@Slf4j
@RestController
@RequestMapping("/analytics")
@RequiredArgsConstructor
@SaCheckPermission("edu:analytics")
public class AnalyticsController {

    /** 学习记录与能力分析服务，数据按登录租户隔离。 */
    private final AnalyticsService analyticsService;

    /** 学生数据访问守卫：校验 studentId 与登录用户的绑定关系。 */
    private final StudentAccessGuard studentAccessGuard;

    /**
     * 列出指定学生的全部学习记录（学习/练习/复习/考试流水），不分页。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 该生在当前租户内的学习记录列表
     */
    @GetMapping("/records")
    public Result<List<StudyRecordResponse>> listRecordsByStudent(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(analyticsService.listRecordsByStudent(actor, studentId));
    }

    /**
     * 列出指定学生在某个知识点上的学习记录，用于下钻查看单点练习轨迹。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @param knowledgeId 知识点 ID
     * @return 该生在该知识点上的学习记录列表
     */
    @GetMapping("/records/knowledge")
    public Result<List<StudyRecordResponse>> listRecordsByStudentAndKnowledge(
            @RequestParam Long studentId, @RequestParam Long knowledgeId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(
                analyticsService.listRecordsByStudentAndKnowledge(actor, studentId, knowledgeId));
    }

    /**
     * 新增一条学习记录。请求体经 Bean Validation 校验，记录类型须为
     * {@code LEARN/PRACTICE/REVIEW/EXAM} 之一，否则服务层抛业务异常；租户取自登录上下文。
     *
     * @param record 学生、知识点、记录类型及可选题目/分数/正确率/用时
     * @return 落库后的学习记录（含生成的 ID）
     */
    @PostMapping("/record-create")
    public Result<StudyRecordResponse> createRecord(@Valid @RequestBody StudyRecordRequest record) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, record.getStudentId());
        return Result.success(analyticsService.createRecord(actor, record));
    }

    /**
     * 返回指定学生在某知识点上的六维能力雷达（记忆、理解、应用、分析、评价、创造）
     * 与综合掌握度；尚无能力数据时各维度为 0。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @param knowledgeId 知识点 ID
     * @return 六维能力值与综合掌握度
     */
    @GetMapping("/ability-radar")
    public Result<AbilityRadarResponse> getAbilityRadar(
            @RequestParam Long studentId, @RequestParam Long knowledgeId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(
                analyticsService.getAbilityRadar(actor, studentId, knowledgeId));
    }

    /**
     * 汇总指定学生的学习总览：学习天数、学过/练过的知识点数、练习题数、
     * 平均正确率与累计学习时长；无记录时各项为 0。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 学习总览指标
     */
    @GetMapping("/overview")
    public Result<OverviewResponse> getOverview(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(analyticsService.getOverview(actor, studentId));
    }

    /**
     * 列出指定学生的薄弱知识点：综合掌握度低于 60 的知识点，按掌握度升序。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 薄弱知识点及各自掌握度，掌握度最低者在前
     */
    @GetMapping("/weak-points")
    public Result<List<WeakPointResponse>> getWeakPoints(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(analyticsService.getWeakPoints(actor, studentId));
    }

    /**
     * 返回最近 7 天（含今天）每天的学习记录条数，用于绘制学习趋势。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 7 个日期与对应记录条数，两组数组按下标对齐
     */
    @GetMapping("/trend")
    public Result<TrendResponse> getTrend(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(analyticsService.getTrend(actor, studentId));
    }
}

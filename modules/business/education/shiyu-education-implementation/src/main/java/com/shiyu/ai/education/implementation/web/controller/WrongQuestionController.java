package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.WrongQuestionService;
import com.shiyu.ai.education.implementation.application.StudentAccessGuard;
import com.shiyu.ai.education.implementation.web.dto.WrongQuestionResponse;
import com.shiyu.ai.education.implementation.web.request.WrongQuestionRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 错题本接口（{@code /api/education/wrong-question}），类级要求 {@code edu:wrong-question}
 * 权限，读写共用同一权限。租户取自登录上下文，{@code studentId} 由调用方传入，经 {@code StudentAccessGuard} 校验绑定：
 * 平台管理员与 {@code super}/{@code admin} 角色可代查，其余登录用户仅可访问本人
 * （档案 {@code userId}）或其子女（档案 {@code parentId}）的数据。
 */
@Slf4j
@RestController
@RequestMapping("/wrong-question")
@RequiredArgsConstructor
@SaCheckPermission("edu:wrong-question")
public class WrongQuestionController {

    /** 错题本服务。 */
    private final WrongQuestionService wrongQuestionService;

    /** 学生数据访问守卫：校验 studentId 与登录用户的绑定关系。 */
    private final StudentAccessGuard studentAccessGuard;

    /**
     * 按 ID 取错题记录详情，限当前租户。
     *
     * @param id 错题记录 ID
     * @return 错题记录；不存在时服务层返回空数据
     */
    @GetMapping("/{id}")
    public Result<WrongQuestionResponse> getById(@PathVariable Long id) {
        return Result.success(
                wrongQuestionService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 列出指定学生的全部错题记录，不分页。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 该生的错题记录列表
     */
    @GetMapping("/student")
    public Result<List<WrongQuestionResponse>> listByStudentId(@RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(wrongQuestionService.listByStudentId(actor, studentId));
    }

    /**
     * 登记一条错题，学生与题目必填；连续答对次数为空默认 0 并钳制到 0-2，
     * 状态由次数推导（2 为已攻克 0，否则待攻克 1），请求状态不采纳。
     * 学生 ID 取自请求体；本接口不做同题去重，重复登记会产生多条记录。
     *
     * @param request 学生、题目、知识点、学生作答与连续答对次数
     * @return 新建的错题记录（含生成的 ID）
     */
    @PostMapping
    public Result<WrongQuestionResponse> create(@Valid @RequestBody WrongQuestionRequest request) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, request.getStudentId());
        return Result.success(wrongQuestionService.create(actor, request));
    }

    /**
     * 修改错题记录的学生、题目、知识点、作答与连续答对次数（为空按 0、钳制到 0-2，
     * 状态由次数推导，请求状态不采纳）；路径 ID 覆盖请求体 id，记录不存在时静默无操作。
     *
     * @param id 错题记录 ID
     * @param request 修改后的错题字段，学生与题目必填
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    public Result<Void> update(
            @PathVariable Long id, @Valid @RequestBody WrongQuestionRequest request) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, request.getStudentId());
        request.setId(id);
        wrongQuestionService.update(actor, request);
        return Result.success();
    }

    /**
     * 删除错题记录，限当前租户。
     *
     * @param id 错题记录 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        wrongQuestionService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

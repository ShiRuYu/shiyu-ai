package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaCheckLogin;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.StudentService;
import com.shiyu.ai.education.implementation.web.dto.StudentResponse;
import com.shiyu.ai.education.implementation.web.request.StudentRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

/**
 * 学生档案接口（{@code /api/education/students}）：学生档案的增删改查。
 * {@code /me} 仅需登录，按登录用户查本人档案；其余端点要求
 * {@code edu:student:list/create/update/delete} 等管理权限。数据限于登录租户。
 */
@Slf4j
@RestController
@RequestMapping("/students")
@RequiredArgsConstructor
public class StudentController {

    /** 学生档案服务。 */
    private final StudentService studentService;

    /** 返回当前租户内与已认证用户关联的学生信息。 */
    @SaCheckLogin
    @GetMapping("/me")
    public Result<StudentResponse> getMe() {
        ActorContext current = actor();
        return Result.success(studentService.getByUserId(current, current.userId().value()));
    }

    /**
     * 分页列出当前租户的学生档案。
     *
     * @param pageNum 页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 学生档案分页数据（含总数）
     */
    @SaCheckPermission("edu:student:list")
    @GetMapping
    public Result<PageData<StudentResponse>> list(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(studentService.page(actor(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize)));
    }

    /**
     * 按学生 ID 取档案详情，限当前租户。
     *
     * @param id 学生 ID
     * @return 学生档案；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:student:list")
    @GetMapping("/{id}")
    public Result<StudentResponse> getById(@PathVariable Long id) {
        return Result.success(studentService.getById(actor(), id));
    }

    /**
     * 按平台用户 ID 查其关联的学生档案（与 {@code /me} 的区别是可查他人，
     * 故要求管理权限）。
     *
     * @param userId 平台用户 ID
     * @return 该用户关联的学生档案；未关联时服务层返回空数据
     */
    @SaCheckPermission("edu:student:list")
    @GetMapping("/user")
    public Result<StudentResponse> getByUserId(@RequestParam Long userId) {
        return Result.success(studentService.getByUserId(actor(), userId));
    }

    /**
     * 新建学生档案并关联平台用户；姓名、用户 ID 与年级必填，状态为空时默认 1。
     * 租户取自登录上下文，不接受请求指定。
     *
     * @param request 姓名、关联用户、学号、年级、学段、学校与班级等字段
     * @return 新建的学生档案（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:student:create")
    public Result<StudentResponse> create(@Valid @RequestBody StudentRequest request) {
        return Result.success(studentService.create(actor(), request));
    }

    /**
     * 修改学生档案；路径 ID 覆盖请求体 id，档案不存在时抛业务异常。
     *
     * @param id 学生 ID
     * @param request 修改后的档案字段，姓名、用户 ID 与年级必填
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:student:update")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody StudentRequest request) {
        request.setId(id);
        studentService.update(actor(), request);
        return Result.success();
    }

    /**
     * 删除学生档案，限当前租户；档案不存在或已有学习数据时拒绝删除，不删除关联的平台用户账号。
     *
     * @param id 学生 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:student:delete")
    public Result<Void> delete(@PathVariable Long id) {
        studentService.deleteById(actor(), id);
        return Result.success();
    }

    private ActorContext actor() {
        return ActorContextHttpAdapter.currentActor();
    }
}

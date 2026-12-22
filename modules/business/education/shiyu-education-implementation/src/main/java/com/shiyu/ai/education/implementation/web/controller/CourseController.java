package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.CourseService;
import com.shiyu.ai.education.implementation.application.StudentAccessGuard;
import com.shiyu.ai.education.implementation.web.dto.CourseResponse;
import com.shiyu.ai.education.implementation.web.request.CourseRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 课程接口（{@code /api/education/course}）：课程增删改查与按学科/年级筛选。
 * 读操作要求 {@code edu:course:list}，写操作分别要求 {@code create/edit/delete} 权限；
 * 数据限于登录租户。
 */
@Slf4j
@RestController
@RequestMapping("/course")
@RequiredArgsConstructor
public class CourseController {

    /** 课程服务。 */
    private final CourseService courseService;

    /** 学生数据访问守卫：校验 studentId 与登录用户的绑定关系。 */
    private final StudentAccessGuard studentAccessGuard;

    /**
     * 按 ID 取课程详情，限当前租户。
     *
     * @param id 课程 ID
     * @return 课程信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:course:list")
    @GetMapping("/{id}")
    public Result<CourseResponse> getById(@PathVariable Long id) {
        return Result.success(courseService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 分页列出当前租户的课程。
     *
     * @param pageNum 页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 课程分页数据（含总数）
     */
    @SaCheckPermission("edu:course:list")
    @GetMapping
    public Result<PageData<CourseResponse>> list(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(
                courseService.page(ActorContextHttpAdapter.currentActor(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize)));
    }

    /**
     * 按学科编码列出课程，不分页。
     *
     * @param subjectCode 学科编码，如 {@code MATH}
     * @return 该学科下的课程列表
     */
    @SaCheckPermission("edu:course:list")
    @GetMapping("/subject")
    public Result<List<CourseResponse>> listBySubjectCode(@RequestParam String subjectCode) {
        return Result.success(
                courseService.listBySubjectCode(
                        ActorContextHttpAdapter.currentActor(), subjectCode));
    }

    /**
     * 按年级列出课程，不分页。
     *
     * @param grade 年级数值
     * @return 该年级的课程列表
     */
    @SaCheckPermission("edu:course:list")
    @GetMapping("/grade")
    public Result<List<CourseResponse>> listByGrade(@RequestParam Integer grade) {
        return Result.success(
                courseService.listByGrade(ActorContextHttpAdapter.currentActor(), grade));
    }

    /**
     * 新建课程，课程名称必填，状态为空时默认 1。
     *
     * @param request 名称、学科、年级、教材、教师、课时等课程字段
     * @return 新建的课程（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:course:create")
    public Result<CourseResponse> create(@Valid @RequestBody CourseRequest request) {
        return Result.success(
                courseService.create(ActorContextHttpAdapter.currentActor(), request));
    }

    /**
     * 修改课程字段；路径 ID 覆盖请求体 id 后定位课程，不存在时静默无操作。
     *
     * @param id 课程 ID
     * @param request 修改后的课程字段，名称必填
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:course:edit")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody CourseRequest request) {
        request.setId(id);
        courseService.update(ActorContextHttpAdapter.currentActor(), request);
        return Result.success();
    }

    /**
     * 开始学习入口：为该学生落一条开课学习记录（同一学生同一课程重复调用幂等、
     * 不重复建）并返回课程详情；课程不存在、学生不存在或不可用时返回业务错误。
     * {@code studentId} 经 {@code StudentAccessGuard} 校验绑定：平台管理员与
     * {@code super}/{@code admin} 角色可代查，其余登录用户仅可为本人或其子女开课。
     *
     * @param courseId 课程 ID
     * @param studentId 学生 ID
     * @return 课程详情
     */
    @SaCheckPermission("edu:course:list")
    @PostMapping("/learn")
    public Result<CourseResponse> startLearning(
            @RequestParam Long courseId, @RequestParam Long studentId) {
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        CourseResponse course = courseService.startLearning(actor, courseId, studentId);
        return Result.success(course);
    }

    /**
     * 删除课程，限当前租户。
     *
     * @param id 课程 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:course:delete")
    public Result<Void> delete(@PathVariable Long id) {
        courseService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

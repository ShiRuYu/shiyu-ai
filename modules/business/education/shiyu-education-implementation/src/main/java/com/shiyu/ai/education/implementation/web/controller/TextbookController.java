package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.TextbookService;
import com.shiyu.ai.education.implementation.web.dto.TextbookResponse;
import com.shiyu.ai.education.implementation.web.request.TextbookRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 教材接口（{@code /api/education/textbook}）：教材的增删改查与按学科年级筛选，
 * 章节在其下维护。读操作要求 {@code edu:textbook:list}，写操作分别要求
 * {@code create/edit/delete} 权限；数据限于登录租户。
 */
@Slf4j
@RestController
@RequestMapping("/textbook")
@RequiredArgsConstructor
public class TextbookController {

    /** 教材服务。 */
    private final TextbookService textbookService;

    /**
     * 按 ID 取教材详情，限当前租户。
     *
     * @param id 教材 ID
     * @return 教材信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:textbook:list")
    @GetMapping("/{id}")
    public Result<TextbookResponse> getById(@PathVariable Long id) {
        return Result.success(textbookService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 分页列出当前租户的教材。
     *
     * @param pageNum 页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 教材分页数据（含总数）
     */
    @SaCheckPermission("edu:textbook:list")
    @GetMapping
    public Result<PageData<TextbookResponse>> list(
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        return Result.success(
                textbookService.page(ActorContextHttpAdapter.currentActor(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize)));
    }

    /**
     * 按学科与年级列出教材，两项均必填，不分页。
     *
     * @param subjectCode 学科编码，如 {@code MATH}
     * @param grade 年级数值
     * @return 符合条件的教材列表
     */
    @SaCheckPermission("edu:textbook:list")
    @GetMapping("/subject-grade")
    public Result<List<TextbookResponse>> listBySubjectAndGrade(
            @RequestParam String subjectCode, @RequestParam Integer grade) {
        return Result.success(
                textbookService.listBySubjectAndGrade(
                        ActorContextHttpAdapter.currentActor(), subjectCode, grade));
    }

    /**
     * 新建教材，名称、学科、年级与出版社必填，状态为空时默认 1。
     *
     * @param request 名称、学科、年级、出版社、作者、版次与 ISBN 等字段
     * @return 新建的教材（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:textbook:create")
    public Result<TextbookResponse> create(@Valid @RequestBody TextbookRequest request) {
        return Result.success(
                textbookService.create(ActorContextHttpAdapter.currentActor(), request));
    }

    /**
     * 修改教材字段；路径 ID 覆盖请求体 id，教材不存在时抛业务异常。
     *
     * @param id 教材 ID
     * @param request 修改后的教材字段，必填项同新建
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:textbook:edit")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody TextbookRequest request) {
        request.setId(id);
        textbookService.update(ActorContextHttpAdapter.currentActor(), request);
        return Result.success();
    }

    /**
     * 删除教材并级联清理知识点关联，限当前租户；教材不存在或仍有章节/课程引用时拒绝删除。
     *
     * @param id 教材 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:textbook:delete")
    public Result<Void> delete(@PathVariable Long id) {
        textbookService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }
}

package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.ChapterService;
import com.shiyu.ai.education.implementation.web.dto.ChapterResponse;
import com.shiyu.ai.education.implementation.web.request.ChapterRequest;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 教材章节接口（{@code /api/education/chapter}）：章节的增删改查、按教材/父章节列举，
 * 以及章节与知识点的绑定维护。读操作要求 {@code edu:chapter:list}，
 * 新建/修改/绑定/删除分别要求 {@code create/edit/delete} 权限；数据限于登录租户。
 */
@Slf4j
@RestController
@RequestMapping("/chapter")
@RequiredArgsConstructor
public class ChapterController {

    /** 章节服务，含章节—知识点绑定维护。 */
    private final ChapterService chapterService;

    /**
     * 按 ID 取章节详情，限当前租户。
     *
     * @param id 章节 ID
     * @return 章节信息；不存在时服务层返回空数据
     */
    @SaCheckPermission("edu:chapter:list")
    @GetMapping("/{id}")
    public Result<ChapterResponse> getById(@PathVariable Long id) {
        return Result.success(chapterService.getById(ActorContextHttpAdapter.currentActor(), id));
    }

    /**
     * 列出某教材下的全部章节（平铺，不组装树）。
     *
     * @param textbookId 教材 ID
     * @return 该教材的章节列表
     */
    @SaCheckPermission("edu:chapter:list")
    @GetMapping("/textbook")
    public Result<List<ChapterResponse>> listByTextbookId(@RequestParam Long textbookId) {
        return Result.success(
                chapterService.listByTextbookId(
                        ActorContextHttpAdapter.currentActor(), textbookId));
    }

    /**
     * 取某教材的完整章节树：按 parentId 递归组装全部层级，children 嵌套返回。
     *
     * @param textbookId 教材 ID
     * @return 该教材的根章节列表，每个节点含其全部子孙章节
     */
    @SaCheckPermission("edu:chapter:list")
    @GetMapping("/tree")
    public Result<List<ChapterResponse>> getChapterTree(@RequestParam Long textbookId) {
        return Result.success(
                chapterService.getChapterTree(
                        ActorContextHttpAdapter.currentActor(), textbookId));
    }

    /**
     * 列出某父章节的直接子章节。
     *
     * @param parentId 父章节 ID
     * @return 直接子章节列表
     */
    @SaCheckPermission("edu:chapter:list")
    @GetMapping("/children")
    public Result<List<ChapterResponse>> listByParentId(@RequestParam Long parentId) {
        return Result.success(
                chapterService.listByParentId(ActorContextHttpAdapter.currentActor(), parentId));
    }

    /**
     * 新建章节。教材 ID 与章节名称必填；父章节为空时按根章节（parentId=0）保存，
     * 排序与状态为空时分别默认 0 与 1。
     *
     * @param request 教材、名称、父章节、排序与状态
     * @return 新建的章节（含生成的 ID）
     */
    @PostMapping
    @SaCheckPermission("edu:chapter:create")
    public Result<ChapterResponse> create(@Valid @RequestBody ChapterRequest request) {
        return Result.success(
                chapterService.create(ActorContextHttpAdapter.currentActor(), request));
    }

    /**
     * 修改章节的教材、名称、父章节、排序与状态；章节不存在时抛业务异常。
     * 路径 ID 为准，请求体中的 id 不参与定位。
     *
     * @param id 章节 ID
     * @param request 修改后的章节字段，教材 ID 与名称必填
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PutMapping("/{id}")
    @SaCheckPermission("edu:chapter:edit")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody ChapterRequest request) {
        chapterService.update(ActorContextHttpAdapter.currentActor(), id, request);
        return Result.success();
    }

    /**
     * 删除章节，并一并清除其知识点绑定；章节不存在或仍有子章节时拒绝删除。
     *
     * @param id 章节 ID
     * @return 无业务数据，成功时仅返回成功状态
     */
    @DeleteMapping("/{id}")
    @SaCheckPermission("edu:chapter:delete")
    public Result<Void> delete(@PathVariable Long id) {
        chapterService.delete(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }

    /**
     * 列出已绑定到该章节的知识点 ID（去重）。
     *
     * @param chapterId 章节 ID
     * @return 知识点 ID 列表
     */
    @SaCheckPermission("edu:chapter:list")
    @GetMapping("/knowledge/list")
    public Result<List<Long>> listKnowledgeIds(@RequestParam Long chapterId) {
        return Result.success(
                chapterService.listKnowledgeIds(ActorContextHttpAdapter.currentActor(), chapterId));
    }

    /**
     * 整体替换章节的知识点绑定：先清旧绑定再写入新集合，重复与空 ID 被忽略，
     * 传空列表即清空绑定；章节不存在时抛业务异常。绑定记录沿用章节所属教材。
     *
     * @param chapterId 章节 ID
     * @param knowledgeIds 替换后的知识点 ID 集合，可为空
     * @return 无业务数据，成功时仅返回成功状态
     */
    @PostMapping("/knowledge/bind")
    @SaCheckPermission("edu:chapter:edit")
    public Result<Void> replaceKnowledgeIds(
            @RequestParam Long chapterId, @RequestBody List<Long> knowledgeIds) {
        chapterService.replaceKnowledgeIds(
                ActorContextHttpAdapter.currentActor(), chapterId, knowledgeIds);
        return Result.success();
    }
}

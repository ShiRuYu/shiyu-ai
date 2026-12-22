package com.shiyu.ai.education.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.RecommendationService;
import com.shiyu.ai.education.implementation.application.StudentAccessGuard;
import com.shiyu.ai.education.implementation.web.dto.*;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 智能推荐接口（{@code /api/education/recommend}），类级要求 {@code edu:analytics} 权限。
 * 基于学生的能力数据、薄弱知识点与复习到期情况推荐知识点、题目、资源与复习任务；
 * 租户取自登录上下文，{@code studentId} 由调用方传入，经 {@code StudentAccessGuard} 校验绑定：
 * 平台管理员与 {@code super}/{@code admin} 角色可代查，其余登录用户仅可访问本人
 * （档案 {@code userId}）或其子女（档案 {@code parentId}）的数据。
 */
@Slf4j
@Tag(name = "智能推荐")
@RestController
@RequestMapping("/recommend")
@RequiredArgsConstructor
@SaCheckPermission("edu:analytics")
public class RecommendationController {

    /** 推荐服务，依据能力差距、遗忘紧迫度等规则生成各路推荐。 */
    private final RecommendationService recommendationService;
    /** 聊天引擎，混合推荐时生成综合学习建议文案；调用失败则降级为模板文案。 */
    private final ChatEngine chatEngine;

    /** 学生数据访问守卫：校验 studentId 与登录用户的绑定关系。 */
    private final StudentAccessGuard studentAccessGuard;

    /**
     * 推荐薄弱知识点：按能力差距与遗忘紧迫度排序取前若干。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @param topK 返回条数上限，默认 5
     * @return 推荐知识点列表
     */
    @GetMapping("/knowledge")
    @Operation(summary = "推荐薄弱知识点 — 基于能力差距 + 遗忘紧迫度")
    public Result<List<KnowledgeRecommendResponse>> recommendKnowledge(
            @RequestParam Long studentId, @RequestParam(defaultValue = "5") int topK) {
        log.info("推荐薄弱知识点 studentIdPresent={}, topK={}", studentId != null, topK);
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(
                recommendationService.recommendKnowledge(
                        actor, studentId, PageQuery.clampLimit(topK, PageQuery.MAX_PAGE_SIZE)));
    }

    /**
     * 推荐练习题：围绕薄弱知识点并匹配难度与能力维度。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @param count 返回条数上限，默认 10
     * @return 推荐题目列表
     */
    @GetMapping("/questions")
    @Operation(summary = "推荐题目 — 基于薄弱知识点 + 难度匹配 + 能力维度")
    public Result<List<QuestionRecommendResponse>> recommendQuestions(
            @RequestParam Long studentId, @RequestParam(defaultValue = "10") int count) {
        log.info("推荐题目 studentIdPresent={}, count={}", studentId != null, count);
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(
                recommendationService.recommendQuestions(
                        actor, studentId, PageQuery.clampLimit(count, PageQuery.MAX_PAGE_SIZE)));
    }

    /**
     * 推荐学习资源：结合薄弱点与最近学习的知识点匹配资源。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @param topK 返回条数上限，默认 5
     * @return 推荐资源列表
     */
    @GetMapping("/resources")
    @Operation(summary = "推荐学习资源 — 基于薄弱点 + 最近学习知识点")
    public Result<List<ResourceRecommendResponse>> recommendResources(
            @RequestParam Long studentId, @RequestParam(defaultValue = "5") int topK) {
        log.info("推荐学习资源 studentIdPresent={}, topK={}", studentId != null, topK);
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(
                recommendationService.recommendResources(
                        actor, studentId, PageQuery.clampLimit(topK, PageQuery.MAX_PAGE_SIZE)));
    }

    /**
     * 推荐复习任务：按遗忘曲线挑出到期或即将到期的复习内容，以题目形式返回。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @param count 返回条数上限，默认 5
     * @return 推荐复习的题目列表
     */
    @GetMapping("/review")
    @Operation(summary = "推荐复习任务 — 基于遗忘曲线的到期/即将到期复习")
    public Result<List<QuestionRecommendResponse>> recommendReview(
            @RequestParam Long studentId, @RequestParam(defaultValue = "5") int count) {
        log.info("推荐复习任务 studentIdPresent={}, count={}", studentId != null, count);
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        return Result.success(
                recommendationService.recommendReviewTasks(
                        actor, studentId, PageQuery.clampLimit(count, PageQuery.MAX_PAGE_SIZE)));
    }

    /**
     * 混合推荐：一次聚合知识点、题目、资源与复习推荐，并附 AI 生成的综合学习建议；
     * 模型调用失败或返回为空时，降级为按薄弱知识点数量拼装的模板建议。
     * 建议生成时租户与用户取自登录上下文。
     *
     * @param studentId 目标学生 ID，由调用方指定
     * @return 四路推荐与综合学习建议
     */
    @GetMapping("/hybrid")
    @Operation(summary = "混合推荐 — 聚合知识点/题目/资源/复习 + AI 综合学习建议")
    public Result<HybridRecommendResponse> hybridRecommend(@RequestParam Long studentId) {
        log.info("混合推荐 studentIdPresent={}", studentId != null);
        var actor = ActorContextHttpAdapter.currentActor();
        studentAccessGuard.requireAccess(actor, studentId);
        List<Long> weakIds = recommendationService.getWeakKnowledgeIds(actor, studentId);
        String advice = generateOverallAdvice(studentId, weakIds.size());
        return Result.success(recommendationService.hybridRecommend(actor, studentId, advice));
    }

    private String generateOverallAdvice(Long studentId, int weakCount) {
        try {
            String prompt =
                    """
                    你是一位 AI 学习规划师。学生的基本信息：
                    - 学生 ID: %s
                    - 薄弱知识点数量: %d

                    请根据上述信息，给出综合学习建议（50-100字），包括：
                    1. 学习优先级建议
                    2. 薄弱点攻克策略
                    3. 复习安排建议

                    要求：简洁有重点，带鼓励性语气。
                    """
                            .formatted(studentId, weakCount);
            long tenantId = com.shiyu.ai.common.web.auth.ActorContextHttpAdapter.tenantId();
            var resp =
                    chatEngine.chat(
                            ChatRequest.builder()
                                    .platform("default")
                                    .tenantId(tenantId)
                                    .userId(
                                            com.shiyu.ai.common.web.auth.ActorContextHttpAdapter
                                                    .userId())
                                    .messages(List.of(ChatMessage.text("user", prompt)))
                                    .build());
            if (resp.isSuccess() && resp.getContent() != null && !resp.getContent().isBlank()) {
                return resp.getContent();
            }
            log.warn(
                    "生成学习建议失败: studentId={}, errorCode={}, errorMessage={}",
                    studentId,
                    resp.getErrorCode(),
                    resp.getErrorMessage());
        } catch (Exception e) {
            log.warn("生成学习建议失败: studentId={}", studentId, e);
        }
        if (weakCount > 0) {
            return "你有 %d 个薄弱知识点需要加强，建议优先巩固薄弱点，再结合复习任务查漏补缺。加油！".formatted(weakCount);
        }
        return "暂无薄弱知识点，继续保持当前学习节奏！建议定期复习巩固已学知识点。";
    }
}

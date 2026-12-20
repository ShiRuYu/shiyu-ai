package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.ActorContext;

import jakarta.validation.constraints.NotBlank;

/**
 * 检索评测契约：维护空间内的评测用例（问题与期望命中文档），并批量运行混合检索计算 Recall@K、MRR 与
 * 引用准确率。
 */
public interface KnowledgeEvaluationService {

    /**
     * 分页列出指定空间的评测用例，要求 VIEWER 权限；每页条数上限 100，spaceId 为空时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数，超过 100 时按 100 取
     * @param spaceId 知识空间标识，必填
     * @return 当前页评测用例与总条数
     */
    PageData<CaseView> page(ActorContext actor, int pageNum, int pageSize, Long spaceId);

    /**
     * 在指定空间新建评测用例，要求 EDITOR 权限；问题文本会去除首尾空白后保存。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param request 用例内容：空间标识、问题、期望命中的文档标识串与期望答案
     * @return 新建用例的视图
     */
    CaseView create(ActorContext actor, CreateCaseRequest request);

    /**
     * 删除评测用例，要求对用例所属空间有 EDITOR 权限；用例不存在时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 评测用例标识
     */
    void delete(ActorContext actor, Long id);

    /**
     * 运行空间内全部评测用例（最多取 1000 条）：逐条以问题做混合检索，按返回文档与期望文档的交集计算
     * Recall@K、倒数排名与引用准确率，再取均值；要求 VIEWER 权限，不落库。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param request 运行参数：空间标识与 topK（为空取 5，钳制在 1~100）
     * @return 汇总指标与逐条用例结果；无用例时各项指标为 0
     */
    RunResult run(ActorContext actor, RunRequest request);

    /**
     * 评测用例视图：用例标识、所属空间、问题、期望命中文档标识串与期望答案。
     */
    record CaseView(
            Long id, Long spaceId, String question, String expectedDocIds, String expectedAnswer) {}

    /**
     * 新建评测用例请求：空间标识、问题（必填）、期望命中文档标识串与期望答案。
     */
    record CreateCaseRequest(
            Long spaceId,
            @NotBlank String question,
            String expectedDocIds,
            String expectedAnswer) {}

    /**
     * 评测运行请求：空间标识与 topK（为空取 5，钳制在 1~100）。
     */
    record RunRequest(Long spaceId, Integer topK) {}

    /**
     * 评测运行结果：空间标识、用例数、实际 topK、Recall@K/MRR/引用准确率均值与逐条用例结果。
     */
    record RunResult(
            Long spaceId,
            int caseCount,
            int topK,
            double recallAtK,
            double mrr,
            double citationAccuracy,
            java.util.List<CaseResult> cases) {}

    /**
     * 单条用例评测结果：用例标识与问题、Recall@K、倒数排名、引用准确率、期望文档与实际返回文档标识。
     */
    record CaseResult(
            Long caseId,
            String question,
            double recallAtK,
            double reciprocalRank,
            double citationAccuracy,
            java.util.List<Long> expectedDocumentIds,
            java.util.List<Long> returnedDocumentIds) {}
}

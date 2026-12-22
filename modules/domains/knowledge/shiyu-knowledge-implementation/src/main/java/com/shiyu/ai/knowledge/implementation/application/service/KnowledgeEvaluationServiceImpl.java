package com.shiyu.ai.knowledge.implementation.application.service;


import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.CaseResult;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.CaseView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.CreateCaseRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.RunRequest;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService.RunResult;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService.HybridHit;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeEvaluationService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeEvaluationCaseBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRecordRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 检索评测实现：维护空间评测用例，运行时逐条对问题做混合检索，按期望文档集计算 Recall@K、MRR 与引用
 * 准确率并取均值。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeEvaluationServiceImpl implements KnowledgeEvaluationService {

    /**
     * 评测用例仓储，分页、插入、查找与删除。
     */
    private final KnowledgeRecordRepository repository;
    /**
     * 空间服务，做 VIEWER/EDITOR 权限校验。
     */
    private final KnowledgeSpaceService spaceService;
    /**
     * 索引服务，运行时对问题做混合检索。
     */
    private final KnowledgeIndexService indexService;

    /**
     * 校验 spaceId 非空与空间 VIEWER 权限后分页查用例，每页上限钳制为 100。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数，超过 100 按 100 取
     * @param spaceId 知识空间标识，必填
     * @return 当前页评测用例与总条数
     */
    @Override
    public PageData<CaseView> page(ActorContext actor, int pageNum, int pageSize, Long spaceId) {
        requireActor(actor);
        if (spaceId == null) throw new ServiceException("必须指定知识空间");
        spaceService.requireAccess(spaceId, KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        PageData<KnowledgeEvaluationCaseBO> page =
                repository.pageEvaluations(
                        actor.tenantId(),
                        PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize),
                        spaceId);
        return new PageData<>(page.getItems().stream().map(this::toView).toList(), page.getTotal());
    }

    /**
     * 事务内新建用例：校验空间 EDITOR 权限，问题去首尾空白后与期望文档串、期望答案一并落库。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param request 用例内容：空间标识、问题、期望命中的文档标识串与期望答案
     * @return 新建用例的视图（含生成的标识）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CaseView create(ActorContext actor, CreateCaseRequest request) {
        requireActor(actor);
        if (request.spaceId() == null) throw new ServiceException("必须指定知识空间");
        spaceService.requireAccess(
                request.spaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        KnowledgeEvaluationCaseBO evaluation = new KnowledgeEvaluationCaseBO();
        evaluation.setTenantId(actor.tenantId().value());
        evaluation.setSpaceId(request.spaceId());
        evaluation.setQuestion(request.question().trim());
        evaluation.setExpectedDocIds(request.expectedDocIds());
        evaluation.setExpectedAnswer(request.expectedAnswer());
        evaluation.setStatus(1);
        evaluation.setDelFlag(0);
        repository.insertEvaluation(actor.tenantId(), evaluation);
        return toView(evaluation);
    }

    /**
     * 事务内删除用例：先按租户定位用例，再校验其所属空间 EDITOR 权限后删除；用例不存在时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 评测用例标识
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(ActorContext actor, Long id) {
        requireActor(actor);
        KnowledgeEvaluationCaseBO evaluation = repository.findEvaluation(actor.tenantId(), id);
        if (evaluation == null) throw new ServiceException("评测用例不存在: " + id);
        spaceService.requireAccess(
                evaluation.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        repository.deleteEvaluation(actor.tenantId(), id);
    }

    /**
     * 校验空间 VIEWER 权限后取最多 1000 条用例逐条评测：混合检索返回文档去重后与期望集比对，算
     * Recall@K、倒数排名与引用准确率，汇总为均值；结果不落库。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param request 运行参数：空间标识与 topK（为空取 5，钳制在 1~100）
     * @return 空间标识、用例数、实际 topK、三项均值指标与逐条结果
     */
    @Override
    public RunResult run(ActorContext actor, RunRequest request) {
        requireActor(actor);
        if (request == null || request.spaceId() == null) {
            throw new ServiceException("必须指定知识空间");
        }
        spaceService.requireAccess(
                request.spaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        int topK = request.topK() == null ? 5 : Math.max(1, Math.min(request.topK(), 100));
        PageData<KnowledgeEvaluationCaseBO> page =
                repository.pageEvaluations(actor.tenantId(), 1, 1000, request.spaceId());
        List<CaseResult> results =
                page.getItems().stream().map(value -> evaluateCase(value, actor, topK)).toList();
        double recall = results.stream().mapToDouble(CaseResult::recallAtK).average().orElse(0D);
        double mrr = results.stream().mapToDouble(CaseResult::reciprocalRank).average().orElse(0D);
        double citationAccuracy =
                results.stream().mapToDouble(CaseResult::citationAccuracy).average().orElse(0D);
        return new RunResult(
                request.spaceId(), results.size(), topK, recall, mrr, citationAccuracy, results);
    }

    private CaseResult evaluateCase(KnowledgeEvaluationCaseBO value, ActorContext actor, int topK) {
        Set<Long> expected = parseDocumentIds(value);
        List<Long> returned;
        try {
            returned =
                    indexService
                            .hybridSearch(
                                    actor,
                                    value.getSpaceId(),
                                    value.getQuestion(),
                                    RetrievalMode.HYBRID,
                                    topK,
                                    0D,
                                    true)
                            .stream()
                            .map(KnowledgeIndexService.HybridHit::documentId)
                            .filter(java.util.Objects::nonNull)
                            .distinct()
                            .toList();
        } catch (RuntimeException exception) {
            // 单条用例检索失败不吞成零分：记用例上下文后原样上抛，避免指标被故障悄悄拉低。
            log.error(
                    "评测用例检索失败: caseId={}, spaceId={}, topK={}",
                    value.getId(),
                    value.getSpaceId(),
                    topK,
                    exception);
            throw exception;
        }
        long relevant = returned.stream().filter(expected::contains).count();
        double recall = expected.isEmpty() ? 0D : (double) relevant / expected.size();
        double reciprocalRank = 0D;
        for (int i = 0; i < returned.size(); i++) {
            if (expected.contains(returned.get(i))) {
                reciprocalRank = 1D / (i + 1);
                break;
            }
        }
        double citationAccuracy = returned.isEmpty() ? 0D : (double) relevant / returned.size();
        return new CaseResult(
                value.getId(),
                value.getQuestion(),
                recall,
                reciprocalRank,
                citationAccuracy,
                List.copyOf(expected),
                returned);
    }

    /**
     * 解析期望文档标识串；非数字片段跳过但打 warn——静默丢弃会缩小 Recall 分母、
     * 虚高指标，且无从发现用例数据写错。
     */
    private Set<Long> parseDocumentIds(KnowledgeEvaluationCaseBO evaluation) {
        String raw = evaluation.getExpectedDocIds();
        if (raw == null || raw.isBlank()) return Set.of();
        Set<Long> ids = new LinkedHashSet<>();
        List<String> invalid = new java.util.ArrayList<>();
        for (String token :
                raw.replace('[', ' ').replace(']', ' ').replace('"', ' ').split("[,;\\s]+")) {
            String value = token.trim();
            if (value.isBlank()) continue;
            try {
                ids.add(Long.valueOf(value));
            } catch (NumberFormatException invalidId) {
                invalid.add(value);
            }
        }
        if (!invalid.isEmpty()) {
            log.warn(
                    "评测用例期望文档标识含非数字片段，已跳过: caseId={}, spaceId={}, invalid={}",
                    evaluation.getId(),
                    evaluation.getSpaceId(),
                    invalid);
        }
        return ids;
    }

    private CaseView toView(KnowledgeEvaluationCaseBO value) {
        return new CaseView(
                value.getId(),
                value.getSpaceId(),
                value.getQuestion(),
                value.getExpectedDocIds(),
                value.getExpectedAnswer());
    }

    private void requireActor(ActorContext actor) {
        if (actor == null) {
            throw new ServiceException("当前租户或用户上下文不存在");
        }
    }
}

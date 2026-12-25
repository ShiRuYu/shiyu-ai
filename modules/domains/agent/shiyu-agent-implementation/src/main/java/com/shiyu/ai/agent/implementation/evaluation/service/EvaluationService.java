package com.shiyu.ai.agent.implementation.evaluation.service;

import com.shiyu.ai.common.foundation.utils.Ids;
import com.shiyu.ai.agent.implementation.evaluation.adapter.InMemoryEvaluationRepository;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalDataset;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalMetric;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalResult;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalRun;
import com.shiyu.ai.agent.implementation.evaluation.port.EvaluationRepository;

import com.shiyu.ai.kernel.context.TenantId;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 评测数据集与运行的用例服务：建数据集、加用例、同步逐条执行并用确定性规则打分汇总通过率。
 * 所有操作先校验租户非空；数据集与运行记录按租户加属主用户隔离，不存在时抛 {@code IllegalArgumentException}。
 */
@Service
public class EvaluationService {
    /** 数据集、用例与运行记录的存储端口。 */
    private final EvaluationRepository repository;

    /** 使用内存仓储创建服务，数据不持久化，适用于测试或无数据库场景。 */
    public EvaluationService() {
        this(new InMemoryEvaluationRepository());
    }

    /**
     * 使用指定仓储创建服务。
     *
     * @param repository 数据集、用例与运行记录的存储实现
     */
    @Autowired
    public EvaluationService(EvaluationRepository repository) {
        this.repository = repository;
    }

    /**
     * 新建评测数据集：生成 UUID 标识与当前创建时间后落库。
     *
     * @param tenantId 数据集所属租户，不得为空
     * @param ownerUserId 属主用户标识，后续查询与运行须与之匹配
     * @param name 数据集名称
     * @param description 数据集说明
     * @return 已落库的数据集
     */
    public EvalDataset createDataset(
            TenantId tenantId, long ownerUserId, String name, String description) {
        tenantId = requireTenant(tenantId);
        EvalDataset dataset =
                new EvalDataset(
                        Ids.hyphenated(),
                        tenantId.value(),
                        ownerUserId,
                        name,
                        description,
                        Instant.now());
        repository.insertDataset(dataset);
        return dataset;
    }

    /**
     * 按标识、租户与属主用户取数据集，取不到即抛异常，供后续操作做归属校验。
     *
     * @param id 数据集标识
     * @param tenantId 数据集所属租户，不得为空
     * @param ownerUserId 属主用户标识
     * @return 匹配的数据集
     * @throws IllegalArgumentException 数据集不存在或归属不符时抛出
     */
    public EvalDataset requireDataset(String id, TenantId tenantId, long ownerUserId) {
        return repository
                .findDataset(id, requireTenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("dataset not found"));
    }

    /**
     * 向数据集追加一条用例：先校验数据集归属，再生成 UUID 标识落库。
     *
     * @param datasetId 目标数据集标识
     * @param tenantId 数据集所属租户，不得为空
     * @param ownerUserId 属主用户标识，须与数据集属主一致
     * @param input 用例输入，即运行时喂给被测对象的内容
     * @param expected 期望输出，打分时与实际输出比对
     * @param metadata 用例元数据，可含打分参数如 {@code budget}、{@code requiredField}、{@code expectedCitations}、{@code expectedDocumentIds}、{@code actualCost}、{@code costBudget}
     * @return 已落库的用例
     */
    public EvalCase addCase(
            String datasetId,
            TenantId tenantId,
            long ownerUserId,
            String input,
            String expected,
            Map<String, Object> metadata) {
        tenantId = requireTenant(tenantId);
        requireDataset(datasetId, tenantId, ownerUserId);
        EvalCase value =
                new EvalCase(
                        Ids.hyphenated(),
                        datasetId,
                        tenantId.value(),
                        input,
                        expected,
                        metadata,
                        Instant.now());
        repository.insertCase(value);
        return value;
    }

    /**
     * 列出数据集的全部用例，先校验数据集归属。
     *
     * @param datasetId 数据集标识
     * @param tenantId 数据集所属租户，不得为空
     * @param ownerUserId 属主用户标识，须与数据集属主一致
     * @return 该数据集的用例列表
     */
    public List<EvalCase> cases(String datasetId, TenantId tenantId, long ownerUserId) {
        tenantId = requireTenant(tenantId);
        requireDataset(datasetId, tenantId, ownerUserId);
        return repository.listCases(datasetId, tenantId);
    }

    /**
     * 同步顺序运行一次评测：对每条用例调用 {@code executor} 得到实际输出，用该指标的确定性打分器
     * 打分；通过率等于通过用例数除以已打分用例数，数据不足的不可用结果（分数为 {@code null}）
     * 不计入分母，无已打分用例（包括空数据集）时为 0。运行状态直接记为 {@code COMPLETED}，
     * 创建与完成时间均为运行结束时刻。{@code executor} 抛异常时整次运行中断且不落库。
     *
     * @param datasetId 数据集标识
     * @param tenantId 数据集所属租户，不得为空
     * @param ownerUserId 属主用户标识，须与数据集属主一致
     * @param appVersionId 被测应用版本标识，仅记录到运行记录，不做存在性校验
     * @param metric 打分指标；为 {@code null} 时打分回退为精确匹配，记录中仍原样保存
     * @param executor 执行单条用例并返回实际输出的函数
     * @return 已落库的运行记录，含通过率与逐条结果
     */
    public EvalRun run(
            String datasetId,
            TenantId tenantId,
            long ownerUserId,
            String appVersionId,
            EvalMetric metric,
            java.util.function.Function<EvalCase, String> executor) {
        tenantId = requireTenant(tenantId);
        requireDataset(datasetId, tenantId, ownerUserId);
        List<EvalResult> results =
                cases(datasetId, tenantId, ownerUserId).stream()
                        .map(
                                test ->
                                        new DeterministicEvaluator(metric)
                                                .evaluate(test, executor.apply(test)))
                        .toList();
        long scored = results.stream().filter(result -> result.score() != null).count();
        double passRate =
                scored == 0
                        ? 0D
                        : results.stream().filter(EvalResult::passed).count() / (double) scored;
        EvalRun value =
                new EvalRun(
                        Ids.hyphenated(),
                        datasetId,
                        tenantId.value(),
                        ownerUserId,
                        appVersionId,
                        metric,
                        "COMPLETED",
                        passRate,
                        results,
                        Instant.now(),
                        Instant.now());
        repository.insertRun(value);
        return value;
    }

    /**
     * 按标识、租户与属主用户取运行记录，取不到即抛异常。
     *
     * @param id 运行记录标识
     * @param tenantId 运行记录所属租户，不得为空
     * @param ownerUserId 属主用户标识
     * @return 匹配的运行记录
     * @throws IllegalArgumentException 运行记录不存在或归属不符时抛出
     */
    public EvalRun requireRun(String id, TenantId tenantId, long ownerUserId) {
        return repository
                .findRun(id, requireTenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("evaluation run not found"));
    }

    /**
     * 取一次运行的逐条打分结果，先按租户与属主校验运行记录归属。
     *
     * @param id 运行记录标识
     * @param tenantId 运行记录所属租户，不得为空
     * @param ownerUserId 属主用户标识
     * @return 逐条打分结果列表
     */
    public List<EvalResult> results(String id, TenantId tenantId, long ownerUserId) {
        return requireRun(id, requireTenant(tenantId), ownerUserId).results();
    }

    private static TenantId requireTenant(TenantId tenantId) {
        return Objects.requireNonNull(tenantId, "tenantId must not be null");
    }
}

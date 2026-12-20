package com.shiyu.ai.agent.implementation.web;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalDataset;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalMetric;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalResult;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalRun;
import com.shiyu.ai.agent.implementation.evaluation.service.EvaluationService;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.validation.Valid;

import lombok.Data;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 离线评估接口（/api/agent/evaluations）：评估数据集与用例维护、按指标跑评估并查看结果。所有数据按当前租户与用户归属隔离，他人数据集/运行不可见。
 */
@RestController
@RequestMapping("/api/agent/evaluations")
public class EvaluationController {

    /**
     * 评估服务（数据集、用例、评估运行与结果）。
     */
    private final EvaluationService evaluations;

    /**
     * 创建评估服务入口。
     *
     * @param evaluations 评估服务。
     */
    public EvaluationController(EvaluationService evaluations) {
        this.evaluations = evaluations;
    }

    /**
     * 在当前租户与用户下新建评估数据集。
     *
     * @param request 数据集名称与说明。
     * @return 新建的数据集。
     */
    @PostMapping("/datasets")
    public Result<EvalDataset> create(@Valid @RequestBody DatasetRequest request) {
        return Result.success(
                evaluations.createDataset(tenant(), user(), request.name, request.description));
    }

    /**
     * 向本人数据集追加一条评估用例。
     *
     * @param id 数据集标识。
     * @param request 用例输入、期望输出与元数据。
     * @return 新建的用例。
     */
    @PostMapping("/datasets/{id}/cases")
    public Result<EvalCase> addCase(
            @PathVariable String id, @Valid @RequestBody CaseRequest request) {
        return Result.success(
                evaluations.addCase(
                        id, tenant(), user(), request.input, request.expected, request.metadata));
    }

    /**
     * 列出本人数据集的全部用例。
     *
     * @param id 数据集标识。
     * @return 用例列表。
     */
    @GetMapping("/datasets/{id}/cases")
    public Result<List<EvalCase>> cases(@PathVariable String id) {
        return Result.success(evaluations.cases(id, tenant(), user()));
    }

    /**
     * 对数据集跑一次评估：逐条用例取 outputs 中预置的实际输出（缺失按空串）与期望按指标比对，生成运行与逐条结果；此处不真正调用模型。
     *
     * @param request 数据集、应用版本、指标及各用例的实际输出。
     * @return 评估运行记录（含汇总）。
     */
    @PostMapping("/runs")
    public Result<EvalRun> run(@Valid @RequestBody RunRequest request) {
        return Result.success(
                evaluations.run(
                        request.datasetId,
                        tenant(),
                        user(),
                        request.appVersionId,
                        request.metric,
                        evaluationCase ->
                                request.outputs == null
                                        ? ""
                                        : request.outputs.getOrDefault(evaluationCase.id(), "")));
    }

    /**
     * 查询本人评估运行详情。
     *
     * @param id 评估运行标识。
     * @return 评估运行记录。
     */
    @GetMapping("/runs/{id}")
    public Result<EvalRun> detail(@PathVariable String id) {
        return Result.success(evaluations.requireRun(id, tenant(), user()));
    }

    /**
     * 列出本人评估运行的逐条用例结果。
     *
     * @param id 评估运行标识。
     * @return 结果列表，含每条用例的判定与得分。
     */
    @GetMapping("/runs/{id}/results")
    public Result<List<EvalResult>> results(@PathVariable String id) {
        return Result.success(evaluations.results(id, tenant(), user()));
    }

    private TenantId tenant() {
        return new TenantId(ActorContextHttpAdapter.tenantId());
    }

    private long user() {
        return ActorContextHttpAdapter.userId();
    }

    /**
     * 新建评估数据集的请求体。
     */
    @Data
    public static class DatasetRequest {
        /**
         * 数据集名称。
         */
        private String name;
        /**
         * 数据集用途说明。
         */
        private String description;
    }

    /**
     * 追加评估用例的请求体。
     */
    @Data
    public static class CaseRequest {
        /**
         * 用例输入，即被评估时喂给应用的内容。
         */
        private String input;
        /**
         * 期望输出，评估时与实际输出按所选指标比对。
         */
        private String expected;
        /**
         * 用例附加元数据：可含打分参数（budget、requiredField、expectedCitations、expectedDocumentIds、actualCost、costBudget 等，缺失时相应指标不可用），其余键仅作标签、来源记录。
         */
        private Map<String, Object> metadata;
    }

    /**
     * 发起评估运行的请求体：实际输出由调用方预置，服务端只做比对判定。
     */
    @Data
    public static class RunRequest {
        /**
         * 被评估的数据集标识。
         */
        private String datasetId;
        /**
         * 被评估的应用版本标识，记录在运行上用于溯源。
         */
        private String appVersionId;
        /**
         * 判定指标，如精确匹配、包含、JSON 结构等；默认精确匹配。
         */
        private EvalMetric metric = EvalMetric.EXACT_MATCH;
        /**
         * 各用例的实际输出，键为用例标识；缺失的用例按空串参与判定。
         */
        private Map<String, String> outputs;
    }
}

package com.shiyu.ai.agent.implementation.evaluation.service;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalMetric;
import com.shiyu.ai.agent.implementation.evaluation.service.DeterministicEvaluator;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

/**
 * 验证 DeterministicEvaluator 的精确匹配、包含与 JSON 指标结果确定，畸形 JSON 被拒且工具字段参与判定；
 * 引用覆盖率按期望引用集合算比例、检索命中按文档标识整词判定、成本预算比较真实成本，
 * 三者数据不足时返回不可用（分数为空）而非冒充分数。
 */
class DeterministicEvaluatorTest {
    @Test
    void exactAndContainsMetricsAreDeterministic() {
        EvalCase c = new EvalCase("c", "d", 1, "question", "answer", Map.of(), null);
        assertThat(
                        new DeterministicEvaluator(EvalMetric.EXACT_MATCH)
                                .evaluate(c, "answer")
                                .passed())
                .isTrue();
        assertThat(
                        new DeterministicEvaluator(EvalMetric.CONTAINS)
                                .evaluate(c, "an answer here")
                                .passed())
                .isTrue();
    }

    @Test
    void jsonMetricsRejectMalformedPayloadsAndHonorToolField() {
        EvalCase json = new EvalCase("json", "d", 1, "question", "", Map.of(), null);
        DeterministicEvaluator evaluator = new DeterministicEvaluator(EvalMetric.JSON_SCHEMA);
        assertThat(evaluator.evaluate(json, "{\"ok\":true}").passed()).isTrue();
        assertThat(evaluator.evaluate(json, "{broken").passed()).isFalse();
        EvalCase tool =
                new EvalCase("tool", "d", 1, "question", "", Map.of("requiredField", "name"), null);
        assertThat(
                        new DeterministicEvaluator(EvalMetric.TOOL_CALL_SCHEMA)
                                .evaluate(tool, "{\"name\":\"search\"}")
                                .passed())
                .isTrue();
        assertThat(
                        new DeterministicEvaluator(EvalMetric.TOOL_CALL_SCHEMA)
                                .evaluate(tool, "{\"arguments\":{}}")
                                .passed())
                .isFalse();
    }

    @Test
    void citationCoverageScoresMatchedShareOfExpectedCitations() {
        EvalCase c =
                new EvalCase(
                        "c",
                        "d",
                        1,
                        "question",
                        "answer",
                        Map.of("expectedCitations", List.of("doc-1", "doc-2")),
                        null);
        DeterministicEvaluator evaluator =
                new DeterministicEvaluator(EvalMetric.CITATION_COVERAGE);
        var full = evaluator.evaluate(c, "claim [doc-1] and [^doc-2]");
        assertThat(full.score()).isEqualTo(1D);
        assertThat(full.passed()).isTrue();
        var half = evaluator.evaluate(c, "claim [doc-1] only, answer mentioned in prose");
        assertThat(half.score()).isEqualTo(0.5D);
        assertThat(half.passed()).isFalse();
        EvalCase relaxed =
                new EvalCase(
                        "c",
                        "d",
                        1,
                        "question",
                        "answer",
                        Map.of(
                                "expectedCitations", "doc-1, doc-2",
                                "minCoverage", 0.5),
                        null);
        assertThat(evaluator.evaluate(relaxed, "claim 【doc-2】").passed()).isTrue();
        assertThat(
                        evaluator
                                .evaluate(c, "{\"citations\":[\"doc-1\",\"doc-2\"]}")
                                .passed())
                .isTrue();
    }

    @Test
    void retrievalHitRequiresExpectedDocumentIdNotSubstring() {
        EvalCase c =
                new EvalCase(
                        "c",
                        "d",
                        1,
                        "question",
                        "answer",
                        Map.of("expectedDocumentIds", List.of("doc-1", "doc-2")),
                        null);
        DeterministicEvaluator evaluator = new DeterministicEvaluator(EvalMetric.RETRIEVAL_HIT);
        assertThat(evaluator.evaluate(c, "doc-9, doc-2").passed()).isTrue();
        assertThat(
                        evaluator
                                .evaluate(c, "{\"retrievalHits\":[{\"documentId\":\"doc-1\"}]}")
                                .passed())
                .isTrue();
        var miss = evaluator.evaluate(c, "answer mentions doc-10 and xdoc-1 only");
        assertThat(miss.score()).isEqualTo(0D);
        assertThat(miss.passed()).isFalse();
    }

    @Test
    void costBudgetComparesActualCostAgainstBudget() {
        DeterministicEvaluator evaluator = new DeterministicEvaluator(EvalMetric.COST_BUDGET);
        EvalCase budgeted =
                new EvalCase("c", "d", 1, "question", "", Map.of("costBudget", 2.5), null);
        assertThat(evaluator.evaluate(budgeted, "{\"actualCost\":2.5}").passed()).isTrue();
        var over = evaluator.evaluate(budgeted, "{\"cost\":3}");
        assertThat(over.score()).isEqualTo(0D);
        assertThat(over.passed()).isFalse();
        EvalCase metadataCost =
                new EvalCase(
                        "c",
                        "d",
                        1,
                        "question",
                        "",
                        Map.of("actualCost", 1, "budget", 2),
                        null);
        assertThat(evaluator.evaluate(metadataCost, "any output").passed()).isTrue();
    }

    @Test
    void metricsWithoutRequiredDataAreUnavailableNotScored() {
        EvalCase bare = new EvalCase("c", "d", 1, "question", "Expected", Map.of("budget", 2), null);
        for (EvalMetric metric :
                List.of(
                        EvalMetric.CITATION_COVERAGE,
                        EvalMetric.RETRIEVAL_HIT,
                        EvalMetric.COST_BUDGET)) {
            var result = new DeterministicEvaluator(metric).evaluate(bare, "Expected output");
            assertThat(result.score()).isNull();
            assertThat(result.passed()).isFalse();
            assertThat(result.detail()).startsWith("unavailable:");
        }
    }
}

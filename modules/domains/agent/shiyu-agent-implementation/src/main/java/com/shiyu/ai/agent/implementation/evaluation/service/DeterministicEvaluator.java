package com.shiyu.ai.agent.implementation.evaluation.service;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalCase;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalMetric;
import com.shiyu.ai.agent.implementation.evaluation.model.EvalResult;
import com.shiyu.ai.agent.implementation.evaluation.port.Evaluator;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;

import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 无模型调用的规则打分器，按构造时固定的指标对实际输出打分；除引用覆盖率为比例分外，
 * 其余指标为二值判定（通过 1 分、不通过 0 分）。指标所需数据不足时返回不可用结果
 * （分数为 {@code null}、不通过、说明以 {@code unavailable:} 开头），不以估算或
 * 文本包含冒充该指标。各指标的实际计算口径见 {@link #evaluate}。
 */
@Slf4j
public class DeterministicEvaluator implements Evaluator {
    /** 实际输出中的引用标记，如 {@code [doc-1]}、{@code [^doc-1]}、{@code 【doc-1】}。 */
    private static final Pattern CITATION_MARKER =
            Pattern.compile("\\[\\^?([^\\[\\]]+)]|【([^【】]+)】");

    /** 本打分器使用的指标，构造后不变。 */
    private final EvalMetric metric;

    /**
     * 创建打分器。
     *
     * @param metric 打分指标；为 {@code null} 时回退为 {@code EXACT_MATCH}
     */
    public DeterministicEvaluator(EvalMetric metric) {
        this.metric = metric == null ? EvalMetric.EXACT_MATCH : metric;
    }

    /**
     * 按固定指标判定实际输出，期望或实际为 {@code null} 时按空字符串处理。各指标口径：
     * {@code EXACT_MATCH} 两端 trim 后全等；{@code CONTAINS} 期望非空且实际输出不区分
     * 大小写地包含期望全文；{@code TOKEN_BUDGET} 估算 token 数（码点数除以 4，至少 1）
     * 不超过用例元数据 {@code budget}（缺省 2000）；{@code JSON_SCHEMA} 实际输出可解析为
     * JSON；{@code TOOL_CALL_SCHEMA} 实际输出为合法 JSON 且包含元数据 {@code requiredField}
     * 的带引号字段名（字符串包含判断，非结构校验）。
     * {@code CITATION_COVERAGE} 为引用覆盖率：元数据 {@code expectedCitations}（字符串集合或
     * 逗号/空白分隔字符串）为期望引用标识，实际引用取自输出中的 {@code [标识]}、
     * {@code [^标识]}、{@code 【标识】} 标记或 JSON 对象的 {@code citations} 数组，分数为
     * 命中的期望引用数除以期望引用总数，通过线为元数据 {@code minCoverage}（或
     * {@code threshold}，缺省 1.0）；未提供期望引用时不可用。
     * {@code RETRIEVAL_HIT} 为检索命中：元数据 {@code expectedDocumentIds} 为期望文档标识，
     * 实际检索标识取自输出 JSON（数组，或对象的 {@code retrievalHits}/{@code hits}/
     * {@code documents}/{@code documentIds}/{@code retrievedIds}/{@code results} 数组，
     * 元素为标识或含 {@code id}/{@code documentId}/{@code docId} 的对象）或纯文本的
     * 分隔符分词（标识须整词相等，子串不算命中），任一期望文档被检索到即通过；
     * 未提供期望文档时不可用。
     * {@code COST_BUDGET} 比较真实成本与预算：实际成本取自输出 JSON 对象的
     * {@code actualCost}/{@code cost} 数值字段，缺失时取元数据 {@code actualCost}；
     * 预算取元数据 {@code costBudget}，缺失时取 {@code budget}；任一缺失、非数值或为负数
     * 时不可用，不以 token 估算代替成本。
     *
     * @param testCase 评测用例，提供期望输出与元数据（各指标所需键见上）
     * @param actual 被测对象的实际输出
     * @return 打分结果；数据不足时分数为 {@code null} 且说明以 {@code unavailable:} 开头
     */
    @Override
    public EvalResult evaluate(EvalCase testCase, String actual) {
        String expected = testCase.expected() == null ? "" : testCase.expected();
        String value = actual == null ? "" : actual;
        return switch (metric) {
            case CITATION_COVERAGE -> citationCoverage(testCase, value);
            case RETRIEVAL_HIT -> retrievalHit(testCase, value);
            case COST_BUDGET -> costBudget(testCase, value);
            case EXACT_MATCH -> binary(testCase, expected.trim().equals(value.trim()));
            case CONTAINS ->
                    binary(
                            testCase,
                            !expected.isBlank()
                                    && value.toLowerCase(Locale.ROOT)
                                            .contains(expected.toLowerCase(Locale.ROOT)));
            case TOKEN_BUDGET -> binary(testCase, estimate(value) <= budget(testCase, 2000));
            case JSON_SCHEMA -> binary(testCase, validJson(value));
            case TOOL_CALL_SCHEMA -> binary(testCase, validToolCall(value, testCase));
        };
    }

    private EvalResult citationCoverage(EvalCase testCase, String value) {
        Set<String> expected = metadataIds(testCase, "expectedCitations");
        if (expected.isEmpty())
            return unavailable(
                    testCase, "metadata expectedCitations is required for CITATION_COVERAGE");
        Double threshold = number(testCase.metadata().get("minCoverage"));
        if (threshold == null) threshold = number(testCase.metadata().get("threshold"));
        if (threshold == null) threshold = 1D;
        if (threshold < 0D || threshold > 1D)
            return unavailable(testCase, "metadata minCoverage must be within [0, 1]");
        Set<String> actual = citationIds(value);
        long matched = expected.stream().filter(actual::contains).count();
        double coverage = matched / (double) expected.size();
        boolean passed = coverage >= threshold;
        return new EvalResult(
                testCase.id(),
                metric,
                coverage,
                passed,
                "citation coverage " + matched + "/" + expected.size());
    }

    private EvalResult retrievalHit(EvalCase testCase, String value) {
        Set<String> expected = metadataIds(testCase, "expectedDocumentIds");
        if (expected.isEmpty())
            return unavailable(
                    testCase, "metadata expectedDocumentIds is required for RETRIEVAL_HIT");
        Set<String> retrieved = retrievedIds(value);
        long hits = expected.stream().filter(retrieved::contains).count();
        boolean passed = hits > 0;
        return new EvalResult(
                testCase.id(),
                metric,
                passed ? 1D : 0D,
                passed,
                (passed ? "retrieval hit " : "retrieval miss ")
                        + hits
                        + "/"
                        + expected.size()
                        + " expected documents retrieved");
    }

    private EvalResult costBudget(EvalCase testCase, String value) {
        Double cost = actualCost(testCase, value);
        Double budget = number(testCase.metadata().get("costBudget"));
        if (budget == null) budget = number(testCase.metadata().get("budget"));
        if (cost == null || budget == null)
            return unavailable(
                    testCase,
                    "actual cost (output JSON actualCost/cost or metadata actualCost) and"
                            + " budget (metadata costBudget or budget) are required for"
                            + " COST_BUDGET");
        if (cost < 0D || budget < 0D)
            return unavailable(testCase, "actual cost and budget must not be negative");
        boolean passed = cost <= budget;
        return new EvalResult(
                testCase.id(),
                metric,
                passed ? 1D : 0D,
                passed,
                "cost " + cost + (passed ? " within budget " : " exceeds budget ") + budget);
    }

    private Double actualCost(EvalCase testCase, String value) {
        Object parsed = parseJson(value);
        if (parsed instanceof Map<?, ?> map) {
            Double cost = number(map.get("actualCost"));
            if (cost == null) cost = number(map.get("cost"));
            if (cost != null) return cost;
        }
        return number(testCase.metadata().get("actualCost"));
    }

    private Set<String> citationIds(String value) {
        Set<String> ids = new LinkedHashSet<>();
        Matcher matcher = CITATION_MARKER.matcher(value);
        while (matcher.find()) {
            String marker = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            addIds(ids, marker);
        }
        Object parsed = parseJson(value);
        if (parsed instanceof Map<?, ?> map) addElementIds(ids, map.get("citations"));
        if (parsed instanceof Collection<?> collection) addElementIds(ids, collection);
        return ids;
    }

    private Set<String> retrievedIds(String value) {
        Set<String> ids = new LinkedHashSet<>();
        Object parsed = parseJson(value);
        if (parsed instanceof Collection<?> collection) {
            addElementIds(ids, collection);
            return ids;
        }
        if (parsed instanceof Map<?, ?> map) {
            for (String key :
                    List.of(
                            "retrievalHits",
                            "hits",
                            "documents",
                            "documentIds",
                            "retrievedIds",
                            "results")) {
                addElementIds(ids, map.get(key));
            }
            return ids;
        }
        for (String token : value.split("[\\s,;|]+")) {
            String id = token.replaceAll("^[\\[\\](){}<>\"']+|[\\[\\](){}<>\"']+$", "");
            if (!id.isBlank()) ids.add(id);
        }
        return ids;
    }

    /** 元数据中的标识集合：集合逐项转字符串，字符串按逗号/分号/空白分隔，其余类型按单值处理。 */
    private Set<String> metadataIds(EvalCase testCase, String key) {
        Set<String> ids = new LinkedHashSet<>();
        Object value = testCase.metadata().get(key);
        if (value instanceof Collection<?> collection) {
            for (Object element : collection) {
                if (element != null) addIds(ids, String.valueOf(element));
            }
        } else if (value != null) {
            addIds(ids, String.valueOf(value));
        }
        return ids;
    }

    /** 数组元素为标识本身，或含 id/documentId/docId/citationId 的对象。 */
    private void addElementIds(Set<String> ids, Object value) {
        if (!(value instanceof Collection<?> collection)) return;
        for (Object element : collection) {
            if (element instanceof Map<?, ?> map) {
                for (String key : List.of("id", "documentId", "docId", "citationId")) {
                    if (map.get(key) != null) {
                        addIds(ids, String.valueOf(map.get(key)));
                        break;
                    }
                }
            } else if (element != null) {
                addIds(ids, String.valueOf(element));
            }
        }
    }

    private void addIds(Set<String> ids, String value) {
        for (String id : value.split("[,;\\s]+")) {
            if (!id.isBlank()) ids.add(id.trim());
        }
    }

    private Object parseJson(String value) {
        if (value.isBlank()) return null;
        try {
            return JSONUtils.parseObject(value, Object.class);
        } catch (RuntimeException ex) {
            // 输出非 JSON 时按无结构数据打分；warn 带原因，区分模型输出不合格与 JSON 工具故障。不记输出原文。
            log.warn(
                    "评估输出 JSON 解析失败，按无结构数据处理: metric={}, errorType={}, errorMessage={}",
                    metric,
                    ex.getClass().getSimpleName(),
                    ex.getMessage());
            return null;
        }
    }

    private Double number(Object value) {
        if (value instanceof Number n) return n.doubleValue();
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private EvalResult binary(EvalCase testCase, boolean passed) {
        return new EvalResult(
                testCase.id(),
                metric,
                passed ? 1D : 0D,
                passed,
                passed ? "passed" : "expected output did not satisfy metric");
    }

    private EvalResult unavailable(EvalCase testCase, String reason) {
        return new EvalResult(testCase.id(), metric, null, false, "unavailable: " + reason);
    }

    private long estimate(String value) {
        return Math.max(1, TokenEstimator.estimateTokens(value));
    }

    private long budget(EvalCase testCase, long fallback) {
        Object value = testCase.metadata().get("budget");
        return value instanceof Number n ? n.longValue() : fallback;
    }

    private boolean validJson(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            JSONUtils.getObjectMapper().readTree(value);
            return true;
        } catch (RuntimeException ex) {
            log.warn(
                    "评估输出不是合法 JSON: metric={}, errorType={}, errorMessage={}",
                    metric,
                    ex.getClass().getSimpleName(),
                    ex.getMessage());
            return false;
        }
    }

    private boolean validToolCall(String value, EvalCase testCase) {
        if (!validJson(value)) return false;
        Object required = testCase.metadata().get("requiredField");
        return required == null || value.contains("\"" + required + "\"");
    }
}

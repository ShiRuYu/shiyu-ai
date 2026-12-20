package com.shiyu.ai.governance.implementation.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.governance.implementation.usage.port.UsageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 当前租户的用量统计接口（{@code /api/governance/usage}）：概览及按日/周/月、
 * 按模型、LLM、Embedding 聚合。各端点有独立的 {@code usage:*} 权限；查询异常
 * 统一记日志并返回失败结果，不抛给前端。
 */
@Slf4j
@Tag(name = "Usage", description = "Usage Stats")
@RestController
@RequestMapping("/api/governance/usage")
public class UsageController {

    /** 当前租户用量统计查询服务。 */
    private final UsageService usageService;

    /**
     * 创建用量统计控制器。
     *
     * @param usageService 当前租户用量统计查询服务。
     */
    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    /**
     * 查询当前租户最近 {@code days} 天的用量概览（所有类型合计）。
     *
     * @param days 向前统计的天数，默认 30。
     * @return 概览数据；查询异常时为失败结果。
     */
    @Operation(summary = "用量概览（所有类型）")
    @SaCheckPermission("usage:overview")
    @GetMapping("/overview")
    public Result<Map<String, Object>> getOverview(
            @RequestParam(defaultValue = "30") int days) {
        try {
            return Result.success(usageService.overview(days));
        } catch (Exception e) {
            log.error("获取用量概览失败", e);
            return Result.fail("获取用量概览失败");
        }
    }

    /**
     * 按日聚合当前租户最近 {@code days} 天用量，按 usage_type 分组。
     *
     * @param days 向前统计的天数，默认 7。
     * @return 每日聚合列表；查询异常时为失败结果。
     */
    @Operation(summary = "按日聚合（所有类型，按 usage_type 分组）")
    @SaCheckPermission("usage:daily")
    @GetMapping("/daily")
    public Result<List<Map<String, Object>>> aggregateByDay(
            @RequestParam(defaultValue = "7") int days) {
        try {
            return Result.success(usageService.byDay(days));
        } catch (Exception e) {
            log.error("按日聚合查询失败", e);
            return Result.fail("按日聚合查询失败");
        }
    }

    /**
     * 按周聚合当前租户最近 {@code weeks} 周用量，按 usage_type 分组。
     *
     * @param weeks 向前统计的周数，默认 4。
     * @return 每周聚合列表；查询异常时为失败结果。
     */
    @Operation(summary = "按周聚合（所有类型，按 usage_type 分组）")
    @SaCheckPermission("usage:weekly")
    @GetMapping("/weekly")
    public Result<List<Map<String, Object>>> aggregateByWeek(
            @RequestParam(defaultValue = "4") int weeks) {
        try {
            return Result.success(usageService.byWeek(weeks));
        } catch (Exception e) {
            log.error("按周聚合查询失败", e);
            return Result.fail("按周聚合查询失败");
        }
    }

    /**
     * 按月聚合当前租户最近 {@code months} 个月用量，按 usage_type 分组。
     *
     * @param months 向前统计的月数，默认 6。
     * @return 每月聚合列表；查询异常时为失败结果。
     */
    @Operation(summary = "按月聚合（所有类型，按 usage_type 分组）")
    @SaCheckPermission("usage:monthly")
    @GetMapping("/monthly")
    public Result<List<Map<String, Object>>> aggregateByMonth(
            @RequestParam(defaultValue = "6") int months) {
        try {
            return Result.success(usageService.byMonth(months));
        } catch (Exception e) {
            log.error("按月聚合查询失败", e);
            return Result.fail("按月聚合查询失败");
        }
    }

    /**
     * 按模型聚合当前租户最近 {@code days} 天的 LLM 用量。
     *
     * @param days 向前统计的天数，默认 30。
     * @return 各模型的聚合列表；查询异常时为失败结果。
     */
    @Operation(summary = "LLM 按模型聚合")
    @SaCheckPermission("usage:model")
    @GetMapping("/by-model")
    public Result<List<Map<String, Object>>> aggregateByModel(
            @RequestParam(defaultValue = "30") int days) {
        try {
            return Result.success(usageService.byModel(days));
        } catch (Exception e) {
            log.error("按模型聚合查询失败", e);
            return Result.fail("按模型聚合查询失败");
        }
    }

    /**
     * 按日聚合当前租户最近 {@code days} 天的 LLM 用量（含 Token 与费用）。
     *
     * @param days 向前统计的天数，默认 7。
     * @return 每日 LLM 聚合列表；查询异常时为失败结果。
     */
    @Operation(summary = "LLM 按日聚合（含 token/cost）")
    @SaCheckPermission("usage:llm")
    @GetMapping("/llm/daily")
    public Result<List<Map<String, Object>>> aggregateLlmByDay(
            @RequestParam(defaultValue = "7") int days) {
        try {
            return Result.success(usageService.llmByDay(days));
        } catch (Exception e) {
            log.error("LLM 按日聚合失败", e);
            return Result.fail("LLM 按日聚合失败");
        }
    }

    /**
     * 按周聚合当前租户最近 {@code weeks} 周的 LLM 用量（含 Token 与费用）。
     *
     * @param weeks 向前统计的周数，默认 4。
     * @return 每周 LLM 聚合列表；查询异常时为失败结果。
     */
    @Operation(summary = "LLM 按周聚合（含 token/cost）")
    @SaCheckPermission("usage:llm")
    @GetMapping("/llm/weekly")
    public Result<List<Map<String, Object>>> aggregateLlmByWeek(
            @RequestParam(defaultValue = "4") int weeks) {
        try {
            return Result.success(usageService.llmByWeek(weeks));
        } catch (Exception e) {
            log.error("LLM 按周聚合失败", e);
            return Result.fail("LLM 按周聚合失败");
        }
    }

    /**
     * 按月聚合当前租户最近 {@code months} 个月的 LLM 用量（含 Token 与费用）。
     *
     * @param months 向前统计的月数，默认 6。
     * @return 每月 LLM 聚合列表；查询异常时为失败结果。
     */
    @Operation(summary = "LLM 按月聚合（含 token/cost）")
    @SaCheckPermission("usage:llm")
    @GetMapping("/llm/monthly")
    public Result<List<Map<String, Object>>> aggregateLlmByMonth(
            @RequestParam(defaultValue = "6") int months) {
        try {
            return Result.success(usageService.llmByMonth(months));
        } catch (Exception e) {
            log.error("LLM 按月聚合失败", e);
            return Result.fail("LLM 按月聚合失败");
        }
    }

    /**
     * 查询当前租户最近 {@code days} 天的 Embedding 用量概览。
     *
     * @param days 向前统计的天数，默认 30。
     * @return Embedding 概览数据；查询异常时为失败结果。
     */
    @Operation(summary = "Embedding 用量概览")
    @SaCheckPermission("usage:embedding")
    @GetMapping("/embedding/overview")
    public Result<Map<String, Object>> getEmbeddingOverview(
            @RequestParam(defaultValue = "30") int days) {
        try {
            return Result.success(usageService.embeddingOverview(days));
        } catch (Exception e) {
            log.error("获取 Embedding 用量概览失败", e);
            return Result.fail("获取 Embedding 用量概览失败");
        }
    }
}

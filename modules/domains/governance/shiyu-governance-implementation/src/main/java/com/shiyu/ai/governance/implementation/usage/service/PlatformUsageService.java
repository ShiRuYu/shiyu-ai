package com.shiyu.ai.governance.implementation.usage.service;

import com.shiyu.ai.governance.implementation.usage.port.repository.PlatformUsageRepository;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 提供 平台 用量 的查询、创建、更新及调用服务，协调业务变更和领域协作。
 */
@Service
public final class PlatformUsageService {

    private final PlatformUsageRepository repository;

    /**
     * 创建平台用量统计服务。
     *
     * @param repository 平台统计专用仓储。
     */
    public PlatformUsageService(PlatformUsageRepository repository) {
        this.repository = repository;
    }

    public Map<String, Object> overview(int days) {
        return repository.getOverview(days);
    }

    public Map<String, Object> overview() {
        return repository.getOverview();
    }

    public List<Map<String, Object>> byDay(int days) {
        return repository.aggregateByDay(days);
    }

    public List<Map<String, Object>> byWeek(int weeks) {
        return repository.aggregateByWeek(weeks);
    }

    public List<Map<String, Object>> byMonth(int months) {
        return repository.aggregateByMonth(months);
    }

    public List<Map<String, Object>> byModel(int days) {
        return repository.aggregateByModel(days);
    }

    public List<Map<String, Object>> byModel() {
        return repository.aggregateByModel();
    }

    public List<Map<String, Object>> llmByDay(int days) {
        return repository.aggregateLlmByDay(days);
    }

    public List<Map<String, Object>> llmByWeek(int weeks) {
        return repository.aggregateLlmByWeek(weeks);
    }

    public List<Map<String, Object>> llmByMonth(int months) {
        return repository.aggregateLlmByMonth(months);
    }

    public Map<String, Object> embeddingOverview(int days) {
        return repository.getEmbeddingOverview(days);
    }

    public Map<String, Object> embeddingOverview() {
        return repository.getEmbeddingOverview();
    }
}

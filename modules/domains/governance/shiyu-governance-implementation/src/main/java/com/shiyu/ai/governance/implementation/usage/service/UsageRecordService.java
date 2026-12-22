package com.shiyu.ai.governance.implementation.usage.service;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.governance.contract.UsageRecordResult;
import com.shiyu.ai.governance.implementation.usage.domain.model.UsageRecordBO;
import com.shiyu.ai.governance.implementation.usage.model.ModelPricing;
import com.shiyu.ai.governance.implementation.usage.port.BillingPriceProvider;
import com.shiyu.ai.governance.implementation.usage.port.repository.UsageRecordRepository;
import com.shiyu.ai.governance.implementation.usage.realtime.UsageRealtimePublisher;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.error.DomainAccessDeniedException;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用量计量写入服务：把 LLM/Embedding 调用计量落库并推送实时用量事件。
 *
 * <p>事件入口 {@link #record} 校验 actor 与事件的租户/用户一致后幂等写入
 * （同租户 sourceType + sourceId 只落一条，重复返回 DUPLICATE 且不重复推送）；
 * 直调入口 recordUsage/recordEmbedding 每次生成随机 correlationId 直接插入，
 * 不做幂等。LLM 费用优先用事件自带费用，其次 BillingPriceProvider 单价快照，
 * 再其次本地 ModelPricing 估算，都缺失时记 costKnown=false 的未知费用，
 * 落库 cost 列为 0 但不计入费用汇总。实时推送失败只记日志，不影响落库结果。
 */
@Slf4j
public class UsageRecordService implements UsageGovernance {

    /** 用量记录仓储，负责幂等写入与租户校验。 */
    private final UsageRecordRepository usageRecordRepository;
    private final Map<String, ModelPricing> pricingMap = new ConcurrentHashMap<>();
    /** 可选的实时用量推送器，为 null 时只落库不推送。 */
    private UsageRealtimePublisher realtimePublisher;
    /** 可选的计费单价端口，优先于本地定价表估算费用。 */
    private BillingPriceProvider billingPriceProvider;

    /**
     * 创建用量计量服务；实时推送器与计费单价端口通过 setter 可选注入。
     *
     * @param usageRecordRepository 用量记录仓储
     */
    public UsageRecordService(UsageRecordRepository usageRecordRepository) {
        this.usageRecordRepository = usageRecordRepository;
    }

    /**
     * 注入实时用量推送器；不注入（或传 null）时用量只落库、不推送。
     *
     * @param publisher 实时用量推送器，可为 null
     */
    public void setRealtimePublisher(UsageRealtimePublisher publisher) {
        this.realtimePublisher = publisher;
    }

    /**
     * 记录一条用量计量事件（幂等）。
     *
     * <p>先校验 actor 的租户与用户和事件一致，不一致抛 DomainAccessDeniedException，
     * 防止借他人身份计量。LLM 事件未带费用时按单价快照/本地定价补算；
     * 明细（平台、模型、token、费用、costKnown、定价版本等）写入 extInfo JSON。
     * 靠 (tenant, sourceType, sourceId) 唯一键去重：重复事件不落库、不推送。
     *
     * @param actor 调用方上下文，租户与用户必须与事件一致
     * @param envelope 用量计量事件信封，含租户、用户、correlationId 与计量明细
     * @return RECORDED 表示本次新落库；DUPLICATE 表示该业务事件已记录过
     */
    @Override
    public UsageRecordResult record(
            ActorContext actor, DomainEventEnvelope<UsageMeasurement> envelope) {
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(envelope, "envelope must not be null");
        actor.requireTenant(envelope.tenantId());
        if (!actor.userId().equals(envelope.userId())) {
            throw new DomainAccessDeniedException(
                    "ACTOR_MISMATCH", "The usage event user does not match the actor");
        }

        UsageMeasurement measurement = envelope.event();
        String usageType = measurement.attributes().getOrDefault("usageType", "METERED");
        String platform = measurement.attributes().getOrDefault("platform", "UNKNOWN");
        String model = measurement.attributes().getOrDefault("model", "UNKNOWN");
        BigDecimal cost = measurement.cost();
        String pricingVersion = measurement.attributes().get("pricingVersion");
        if (cost == null && "LLM".equalsIgnoreCase(usageType)) {
            PricedCost pricedCost =
                    calculateCost(
                            platform, model, measurement.inputTokens(), measurement.outputTokens());
            cost = pricedCost.amount();
            pricingVersion = pricedCost.version();
        }
        Map<String, Object> payload = new java.util.HashMap<>();
        measurement.attributes().forEach(payload::put);
        payload.put("sourceType", measurement.sourceType().name());
        payload.put("sourceId", measurement.sourceId());
        payload.put("inputTokens", measurement.inputTokens());
        payload.put("outputTokens", measurement.outputTokens());
        payload.put("totalTokens", measurement.inputTokens() + measurement.outputTokens());
        payload.put("cost", cost);
        payload.put("costKnown", cost != null);
        if (pricingVersion == null) {
            payload.remove("pricingVersion");
        } else {
            payload.put("pricingVersion", pricingVersion);
        }
        payload.put("latencyMs", measurement.latencyMs());

        String sessionId = measurement.attributes().get("sessionId");
        UsageRecordBO record =
                buildRecord(
                        usageType,
                        measurement.latencyMs(),
                        envelope.tenantId(),
                        envelope.userId().value(),
                        sessionId,
                        JSONUtils.toJsonString(payload));
        record.setSourceType(measurement.sourceType().name());
        record.setSourceId(measurement.sourceId());
        record.setCorrelationId(envelope.correlationId().value());
        record.setInputTokens(measurement.inputTokens());
        record.setOutputTokens(measurement.outputTokens());
        record.setCost(cost == null ? BigDecimal.ZERO : cost);
        record.setOccurredAt(
                LocalDateTime.ofInstant(envelope.occurredAt(), java.time.ZoneOffset.UTC));

        boolean inserted = usageRecordRepository.insertIfAbsent(record);
        if (inserted) {
            if ("LLM".equalsIgnoreCase(usageType)) {
                publishUsageEvent(
                        envelope.tenantId(),
                        platform,
                        model,
                        safeInt(measurement.inputTokens()),
                        safeInt(measurement.outputTokens()),
                        measurement.latencyMs(),
                        cost == null ? null : cost.doubleValue());
            } else if ("EMBEDDING".equalsIgnoreCase(usageType)) {
                publishEmbeddingEvent(
                        envelope.tenantId(),
                        measurement.attributes().getOrDefault("model", "UNKNOWN"),
                        safeInt("textLength", measurement.sourceId(), measurement.attributes().get("textLength")),
                        safeInt(
                                "estimatedTokens",
                                measurement.sourceId(),
                                measurement
                                        .attributes()
                                        .getOrDefault(
                                                "estimatedTokens",
                                                Long.toString(measurement.inputTokens()))),
                        safeInt(
                                "vectorCount",
                                measurement.sourceId(),
                                measurement.attributes().get("vectorCount")),
                        measurement.latencyMs());
            }
        }
        return inserted ? UsageRecordResult.RECORDED : UsageRecordResult.DUPLICATE;
    }

    /**
     * 注入计费单价端口；注入后 LLM 费用优先按其单价快照计算，
     * 快照缺失时再回退本地定价表。
     *
     * @param provider 计费单价端口，可为 null（只用本地定价表）
     */
    public void setBillingPriceProvider(BillingPriceProvider provider) {
        this.billingPriceProvider = provider;
    }

    /**
     * 注册一条本地兜底定价，按 platform:model 为键存入内存定价表；
     * 同键重复注册时后者覆盖前者。
     *
     * @param pricing 本地定价（每 1K token 单价）
     */
    public void registerPricing(ModelPricing pricing) {
        pricingMap.put(pricing.getPlatform() + ":" + pricing.getModel(), pricing);
    }

    /**
     * 直接记录一次 LLM 调用用量并推送实时事件（非幂等，每次调用落一条）。
     *
     * <p>费用按单价快照/本地定价计算，无定价时记未知费用（costKnown=false）。
     * generationRunId 非空时来源记为 GENERATION_RUN 且以其为 sourceId，
     * 否则来源为 MODEL_CALL、sourceId 取 sessionId 或记录主键。
     *
     * @param platform 平台编码
     * @param model 模型名
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 调用延迟（毫秒）
     * @param tenantId 归属租户，不能为 null
     * @param userId 归属用户，必须为正数
     * @param sessionId 会话标识，可为 null
     * @param generationRunId 生成运行标识，可为 null；非空时作为来源标识 sourceId
     */
    public void recordUsage(
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            TenantId tenantId,
            Long userId,
            String sessionId,
            String generationRunId) {
        PricedCost pricedCost = calculateCost(platform, model, promptTokens, completionTokens);
        BigDecimal cost = pricedCost.amount();

        int totalTokens = promptTokens + completionTokens;
        Map<String, Object> usage = new java.util.HashMap<>();
        usage.put("platform", platform);
        usage.put("model", model);
        usage.put("promptTokens", promptTokens);
        usage.put("completionTokens", completionTokens);
        usage.put("totalTokens", totalTokens);
        usage.put("cost", cost);
        usage.put("costKnown", cost != null);
        if (pricedCost.version() != null) usage.put("pricingVersion", pricedCost.version());
        if (generationRunId != null && !generationRunId.isBlank())
            usage.put("generationRunId", generationRunId);
        String extInfo = JSONUtils.toJsonString(usage);

        UsageRecordBO record = buildRecord("LLM", latencyMs, tenantId, userId, sessionId, extInfo);
        record.setSourceType(
                generationRunId == null || generationRunId.isBlank()
                        ? "MODEL_CALL"
                        : "GENERATION_RUN");
        record.setSourceId(firstNonBlank(generationRunId, sessionId, record.getId()));
        record.setCorrelationId(UUID.randomUUID().toString());
        record.setInputTokens((long) promptTokens);
        record.setOutputTokens((long) completionTokens);
        record.setCost(cost == null ? BigDecimal.ZERO : cost);
        record.setOccurredAt(record.getCreateTime());

        usageRecordRepository.insert(record);
        log.debug(
                "LLM 用量已保存: platform={}, model={}, tokens={}, cost={}, latency={}ms",
                platform,
                model,
                totalTokens,
                cost,
                latencyMs);

        publishUsageEvent(
                tenantId,
                platform,
                model,
                promptTokens,
                completionTokens,
                latencyMs,
                cost == null ? null : cost.doubleValue());
    }

    /** 记录 Embedding 用量 */
    public void recordEmbedding(
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs,
            TenantId tenantId,
            Long userId,
            String sessionId) {
        String extInfo =
                JSONUtils.toJsonString(
                        Map.of(
                                "model", model,
                                "textLength", textLength,
                                "estimatedTokens", estimatedTokens,
                                "vectorCount", vectorCount));

        UsageRecordBO record =
                buildRecord("EMBEDDING", latencyMs, tenantId, userId, sessionId, extInfo);
        record.setSourceType("EMBEDDING_CALL");
        record.setSourceId(firstNonBlank(sessionId, record.getId()));
        record.setCorrelationId(UUID.randomUUID().toString());
        record.setInputTokens((long) estimatedTokens);
        record.setOutputTokens(0L);
        record.setCost(BigDecimal.ZERO);
        record.setOccurredAt(record.getCreateTime());

        usageRecordRepository.insert(record);
        log.debug(
                "Embedding 用量已保存: model={}, tokens≈{}, vectors={}, latency={}ms",
                model,
                estimatedTokens,
                vectorCount,
                latencyMs);

        if (realtimePublisher != null) {
            try {
                realtimePublisher.publishEmbeddingUsage(
                        tenantId, model, textLength, estimatedTokens, vectorCount, latencyMs);
            } catch (Exception e) {
                log.warn(
                        "WebSocket 推送 Embedding 用量失败: model={}, tenantId={}, userId={}, sessionId={}",
                        model,
                        tenantId == null ? null : tenantId.value(),
                        userId,
                        sessionId,
                        e);
            }
        }
    }

    private UsageRecordBO buildRecord(
            String usageType,
            long latencyMs,
            TenantId tenantId,
            Long userId,
            String sessionId,
            String extInfo) {
        UsageRecordBO record = new UsageRecordBO();
        record.setId(UUID.randomUUID().toString().replace("-", ""));
        record.setUsageType(usageType);
        record.setLatencyMs(latencyMs);
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        record.setTenantId(tenantId.value());
        record.setUserId(requirePositiveId(userId, "userId"));
        record.setSessionId(sessionId);
        record.setExtInfo(extInfo);
        record.setCreateTime(LocalDateTime.now());
        return record;
    }

    private static Long requirePositiveId(Long value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) return candidate;
        }
        throw new IllegalArgumentException("at least one source identifier is required");
    }

    private void publishUsageEvent(
            TenantId tenantId,
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            Double cost) {
        if (realtimePublisher != null) {
            try {
                realtimePublisher.publishUsageRecord(
                        tenantId, platform, model, promptTokens, completionTokens, latencyMs, cost);
            } catch (Exception e) {
                log.warn(
                        "WebSocket 推送用量失败: platform={}, model={}", platform, model, e);
            }
        }
    }

    private void publishEmbeddingEvent(
            TenantId tenantId,
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs) {
        if (realtimePublisher != null) {
            try {
                realtimePublisher.publishEmbeddingUsage(
                        tenantId, model, textLength, estimatedTokens, vectorCount, latencyMs);
            } catch (Exception e) {
                log.warn("WebSocket 推送 Embedding 用量失败: model={}", model, e);
            }
        }
    }

    private static int safeInt(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, value));
    }

    private PricedCost calculateCost(
            String platform, String model, long promptTokens, long completionTokens) {
        BillingPriceProvider.PriceSnapshot snapshot =
                billingPriceProvider == null ? null : billingPriceProvider.price(platform, model);
        if (snapshot != null) {
            BigDecimal cost =
                    snapshot.promptPerToken()
                            .multiply(BigDecimal.valueOf(promptTokens))
                            .add(
                                    snapshot.completionPerToken()
                                            .multiply(BigDecimal.valueOf(completionTokens)));
            return new PricedCost(cost, snapshot.version());
        }

        ModelPricing pricing = pricingMap.get(platform + ":" + model);
        if (pricing != null) {
            return new PricedCost(
                    BigDecimal.valueOf(
                            pricing.calculateCost(
                                    safeInt(promptTokens), safeInt(completionTokens))),
                    "local-model-pricing");
        }
        return new PricedCost(null, null);
    }

    /** 一次用量计算得到的费用和费率版本。 */
    private record PricedCost(BigDecimal amount, String version) {}

    private static int safeInt(String field, String sourceId, String value) {
        if (value == null || value.isBlank()) return 0;
        try {
            return safeInt(Long.parseLong(value));
        } catch (NumberFormatException malformed) {
            log.warn(
                    "Malformed usage attribute treated as 0: field={}, sourceId={}, value={}",
                    field,
                    sourceId,
                    value.length() <= 64 ? value : value.substring(0, 64) + "...",
                    malformed);
            return 0;
        }
    }

    /**
     * 返回已注册的本地兜底定价条数（按 platform:model 去重后）。
     *
     * @return 本地定价表大小
     */
    public int getPricingCount() {
        return pricingMap.size();
    }
}

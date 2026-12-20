package com.shiyu.ai.model.implementation.infrastructure.embedding.impl;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.contract.api.EmbeddingService;
import com.shiyu.ai.model.implementation.domain.event.EmbeddingCallEvent;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 文本向量化服务：优先用 Spring 注入的 EmbeddingModel（云端），
 * 无注入时反射加载本地 BGE-small-zh-v1.5 ONNX 模型；两者皆无时调用抛 IllegalStateException。
 *
 * <p>每次调用发布 EmbeddingCallEvent（模型名固定记为 BGE-small-zh-v1.5、
 * 文本长度、估算 token、条数、耗时与租户/用户），供用量统计。
 */
@Slf4j
@Service
public class LangChain4jEmbeddingService implements EmbeddingService {

    /**
     * 实际向量模型；云端与本地均未配置时为 null。
     */
    private final EmbeddingModel embeddingModel;
    /**
     * 本地 BGE 模型加载失败原因；未尝试本地加载或加载成功时为 null。
     * 区分「未启用 offline-models」（ClassNotFoundException）与「jar 在但加载失败」。
     */
    private final Throwable localModelLoadFailure;
    /**
     * 用量事件发布器。
     */
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 装配向量服务：有注入的 EmbeddingModel 用注入的，否则尝试本地 BGE 模型（加载失败为 null，服务仍可启动）。
     *
     * @param embeddingModels 注入的向量模型提供者，可无可用 Bean
     * @param eventPublisher 用量事件发布器
     */
    @Autowired
    public LangChain4jEmbeddingService(
            ObjectProvider<EmbeddingModel> embeddingModels,
            ApplicationEventPublisher eventPublisher) {
        EmbeddingModel injected = embeddingModels.getIfAvailable();
        if (injected != null) {
            this.embeddingModel = injected;
            this.localModelLoadFailure = null;
        } else {
            LocalModel local = loadLocalModel();
            this.embeddingModel = local.model();
            this.localModelLoadFailure = local.failure();
        }
        this.eventPublisher = eventPublisher;
        log.info("EmbeddingService 初始化完成, 维度={}", modelDimension(this.embeddingModel));
    }

    // 保留无参构造用于手动测试场景
    /**
     * 无参构造（手动测试用）：只尝试本地 BGE 模型，事件发布为空操作。
     */
    public LangChain4jEmbeddingService() {
        LocalModel local = loadLocalModel();
        this.embeddingModel = local.model();
        this.localModelLoadFailure = local.failure();
        this.eventPublisher = event -> {};
    }

    /** 本地模型加载结果：model 与 failure 至多一个非 null。 */
    private record LocalModel(EmbeddingModel model, Throwable failure) {}

    /**
     * 将单条文本向量化并发布用量事件（不带用户维度）。
     *
     * @param tenantId 调用租户，不能为 null
     * @param text 待向量化文本
     * @return 向量数组，长度为 {@link #dimension()}
     * @throws IllegalArgumentException tenantId 为 null 时抛出
     * @throws IllegalStateException 未配置任何向量模型时抛出
     */
    @Override
    public float[] embed(TenantId tenantId, String text) {
        return embedInternal(tenantId, null, text);
    }

    /**
     * 将单条文本向量化并发布用量事件，租户与用户取自操作主体。
     *
     * @param actor 操作主体，不能为 null
     * @param text 待向量化文本
     * @return 向量数组，长度为 {@link #dimension()}
     * @throws IllegalArgumentException actor 为 null 时抛出
     * @throws IllegalStateException 未配置任何向量模型时抛出
     */
    @Override
    public float[] embed(ActorContext actor, String text) {
        if (actor == null) {
            throw new IllegalArgumentException("actor is required");
        }
        return embedInternal(actor.tenantId(), actor.userId(), text);
    }

    private float[] embedInternal(TenantId tenantId, UserId userId, String text) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        requireModel();
        long startMs = System.currentTimeMillis();
        Embedding embedding = embeddingModel.embed(text).content();
        long latencyMs = System.currentTimeMillis() - startMs;

        int estimatedTokens = TokenEstimator.estimateTokens(text);
        eventPublisher.publishEvent(
                new EmbeddingCallEvent(
                        "BGE-small-zh-v1.5",
                        text.length(),
                        estimatedTokens,
                        1,
                        latencyMs,
                        tenantId,
                        userId));

        log.debug(
                "Embedding 完成: textLen={}, tokens≈{}, latency={}ms",
                text.length(),
                estimatedTokens,
                latencyMs);
        return embedding.vector();
    }

    /**
     * 批量向量化：一次 embedAll 调用处理全部文本，只发布一条汇总用量事件。
     *
     * @param tenantId 调用租户（写入用量事件）
     * @param texts 待向量化文本列表
     * @return 与输入同序的向量列表
     * @throws IllegalStateException 未配置任何向量模型时抛出
     */
    @Override
    public List<float[]> embedBatch(TenantId tenantId, List<String> texts) {
        requireModel();
        long startMs = System.currentTimeMillis();
        List<TextSegment> segments = texts.stream().map(TextSegment::from).toList();
        List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
        long latencyMs = System.currentTimeMillis() - startMs;

        int totalTextLen = texts.stream().mapToInt(String::length).sum();
        int estimatedTokens = TokenEstimator.estimateTokens(String.join("", texts));
        eventPublisher.publishEvent(
                new EmbeddingCallEvent(
                        "BGE-small-zh-v1.5",
                        totalTextLen,
                        estimatedTokens,
                        texts.size(),
                        latencyMs,
                        tenantId));

        log.debug(
                "Embedding 批处理完成: batchSize={}, totalLen={}, tokens≈{}, latency={}ms",
                texts.size(),
                totalTextLen,
                estimatedTokens,
                latencyMs);
        return embeddings.stream().map(Embedding::vector).toList();
    }

    /**
     * 返回向量维度；未配置模型时为 0。
     *
     * @return 向量维度
     */
    @Override
    public int dimension() {
        return modelDimension(embeddingModel);
    }

    private static int modelDimension(EmbeddingModel model) {
        return model == null ? 0 : model.dimension();
    }

    private void requireModel() {
        if (embeddingModel != null) return;
        if (localModelLoadFailure != null
                && !(localModelLoadFailure instanceof ClassNotFoundException)) {
            throw new IllegalStateException(
                    "local BGE embedding model failed to load ("
                            + localModelLoadFailure.getClass().getSimpleName()
                            + ": "
                            + localModelLoadFailure.getMessage()
                            + "); check the offline-models dependency or enable a cloud provider",
                    localModelLoadFailure);
        }
        throw new IllegalStateException(
                "EmbeddingModel is not configured; enable a cloud provider or offline-models");
    }

    /**
     * 反射加载本地 BGE-small-zh-v1.5 ONNX 模型；失败不阻断启动，但打 warn 带异常并保留原因，
     * 避免 jar 缺失/版本不兼容时只剩「not configured」无从定位。
     */
    private static LocalModel loadLocalModel() {
        try {
            Class<?> type =
                    Class.forName(
                            "dev.langchain4j.model.embedding.onnx.bgesmallzhv15.BgeSmallZhV15EmbeddingModel");
            return new LocalModel(
                    (EmbeddingModel) type.getDeclaredConstructor().newInstance(), null);
        } catch (ReflectiveOperationException | LinkageError exception) {
            log.warn(
                    "本地 BGE embedding 模型加载失败，embedding 不可用"
                            + "（未启用 offline-models 时为预期）",
                    exception);
            return new LocalModel(null, exception);
        }
    }

}

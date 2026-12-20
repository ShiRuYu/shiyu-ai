package com.shiyu.ai.knowledge.implementation.infrastructure.provider.adapter;

import com.shiyu.ai.knowledge.implementation.domain.port.provider.EmbeddingProvider;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.contract.api.EmbeddingService;

import lombok.RequiredArgsConstructor;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * 嵌入提供者适配：把知识域的 {@code EmbeddingProvider} 端口委托给模型域已有的
 * {@code EmbeddingService}，不做缓存、批处理或降级，异常原样上抛；以 {@code @Primary}
 * 作为默认实现。
 */
@Primary
@Component
@RequiredArgsConstructor
public class ExistingEmbeddingProvider implements EmbeddingProvider {

    /**
     * 模型域嵌入服务：实际计算文本向量，本类只做端口转发。
     */
    private final EmbeddingService embeddingService;

    /**
     * 返回本提供者的配置档标识。
     *
     * @return 固定为 {@code "default"}
     */
    @Override
    public String profile() {
        return "default";
    }

    /**
     * 委托模型域嵌入服务按租户计算文本向量。
     *
     * @param tenantId 文本所属租户标识
     * @param text 待嵌入文本
     * @return 嵌入向量，维度由模型域服务决定
     */
    @Override
    public float[] embed(TenantId tenantId, String text) {
        return embeddingService.embed(tenantId, text);
    }

    /**
     * 委托模型域嵌入服务按操作者上下文计算文本向量。
     *
     * @param actor 操作者上下文，提供租户与用户身份
     * @param text 待嵌入文本
     * @return 嵌入向量，维度由模型域服务决定
     */
    @Override
    public float[] embed(ActorContext actor, String text) {
        return embeddingService.embed(actor, text);
    }
}

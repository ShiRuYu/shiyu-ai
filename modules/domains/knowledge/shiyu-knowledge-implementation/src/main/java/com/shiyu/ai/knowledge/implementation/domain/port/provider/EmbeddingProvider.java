package com.shiyu.ai.knowledge.implementation.domain.port.provider;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

/**
 * 文本嵌入端口：把文本编码为向量，供文档切片入库与查询向量化使用；
 * 每个实现以 profile 标识自己，知识空间按 embeddingProfile 选用。
 */
public interface EmbeddingProvider {
    /**
     * 返回本实现所服务的嵌入配置档案标识，与空间的 embeddingProfile 对应。
     *
     * @return 配置档案标识，如 default
     */
    String profile();

    /**
     * 把一段文本编码为嵌入向量。
     *
     * @param tenantId 文本所属租户，用于模型调度与用量归属
     * @param text 待编码文本，如切片内容或查询文本
     * @return 嵌入向量，维度由所用模型决定
     */
    float[] embed(TenantId tenantId, String text);

    /**
     * 把一段文本编码为嵌入向量，租户取自调用方上下文。
     *
     * @param actor 调用方上下文，不能为空
     * @param text 待编码文本，如切片内容或查询文本
     * @return 嵌入向量，维度由所用模型决定
     */
    default float[] embed(ActorContext actor, String text) {
        if (actor == null) {
            throw new IllegalArgumentException("actor is required");
        }
        return embed(actor.tenantId(), text);
    }
}

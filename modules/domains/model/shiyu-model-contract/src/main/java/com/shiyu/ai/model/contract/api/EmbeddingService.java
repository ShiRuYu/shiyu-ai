package com.shiyu.ai.model.contract.api;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 文本向量化契约：按租户配置的嵌入模型把文本转成定长向量，供检索与相似度计算使用。
 */
public interface EmbeddingService {
    /**
     * 为单段文本生成嵌入向量。
     *
     * @param tenantId 租户，决定使用哪套嵌入模型配置
     * @param text 待向量化的文本
     * @return 长度为 {@link #dimension()} 的向量
     */
    float[] embed(TenantId tenantId, String text);

    /**
     * 为单段文本生成嵌入向量，租户取自操作主体。
     *
     * @param actor 当前操作主体，不能为空
     * @param text 待向量化的文本
     * @return 长度为 {@link #dimension()} 的向量
     */
    default float[] embed(ActorContext actor, String text) {
        if (actor == null) {
            throw new IllegalArgumentException("actor is required");
        }
        return embed(actor.tenantId(), text);
    }

    /**
     * 批量生成嵌入向量，结果顺序与输入一一对应。
     *
     * @param tenantId 租户，决定使用哪套嵌入模型配置
     * @param texts 待向量化的文本列表
     * @return 与 texts 等长、同序的向量列表
     */
    List<float[]> embedBatch(TenantId tenantId, List<String> texts);

    /**
     * 返回当前嵌入模型的向量维度。
     *
     * @return 每个向量的元素个数
     */
    int dimension();
}

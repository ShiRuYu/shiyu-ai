package com.shiyu.ai.model.implementation.infrastructure.gateway.model;

import java.util.List;
import java.util.Set;

/**
 * 某平台上某模型的能力画像：路由选模型与参数裁剪的依据。
 * 构造时归一化：features 为空默认仅 chat、contextWindow 非正默认 8192、
 * maxOutputTokens 非正默认 4096。
 *
 * @param provider 平台编码，必填非空
 * @param model 模型标识，必填非空
 * @param features 能力特性集合，如 chat、tool_calls、structured
 * @param contextWindow 上下文窗口 token 数
 * @param streaming 是否支持流式输出
 * @param tools 是否支持工具调用
 * @param parallelTools 是否支持并行工具调用
 * @param multimodal 是否支持多模态输入
 * @param jsonSchema 是否支持结构化输出（JSON Schema 约束）
 * @param reasoningLevels 支持的推理强度档位列表，无则为空
 * @param maxOutputTokens 单次输出 token 上限
 * @param streamUsage 流式输出是否回传用量
 * @param cacheUsage 是否回传缓存用量明细
 * @param cancellation 是否支持取消进行中的请求
 */
public record ModelProviderCapabilities(
        String provider,
        String model,
        Set<String> features,
        int contextWindow,
        boolean streaming,
        boolean tools,
        boolean parallelTools,
        boolean multimodal,
        boolean jsonSchema,
        List<String> reasoningLevels,
        int maxOutputTokens,
        boolean streamUsage,
        boolean cacheUsage,
        boolean cancellation) {
    public ModelProviderCapabilities(
            String provider, String model, Set<String> features, int contextWindow) {
        this(
                provider,
                model,
                features,
                contextWindow,
                true,
                features != null && features.contains("tool_calls"),
                features != null && features.contains("parallel_tool_calls"),
                false,
                features != null && features.contains("structured"),
                List.of(),
                4096,
                true,
                false,
                true);
    }

    public ModelProviderCapabilities {
        if (provider == null || provider.isBlank() || model == null || model.isBlank())
            throw new IllegalArgumentException("provider and model are required");
        features = features == null ? Set.of("chat") : Set.copyOf(features);
        contextWindow = contextWindow <= 0 ? 8192 : contextWindow;
        reasoningLevels = reasoningLevels == null ? List.of() : List.copyOf(reasoningLevels);
        maxOutputTokens = maxOutputTokens <= 0 ? 4096 : maxOutputTokens;
    }

    public boolean supports(String feature) {
        return feature != null && features.contains(feature);
    }
}

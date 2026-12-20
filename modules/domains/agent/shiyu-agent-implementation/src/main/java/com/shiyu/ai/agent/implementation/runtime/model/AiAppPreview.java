package com.shiyu.ai.agent.implementation.runtime.model;

import com.shiyu.ai.agent.contract.runtime.*;

import java.util.Map;

/**
 * 应用版本预览结果：不实际执行，只解析配置给出提示词哈希、模型与可执行状态，
 * 供发布前检查与界面展示。
 *
 * @param appId 应用标识
 * @param appVersionId 版本标识
 * @param status 版本状态
 * @param promptHash 提示词内容哈希，用于比对配置是否变化
 * @param model 配置中指定的模型名，可为 null
 * @param configuration 解析后的配置键值对，为 null 时归一为空 Map
 * @param executable 配置是否完整可执行
 */
public record AiAppPreview(
        String appId,
        String appVersionId,
        String status,
        String promptHash,
        String model,
        Map<String, Object> configuration,
        boolean executable) {
    public AiAppPreview {
        configuration = configuration == null ? Map.of() : Map.copyOf(configuration);
    }
}

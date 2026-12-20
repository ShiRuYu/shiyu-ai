package com.shiyu.ai.agent.implementation.service;

import java.util.Map;

/**
 * 意图识别服务：按 Agent 与分类取出候选意图定义，拼提示词交大模型判定用户输入的意图，
 * 并校验返回的意图编码在候选内且置信度不低于 0.5。
 */
public interface IntentService {

    /**
     * 识别用户意图
     *
     * @param row row key（agentId，null 则使用 "default"）
     * @param column column key（意图分类）
     * @param query 用户输入文本
     * @param platform 平台名称（null 则使用默认平台）
     * @param modelName 模型名称（null 则使用默认模型）
     * @return 意图识别结果
     */
    IntentRecognitionResult recognize(
            String row, String column, String query, String platform, String modelName);

    /**
     * 识别用户意图（使用默认平台）
     *
     * @param row row key（agentId，null 则使用 "default"）
     * @param column column key（意图分类）
     * @param query 用户输入文本
     * @return 意图识别结果
     */
    IntentRecognitionResult recognize(String row, String column, String query);

    /**
     * 识别结果：success 为真时 intentCode、intentName、confidence 与 slots 有效；
     * 为假时 errorMessage 说明原因（模型无响应、意图不在候选内、置信度过低或解析失败）。
     */
    record IntentRecognitionResult(
            boolean success,
            String intentCode,
            String intentName,
            Double confidence,
            Map<String, Object> slots,
            String errorMessage) {}
}

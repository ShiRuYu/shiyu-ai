package com.shiyu.ai.agent.implementation.service.impl;

import com.shiyu.ai.agent.implementation.node.intent.IntentDefinition;
import com.shiyu.ai.agent.implementation.node.intent.IntentDefinitionFactory;
import com.shiyu.ai.agent.implementation.service.IntentService;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import com.shiyu.ai.model.contract.model.PlatformCode;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * IntentService 实现：从意图定义工厂按 Agent 与分类取候选意图，拼含槽位要求的提示词
 * 交聊天引擎判定，解析其 JSON 回复并校验编码在候选内、置信度不低于 0.5；
 * 模型无响应或异常时返回 success 为假的结果而非抛错。
 */
@Slf4j
@Service
public class IntentServiceImpl implements IntentService {

    /**
     * 聊天引擎，意图判定经它调用大模型。
     */
    private final ChatEngine chatEngine;

    /**
     * 注入聊天引擎。
     *
     * @param chatEngine 聊天引擎
     */
    public IntentServiceImpl(ChatEngine chatEngine) {
        this.chatEngine = chatEngine;
    }

    /**
     * 识别用户意图：row 为空时按 default Agent 取候选意图，platform 为空时用 SiliconFlow；
     * 候选含需槽位填充的意图时，提示词要求一并抽取槽位。回复编码不在候选内、置信度低于 0.5、
     * 模型失败或解析异常时返回 success 为假并带原因。
     *
     * @param row Agent 标识，为空时使用 default
     * @param column 意图分类，决定候选意图范围
     * @param query 用户输入文本
     * @param platform 模型平台编码，为空白时使用默认平台
     * @param modelName 模型名称，为空时由平台选默认模型
     * @return 意图编码、名称、置信度与抽取的槽位，或失败原因
     */
    @Override
    public IntentRecognitionResult recognize(
            String row, String column, String query, String platform, String modelName) {
        String effectiveRow = row != null ? row : "default";
        String effectiveColumn = column;

        List<IntentDefinition> supportedIntents =
                IntentDefinitionFactory.getByCategory(effectiveRow, effectiveColumn);
        log.info(
                "Recognizing user intent: row={}, column={}, matched {} intents",
                effectiveRow,
                effectiveColumn,
                supportedIntents != null ? supportedIntents.size() : 0);

        try {
            String prompt = buildIntentPrompt(query, supportedIntents);

            String actualPlatform =
                    platform != null && !platform.isBlank() ? platform : PlatformCode.SILICON_FLOW.code();
            ChatResponse response =
                    chatEngine.chat(
                            ChatRequest.builder()
                                    .platform(actualPlatform)
                                    .model(modelName)
                                    .messages(List.of(ChatMessage.text("user", prompt)))
                                    .build());
            if (response == null || !response.isSuccess()) {
                return new IntentRecognitionResult(
                        false,
                        null,
                        null,
                        0.0,
                        Map.of(),
                        response == null
                                ? "Unable to obtain model response"
                                : response.getErrorMessage());
            }
            return parseIntentResponse(response.getContent(), supportedIntents);

        } catch (Exception e) {
            log.error("Intent recognition failed", e);
            return new IntentRecognitionResult(
                    false,
                    null,
                    null,
                    0.0,
                    Map.of(),
                    "Intent recognition error: " + e.getMessage());
        }
    }

    /**
     * 以默认平台与默认模型识别意图，委托五参 recognize。
     *
     * @param row Agent 标识，为空时使用 default
     * @param column 意图分类，决定候选意图范围
     * @param query 用户输入文本
     * @return 意图编码、名称、置信度与抽取的槽位，或失败原因
     */
    @Override
    public IntentRecognitionResult recognize(String row, String column, String query) {
        return recognize(row, column, query, null, null);
    }

    private String buildIntentPrompt(String query, List<IntentDefinition> supportedIntents) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Please analyze the user input intent:\n\n");
        prompt.append("User input: ").append(query).append("\n\n");

        if (supportedIntents != null && !supportedIntents.isEmpty()) {
            prompt.append("Supported intents:\n");
            for (IntentDefinition intent : supportedIntents) {
                prompt.append("- Code: ")
                        .append(intent.getCode())
                        .append(", Name: ")
                        .append(intent.getName())
                        .append(", Description: ")
                        .append(intent.getDescription())
                        .append(", Examples: ")
                        .append(
                                intent.getExamples() != null
                                        ? String.join(",", intent.getExamples())
                                        : "N/A")
                        .append("\n");
            }
            prompt.append("\n");
        }

        boolean needSlots =
                supportedIntents != null
                        && supportedIntents.stream()
                                .anyMatch(IntentDefinition::getRequireSlotFilling);

        if (needSlots) {
            prompt.append("Some intents require slot extraction from user input:\n");
            for (IntentDefinition intent : supportedIntents) {
                if (intent.getRequireSlotFilling()
                        && intent.getSlots() != null
                        && !intent.getSlots().isEmpty()) {
                    prompt.append("- ")
                            .append(intent.getCode())
                            .append(" slots: ")
                            .append(intent.getSlots())
                            .append("\n");
                }
            }
            prompt.append("\n");

            prompt.append(
                    """
                    Return result as JSON only:
                    {
                      "intentCode": "WEATHER_QUERY",
                      "intentName": "Weather Query",
                      "confidence": 0.95,
                      "slots": { "city": "Beijing", "date": "tomorrow" }
                    }
                    Note: slots must be {} if selected intent does not need slots.
                    """);
        } else {
            prompt.append(
                    """
                    Return result as JSON only:
                    {
                      "intentCode": "CHITCHAT",
                      "intentName": "Chat",
                      "confidence": 0.95,
                      "slots": {}
                    }
                    """);
        }

        return prompt.toString();
    }

    @SuppressWarnings("unchecked")
    private IntentRecognitionResult parseIntentResponse(
            String response, List<IntentDefinition> supportedIntents) {
        log.debug("Intent recognition response: {}", response);

        try {
            String json = JSONUtils.extractJsonFragment(response);

            Map<String, Object> result = JSONUtils.parseMap(json);

            String intentCode = (String) result.get("intentCode");
            String intentName = (String) result.get("intentName");
            Double confidence = parseDouble(result.get("confidence"));
            Object slotsObj = result.get("slots");
            Map<String, Object> slots =
                    slotsObj instanceof Map ? (Map<String, Object>) slotsObj : new HashMap<>();

            if (supportedIntents != null && !supportedIntents.isEmpty()) {
                boolean isSupported =
                        supportedIntents.stream().anyMatch(i -> i.getCode().equals(intentCode));
                if (!isSupported) {
                    log.warn("Recognized intent {} not in supported list", intentCode);
                    return new IntentRecognitionResult(
                            false,
                            intentCode,
                            intentName,
                            confidence,
                            slots,
                            "Unsupported intent type: " + intentCode);
                }
            }

            if (confidence < 0.5) {
                log.warn("Low confidence: {}", confidence);
                return new IntentRecognitionResult(
                        false,
                        intentCode,
                        intentName,
                        confidence,
                        slots,
                        "Low confidence: " + confidence);
            }

            log.info(
                    "Intent success: code={}, name={}, confidence={}",
                    intentCode,
                    intentName,
                    confidence);

            return new IntentRecognitionResult(
                    true, intentCode, intentName, confidence, slots, null);

        } catch (Exception e) {
            log.error("Parse intent response failed", e);
            return new IntentRecognitionResult(
                    false, null, null, 0.0, Map.of(), "Parse failed: " + e.getMessage());
        }
    }

    private Double parseDouble(Object obj) {
        if (obj instanceof Number number) {
            return number.doubleValue();
        }
        if (obj instanceof String str) {
            try {
                return Double.parseDouble(str);
            } catch (NumberFormatException e) {
                return 0.0;
            }
        }
        return 0.0;
    }
}

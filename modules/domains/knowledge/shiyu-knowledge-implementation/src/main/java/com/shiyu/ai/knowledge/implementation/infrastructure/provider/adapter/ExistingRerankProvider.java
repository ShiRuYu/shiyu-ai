package com.shiyu.ai.knowledge.implementation.infrastructure.provider.adapter;

import com.shiyu.ai.knowledge.implementation.domain.port.provider.RerankProvider;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 重排提供者适配：没有专用重排模型，改用聊天模型按相关性给候选片段编号排序；
 * 模型调用失败、响应不成功或解析不出有效编号时降级为原始顺序的前 topK 条。
 */
@Slf4j
@Component
public class ExistingRerankProvider implements RerankProvider {

    /**
     * 聊天引擎：以默认平台发起排序提示词调用，解析返回的编号序列。
     */
    private final ChatEngine chatEngine;

    /**
     * 注入聊天引擎作为重排的实际执行者。
     *
     * @param chatEngine 模型域聊天引擎
     */
    public ExistingRerankProvider(ChatEngine chatEngine) {
        this.chatEngine = chatEngine;
    }

    /**
     * 返回本提供者的配置档标识。
     *
     * @return 固定为 {@code "platform"}
     */
    @Override
    public String profile() {
        return "platform";
    }

    /**
     * 调用聊天模型生成候选片段排序；模型失败或未返回有效索引时退回原始顺序。
     *
     * @param tenantId 本次重排请求所属租户
     * @param query 用于评价片段相关性的查询文本
     * @param candidates 待排序的候选片段文本列表
     * @param topK 期望保留的最高相关片段数量
     * @return 按相关性从高到低排列的候选索引
     */
    @Override
    public List<Integer> rerank(TenantId tenantId, String query, List<String> candidates, int topK) {
        if (candidates == null || candidates.size() <= 1) {
            return java.util.stream.IntStream.range(0, candidates == null ? 0 : candidates.size())
                    .boxed()
                    .toList();
        }
        int actualTopK = Math.min(Math.max(1, topK), candidates.size());
        StringBuilder prompt =
                new StringBuilder("请按与问题的相关性对候选片段排序，只返回编号：\n问题：").append(query).append("\n\n");
        for (int i = 0; i < candidates.size(); i++) {
            prompt.append('[').append(i).append("] ").append(candidates.get(i)).append('\n');
        }
        prompt.append("\n返回前 ").append(actualTopK).append(" 个编号，用逗号分隔。");
        try {
            ChatResponse response =
                    chatEngine.chat(
                            ChatRequest.builder()
                                    .platform("default")
                                    .tenantId(tenantId == null ? 0L : tenantId.value())
                                    .messages(List.of(ChatMessage.text("user", prompt.toString())))
                                    .build());
            if (response == null || !response.isSuccess() || response.getContent() == null) {
                log.warn(
                        "Rerank degraded to original order: tenantId={}, candidates={},"
                                + " topK={}, responseSuccess={}, errorCode={}, errorMessage={}",
                        tenantId,
                        candidates.size(),
                        actualTopK,
                        response != null && response.isSuccess(),
                        response == null ? null : response.getErrorCode(),
                        response == null ? null : response.getErrorMessage());
            } else {
                Set<Integer> indexes = new LinkedHashSet<>();
                int invalidTokens = 0;
                for (String value : response.getContent().split("[,\\s\\[\\]]+")) {
                    if (value.isBlank()) continue;
                    try {
                        int index = Integer.parseInt(value.trim());
                        if (index >= 0 && index < candidates.size()) {
                            indexes.add(index);
                        } else {
                            invalidTokens++;
                        }
                    } catch (NumberFormatException invalidIndex) {
                        // 模型输出混入非数字片段是预期容错，计数后随降级/部分有效日志留痕。
                        invalidTokens++;
                    }
                }
                if (invalidTokens > 0 && !indexes.isEmpty()) {
                    log.debug(
                            "Rerank response contained invalid indexes: tenantId={},"
                                    + " candidates={}, validIndexes={}, invalidTokens={}",
                            tenantId,
                            candidates.size(),
                            indexes.size(),
                            invalidTokens);
                }
                if (!indexes.isEmpty())
                    return new ArrayList<>(indexes)
                            .subList(0, Math.min(actualTopK, indexes.size()));
                log.warn(
                        "Rerank degraded to original order, no valid indexes: tenantId={},"
                                + " candidates={}, topK={}, invalidTokens={}",
                        tenantId,
                        candidates.size(),
                        actualTopK,
                        invalidTokens);
            }
        } catch (Exception exception) {
            log.warn(
                    "Rerank degraded to original order: tenantId={}, candidates={}, topK={}",
                    tenantId,
                    candidates.size(),
                    actualTopK,
                    exception);
        }
        return java.util.stream.IntStream.range(0, actualTopK).boxed().toList();
    }
}

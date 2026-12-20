package com.shiyu.ai.model.contract.api;

import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import reactor.core.publisher.Flux;

/**
 * 对话生成入口契约：调用方只传统一的 {@link ChatRequest}，由实现按平台/路由选择具体模型供应商。
 */
public interface ChatEngine {
    /**
     * 同步生成一轮回复，阻塞等待供应商返回完整结果。
     *
     * @param request 平台、模型、消息列表及采样参数
     * @return 完整回复，含内容、用量与结束原因；失败时 success 为 false 并带 errorMessage
     */
    ChatResponse chat(ChatRequest request);

    /**
     * 流式生成回复，逐块产出增量内容/工具调用事件。
     *
     * @param request 平台、模型、消息列表及采样参数
     * @return 增量响应流，订阅取消即中断上游生成
     */
    Flux<ChatResponse> stream(ChatRequest request);
}

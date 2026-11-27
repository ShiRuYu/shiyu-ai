package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.contract.model.ChatMessage;

import java.util.List;

/**
 * 生成启动前的输入准备：加载输入消息与会话、校验输入是当前活跃叶节点、组装提示词并估算 token。
 *
 * <p>只做准备工作，不触碰运行状态、配额与持久化终态。
 */
final class GenerationInputPreparer {
    private final ConversationRepository conversations;
    private final ConversationPromptService promptService;

    GenerationInputPreparer(
            ConversationRepository conversations, ConversationPromptService promptService) {
        this.conversations = conversations;
        this.promptService = promptService;
    }

    /** 准备一次生成所需的输入。输入缺失、会话缺失或输入不是活跃叶节点时抛错，行为与拆分前一致。 */
    PreparedGeneration prepare(GenerationRun created, TenantId tenantId, long ownerUserId) {
        final ConversationMessage input;
        final Conversation conversation;
        final List<ChatMessage> messages;
        final int estimatedPromptTokens;
        try {
            input =
                    conversations
                            .findMessage(created.inputMessageId(), tenantId, ownerUserId)
                            .orElseThrow(
                                    () -> new IllegalArgumentException("input message not found"));
            conversation =
                    conversations
                            .findConversation(input.conversationId(), tenantId, ownerUserId)
                            .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
            if (conversation.activeLeafMessageId() != null
                    && !conversation.activeLeafMessageId().equals(input.id())) {
                throw new IllegalStateException(
                        "generation input is not the active conversation leaf");
            }
            ConversationPromptService.PromptAssembly assembly =
                    promptService.assemble(
                            conversation,
                            conversations
                                    .listMessages(conversation.id(), tenantId, ownerUserId, 1000)
                                    .reversed(),
                            tenantId,
                            ownerUserId);
            messages = assembly.modelMessages();
            estimatedPromptTokens = estimatePromptTokens(messages);
        } catch (GenerationAdmissionException denied) {
            throw denied;
        }
        return new PreparedGeneration(input, conversation, messages, estimatedPromptTokens);
    }

    /**
     * 按消息内容估算提示词 token 数。逐消息逐内容片段累加，单条超限时截断为 {@link Integer#MAX_VALUE}。
     */
    private static int estimatePromptTokens(List<ChatMessage> messages) {
        return messages.stream()
                .mapToInt(
                        message ->
                                message.content().stream()
                                                        .mapToLong(
                                                                part ->
                                                                        PromptSafety.estimateTokens(
                                                                                part.text()))
                                                        .sum()
                                                > Integer.MAX_VALUE
                                        ? Integer.MAX_VALUE
                                        : (int)
                                                message.content().stream()
                                                        .mapToLong(
                                                                part ->
                                                                        PromptSafety.estimateTokens(
                                                                                part.text()))
                                                        .sum())
                .sum();
    }

    /** 一次生成启动的输入准备结果。 */
    record PreparedGeneration(
            ConversationMessage input,
            Conversation conversation,
            List<ChatMessage> messages,
            int estimatedPromptTokens) {}
}

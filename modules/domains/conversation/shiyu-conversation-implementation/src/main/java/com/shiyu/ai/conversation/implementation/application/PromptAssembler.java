package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 从会话消息树中截取发给模型的历史窗口：按条数取尾部，或沿活跃叶的父链取当前分支路径。
 */
public final class PromptAssembler {
    private PromptAssembler() {}

    /**
     * 截取最近的消息窗口：超过上限时只保留尾部，上限钳制在 1 到 1000 之间。
     *
     * @param messages 按时间顺序排列的候选消息，可为空
     * @param maxMessages 窗口条数上限
     * @return 不可变的消息窗口；入参为空时返回空列表
     */
    public static List<ConversationMessage> assemble(
            List<ConversationMessage> messages, int maxMessages) {
        if (messages == null || messages.isEmpty()) return List.of();
        int limit = Math.max(1, Math.min(maxMessages, 1000));
        return messages.size() <= limit
                ? List.copyOf(messages)
                : List.copyOf(messages.subList(messages.size() - limit, messages.size()));
    }

    /**
     * 沿活跃叶的父链回溯出当前分支路径（根到叶），再按窗口上限截尾；活跃叶为空或不在
     * 消息集合中时回退为对全量消息取尾部窗口。回溯步数有上限，防止父链成环死循环。
     *
     * @param messages 会话全部消息（含其他分支），可为空
     * @param activeLeafMessageId 当前活跃叶消息标识，可为空
     * @param maxMessages 窗口条数上限，钳制规则同 {@link #assemble}
     * @return 不可变的活跃路径消息窗口；入参为空时返回空列表
     */
    public static List<ConversationMessage> activePath(
            List<ConversationMessage> messages, String activeLeafMessageId, int maxMessages) {
        if (messages == null || messages.isEmpty()) return List.of();
        if (activeLeafMessageId == null || activeLeafMessageId.isBlank()) {
            return assemble(messages, maxMessages);
        }
        Map<String, ConversationMessage> byId = new HashMap<>();
        for (ConversationMessage message : messages) byId.put(message.id(), message);
        List<ConversationMessage> reverse = new ArrayList<>();
        String cursor = activeLeafMessageId;
        int guard = Math.min(messages.size() + 1, 10_001);
        while (cursor != null && guard-- > 0) {
            ConversationMessage message = byId.get(cursor);
            if (message == null) break;
            reverse.add(message);
            cursor = message.parentMessageId();
        }
        if (reverse.isEmpty()) return assemble(messages, maxMessages);
        java.util.Collections.reverse(reverse);
        return assemble(reverse, maxMessages);
    }
}

package com.shiyu.ai.conversation.implementation.domain.chat.codec;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 会话消息的导入导出编解码：JSONL（一行一条消息 JSON）与 Markdown（{@code ## 角色}
 * 分段）两种文本格式互转。
 */
public final class ConversationExchangeCodec {
    private ConversationExchangeCodec() {}

    /**
     * 把消息逐条序列化为 JSON 并以换行连接成 JSONL 文本。
     *
     * @param messages 待导出的消息，按导出顺序排列
     * @return JSONL 文本；无消息时为空串
     */
    public static String toJsonl(List<ConversationMessage> messages) {
        return messages.stream().map(JSONUtils::toJsonString).collect(Collectors.joining("\n"));
    }

    /**
     * 把消息导出为 Markdown：每条以 {@code ## 角色名} 为标题，正文取纯文本内容。
     *
     * @param messages 待导出的消息，按导出顺序排列
     * @return Markdown 文本；无消息时为空串
     */
    public static String toMarkdown(List<ConversationMessage> messages) {
        return messages.stream()
                .map(
                        message ->
                                "## "
                                        + message.role().name()
                                        + "\n\n"
                                        + message.textContent()
                                        + "\n")
                .collect(Collectors.joining("\n"));
    }

    /**
     * 解析 JSONL 导入文本：逐行取 role（缺省 USER、统一转大写）与 textContent，
     * textContent 为空时拼接 contentParts 中的文本片段；空行跳过。
     *
     * @param jsonl JSONL 文本，可为空
     * @return 解析出的导入消息（不可变）；入参为空时返回空列表
     */
    @SuppressWarnings("unchecked")
    public static List<ImportedMessage> fromJsonl(String jsonl) {
        if (jsonl == null || jsonl.isBlank()) return List.of();
        List<ImportedMessage> result = new ArrayList<>();
        for (String line : jsonl.split("\\R")) {
            if (line.isBlank()) continue;
            Map<String, Object> value = JSONUtils.parseObject(line, Map.class);
            String role = String.valueOf(value.getOrDefault("role", "USER"));
            String text = String.valueOf(value.getOrDefault("textContent", ""));
            if (text.isBlank() && value.get("contentParts") instanceof List<?> parts) {
                text =
                        parts.stream()
                                .filter(Map.class::isInstance)
                                .map(Map.class::cast)
                                .filter(part -> "text".equals(String.valueOf(part.get("type"))))
                                .map(part -> String.valueOf(part.getOrDefault("text", "")))
                                .collect(Collectors.joining());
            }
            result.add(new ImportedMessage(role.toUpperCase(Locale.ROOT), text));
        }
        return List.copyOf(result);
    }

    /**
     * 解析 Markdown 导入文本：{@code ## 角色} 行开启新消息（角色转大写），其余行累积为
     * 正文并去首尾空白；首个标题前的正文归为 USER。
     *
     * @param markdown Markdown 文本，可为空
     * @return 解析出的导入消息（不可变）；入参为空时返回空列表
     */
    public static List<ImportedMessage> fromMarkdown(String markdown) {
        if (markdown == null || markdown.isBlank()) return List.of();
        List<ImportedMessage> result = new ArrayList<>();
        String role = "USER";
        StringBuilder text = new StringBuilder();
        for (String line : markdown.split("\\R")) {
            if (line.startsWith("## ")) {
                if (!text.isEmpty()) result.add(new ImportedMessage(role, text.toString().trim()));
                role = line.substring(3).trim().toUpperCase(Locale.ROOT);
                text.setLength(0);
            } else text.append(line).append('\n');
        }
        if (!text.isEmpty()) result.add(new ImportedMessage(role, text.toString().trim()));
        return List.copyOf(result);
    }

    /** 一条待导入消息：大写角色名与纯文本正文，落库时再映射为消息角色。 */
    public record ImportedMessage(String role, String content) {}
}

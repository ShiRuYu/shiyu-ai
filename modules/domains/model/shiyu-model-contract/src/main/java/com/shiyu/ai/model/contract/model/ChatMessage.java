package com.shiyu.ai.model.contract.model;

import java.util.List;

/**
 * 一轮对话消息：role 不能为空，content 在构造时复制为不可变列表（null 视为空）。
 */
public record ChatMessage(String role, List<ContentPart> content) {
    public ChatMessage {
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("message role is required");
        }
        content = content == null ? List.of() : List.copyOf(content);
    }

    /**
     * 消息中的一个内容片段，可承载文本、媒体引用或工具调用信息，未用到的字段为 null。
     */
    public record ContentPart(
            String type,
            String text,
            String uri,
            String mimeType,
            String toolCallId,
            String toolName,
            String toolArguments,
            Integer index) {
        /**
         * 创建仅含类型、文本与媒体引用的内容片段，工具调用字段留空。
         *
         * @param type 片段类型，如 text
         * @param text 文本内容，媒体片段可为 null
         * @param uri 媒体资源地址，文本片段为 null
         * @param mimeType 媒体 MIME 类型，文本片段为 null
         */
        public ContentPart(String type, String text, String uri, String mimeType) {
            this(type, text, uri, mimeType, null, null, null, null);
        }
    }

    /**
     * 快捷创建单条纯文本消息。
     *
     * @param role 消息角色，如 system/user/assistant
     * @param text 文本内容，null 按空串处理
     * @return 只含一个 text 片段的消息
     */
    public static ChatMessage text(String role, String text) {
        return new ChatMessage(
                role, List.of(new ContentPart("text", text == null ? "" : text, null, null)));
    }
}

package com.shiyu.ai.conversation.implementation.domain.model;

import java.util.Map;

/**
 * 消息内容片段：一条消息由多个片段组成（文本、图片等），
 * type 决定其余字段哪些有意义，textContent 只拼接 text 片段。
 *
 * @param type 片段类型（如 text、image），非空
 * @param text 文本内容，非文本片段为 null
 * @param mediaUri 媒体地址，文本片段为 null
 * @param mimeType 媒体 MIME 类型，文本片段为 null
 * @param metadata 扩展元数据，为 null 时归一为空 Map
 */
public record ContentPart(
        String type, String text, String mediaUri, String mimeType, Map<String, Object> metadata) {
    public ContentPart {
        if (type == null || type.isBlank())
            throw new IllegalArgumentException("content part type is required");
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public static ContentPart text(String value) {
        return new ContentPart("text", value == null ? "" : value, null, null, Map.of());
    }
}

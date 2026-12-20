package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.util.Map;

/**
 * 用户人设：用户在对话中扮演的身份设定，组装提示词时注入，
 * 与角色卡相对——角色卡定义 AI 扮演谁，Persona 定义用户是谁。
 *
 * @param id 人设标识
 * @param ownerUserId 属主用户
 * @param name 人设名称
 * @param identity 身份描述
 * @param tone 语气/说话风格，可为 null
 * @param visibility 可见性标识
 * @param attributes 扩展属性，为 null 时归一为空 Map
 */
public record Persona(
        String id,
        long ownerUserId,
        String name,
        String identity,
        String tone,
        String visibility,
        Map<String, Object> attributes) {
    public Persona {
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }
}

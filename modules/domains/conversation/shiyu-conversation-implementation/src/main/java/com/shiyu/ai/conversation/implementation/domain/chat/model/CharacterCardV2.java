package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.util.List;
import java.util.Map;

/**
 * 角色卡内容（chara_card_v2 规格）：角色的人设、场景与开场白，
 * 组装提示词时注入系统提示与示例对话。
 *
 * @param spec 规格标识，为 null 时归一为 "chara_card_v2"
 * @param name 角色名
 * @param description 角色描述/人设
 * @param scenario 场景设定，可为 null
 * @param firstMessage 开场白，可为 null
 * @param exampleDialogues 示例对话列表，为 null 时归一为空列表
 * @param systemPrompt 角色专属系统提示，可为 null
 * @param extensions 扩展字段，为 null 时归一为空 Map
 * @param version 卡版本，非正时归一为 2
 */
public record CharacterCardV2(
        String spec,
        String name,
        String description,
        String scenario,
        String firstMessage,
        List<String> exampleDialogues,
        String systemPrompt,
        Map<String, Object> extensions,
        int version) {
    public CharacterCardV2 {
        spec = spec == null ? "chara_card_v2" : spec;
        version = version <= 0 ? 2 : version;
        exampleDialogues = exampleDialogues == null ? List.of() : List.copyOf(exampleDialogues);
        extensions = extensions == null ? Map.of() : Map.copyOf(extensions);
    }
}

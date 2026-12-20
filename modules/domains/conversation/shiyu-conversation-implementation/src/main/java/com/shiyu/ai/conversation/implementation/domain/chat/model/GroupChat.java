package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.util.List;

/**
 * 群聊定义：参与者名单与发言调度策略，生成时按策略决定下一位发言者，
 * maxTurns 与 tokenBudget 双上限防群聊无限自转烧配额。
 *
 * @param id 群聊标识
 * @param name 群聊名称
 * @param participants 参与者列表，为 null 时归一为空列表，上限 32 人，id 必须唯一非空
 * @param speakerPolicy 发言策略，为 null 时归一为 MANUAL（手动指定）
 * @param maxTurns 最大轮次，1~100
 * @param tokenBudget token 预算上限，1~100000
 */
public record GroupChat(
        String id,
        String name,
        List<Participant> participants,
        SpeakerPolicy speakerPolicy,
        int maxTurns,
        int tokenBudget) {
    public GroupChat {
        participants = participants == null ? List.of() : List.copyOf(participants);
        if (participants.size() > 32)
            throw new IllegalArgumentException("group cannot have more than 32 participants");
        if (participants.stream().anyMatch(p -> p == null || p.id() == null || p.id().isBlank()))
            throw new IllegalArgumentException("participant id is required");
        if (participants.stream().map(Participant::id).distinct().count() != participants.size())
            throw new IllegalArgumentException("participant ids must be unique");
        if (speakerPolicy == null) speakerPolicy = SpeakerPolicy.MANUAL;
        if (maxTurns < 1 || maxTurns > 100)
            throw new IllegalArgumentException("maxTurns must be between 1 and 100");
        if (tokenBudget < 1 || tokenBudget > 100_000)
            throw new IllegalArgumentException("tokenBudget must be between 1 and 100000");
    }

    /**
     * 群聊参与者：id 在群内唯一，characterId 关联其扮演的角色卡。
     *
     * @param id 参与者标识，群内唯一且非空
     * @param displayName 群内展示名
     * @param characterId 关联角色卡标识，可为 null
     */
    public record Participant(String id, String displayName, String characterId) {}
}

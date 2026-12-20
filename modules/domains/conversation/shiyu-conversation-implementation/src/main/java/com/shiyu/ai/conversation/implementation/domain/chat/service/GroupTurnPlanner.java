package com.shiyu.ai.conversation.implementation.domain.chat.service;

import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChat;

import com.shiyu.ai.conversation.implementation.domain.chat.model.SpeakerPolicy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 群聊轮次规划：按发言策略（手动指定/轮流/最少发言优先）选出下一位发言者，并以
 * 最大轮次与 token 预算判定是否耗尽。
 */
public final class GroupTurnPlanner {
    private GroupTurnPlanner() {}

    /**
     * 决定下一位发言者：已完成轮次达上限、token 预算耗尽（或入参为负）、群无参与者时
     * 返回耗尽决定；否则按策略选人——MANUAL 用指定者、ROUND_ROBIN 按已完成轮次轮转、
     * MODEL_ROUTED 取发言次数最少者（并列取参与者顺序靠前者）。
     *
     * @param group 群聊配置（参与者、策略、轮次与预算上限），不可为空
     * @param completedSpeakerIds 本轮已发言者标识序列，可为空表示尚未发言
     * @param requestedSpeakerId MANUAL 策略下指定的发言者标识，其他策略忽略
     * @param consumedTokens 本轮已消耗的 token 数
     * @return 选中参与者及剩余轮次/token，或带原因的耗尽决定
     * @throws IllegalArgumentException 群为空，或选出的发言者不是群参与者时抛出
     */
    public static TurnDecision next(
            GroupChat group,
            List<String> completedSpeakerIds,
            String requestedSpeakerId,
            int consumedTokens) {
        if (group == null) throw new IllegalArgumentException("group is required");
        List<String> completed =
                completedSpeakerIds == null ? List.of() : List.copyOf(completedSpeakerIds);
        if (completed.size() >= group.maxTurns()) return TurnDecision.exhausted("maxTurns reached");
        if (consumedTokens < 0 || consumedTokens >= group.tokenBudget())
            return TurnDecision.exhausted("token budget reached");
        if (group.participants().isEmpty())
            return TurnDecision.exhausted("group has no participants");

        String selected =
                switch (group.speakerPolicy()) {
                    case MANUAL -> requestedSpeakerId;
                    case ROUND_ROBIN ->
                            group.participants()
                                    .get(completed.size() % group.participants().size())
                                    .id();
                    case MODEL_ROUTED -> leastUsed(group, completed);
                };
        if (selected == null
                || group.participants().stream().noneMatch(p -> selected.equals(p.id()))) {
            throw new IllegalArgumentException("speaker must be a group participant");
        }
        GroupChat.Participant participant =
                group.participants().stream()
                        .filter(p -> selected.equals(p.id()))
                        .findFirst()
                        .orElseThrow();
        return TurnDecision.selected(
                participant,
                group.maxTurns() - completed.size(),
                group.tokenBudget() - consumedTokens);
    }

    private static String leastUsed(GroupChat group, List<String> completed) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        group.participants().forEach(p -> counts.put(p.id(), 0));
        completed.forEach(id -> counts.computeIfPresent(id, (ignored, count) -> count + 1));
        return counts.entrySet().stream().min(Map.Entry.comparingByValue()).orElseThrow().getKey();
    }

    /**
     * 轮次规划结果：耗尽时 exhausted 为真、reason 说明原因且无参与者；选中时携带
     * 参与者与剩余轮次/token。
     */
    public record TurnDecision(
            boolean exhausted,
            String reason,
            GroupChat.Participant participant,
            int remainingTurns,
            int remainingTokens) {
        static TurnDecision exhausted(String reason) {
            return new TurnDecision(true, reason, null, 0, 0);
        }

        static TurnDecision selected(
                GroupChat.Participant participant, int remainingTurns, int remainingTokens) {
            return new TurnDecision(false, null, participant, remainingTurns, remainingTokens);
        }
    }
}

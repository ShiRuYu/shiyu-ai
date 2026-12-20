package com.shiyu.ai.conversation.implementation.domain.chat;

import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChat;

import com.shiyu.ai.conversation.implementation.domain.chat.model.SpeakerPolicy;

import com.shiyu.ai.conversation.implementation.domain.chat.service.GroupTurnPlanner;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.conversation.contract.api.*;
import com.shiyu.ai.conversation.contract.model.*;
import com.shiyu.ai.conversation.implementation.application.*;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.*;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证群聊轮次规划：轮询与最大轮次有界、手动模式要求参与者、模型路由均衡轮次、非法群组被拒与预算耗尽。
 */
class GroupTurnPlannerTest {
    private static final List<GroupChat.Participant> PARTICIPANTS =
            List.of(
                    new GroupChat.Participant("a", "A", "character-a"),
                    new GroupChat.Participant("b", "B", "character-b"));

    @Test
    void roundRobinAndMaxTurnsAreBounded() {
        GroupChat group =
                new GroupChat("g", "test", PARTICIPANTS, SpeakerPolicy.ROUND_ROBIN, 2, 100);
        assertEquals("a", GroupTurnPlanner.next(group, List.of(), null, 0).participant().id());
        assertEquals("b", GroupTurnPlanner.next(group, List.of("a"), null, 20).participant().id());
        assertTrue(GroupTurnPlanner.next(group, List.of("a", "b"), null, 20).exhausted());
    }

    @Test
    void manualRequiresParticipantAndModelRoutedBalancesTurns() {
        GroupChat manual = new GroupChat("g", "test", PARTICIPANTS, SpeakerPolicy.MANUAL, 4, 100);
        assertThrows(
                IllegalArgumentException.class,
                () -> GroupTurnPlanner.next(manual, List.of(), "unknown", 0));
        GroupChat routed =
                new GroupChat("g", "test", PARTICIPANTS, SpeakerPolicy.MODEL_ROUTED, 4, 100);
        assertEquals("b", GroupTurnPlanner.next(routed, List.of("a"), null, 0).participant().id());
    }

    @Test
    void rejectsInvalidGroupsAndExhaustsBudget() {
        assertThrows(
                IllegalArgumentException.class,
                () -> GroupTurnPlanner.next(null, List.of(), null, 0));
        GroupChat defaults = new GroupChat("g", "defaults", null, null, 2, 100);
        assertTrue(defaults.participants().isEmpty());
        GroupChat empty = new GroupChat("g", "empty", List.of(), null, 2, 100);
        assertTrue(GroupTurnPlanner.next(empty, null, null, 0).exhausted());
        GroupChat group =
                new GroupChat("g", "test", PARTICIPANTS, SpeakerPolicy.ROUND_ROBIN, 2, 100);
        assertTrue(GroupTurnPlanner.next(group, List.of(), null, -1).exhausted());
        assertTrue(GroupTurnPlanner.next(group, List.of(), null, 100).exhausted());
        GroupChat manual = new GroupChat("g", "test", PARTICIPANTS, SpeakerPolicy.MANUAL, 2, 100);
        assertThrows(
                IllegalArgumentException.class,
                () -> GroupTurnPlanner.next(manual, List.of(), null, 0));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new GroupChat(
                                "g",
                                "bad",
                                List.of(new GroupChat.Participant("", "", "")),
                                null,
                                2,
                                100));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new GroupChat(
                                "g",
                                "bad",
                                List.of(PARTICIPANTS.get(0), PARTICIPANTS.get(0)),
                                null,
                                2,
                                100));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new GroupChat(
                                "g",
                                "bad",
                                java.util.Collections.nCopies(33, PARTICIPANTS.get(0)),
                                null,
                                2,
                                100));
        assertThrows(
                NullPointerException.class,
                () ->
                        new GroupChat(
                                "g",
                                "bad",
                                java.util.Arrays.asList((GroupChat.Participant) null),
                                null,
                                2,
                                100));
        assertThrows(
                IllegalArgumentException.class,
                () -> new GroupChat("g", "bad", PARTICIPANTS, null, 0, 100));
        assertThrows(
                IllegalArgumentException.class,
                () -> new GroupChat("g", "bad", PARTICIPANTS, null, 2, 100_001));
    }
}

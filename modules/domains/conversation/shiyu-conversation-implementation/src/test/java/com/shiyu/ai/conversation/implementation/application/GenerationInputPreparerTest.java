package com.shiyu.ai.conversation.implementation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.ContentPart;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;
import com.shiyu.ai.conversation.implementation.domain.model.MessageStatus;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 验证生成启动的输入准备（从 GenerationRunner 拆出的接缝测试）。
 */
class GenerationInputPreparerTest {
    @Test
    void missingInputMessageThrows() {
        ConversationRepository conversations = mock(ConversationRepository.class);
        when(conversations.findMessage("m1", new TenantId(1), 2)).thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new GenerationInputPreparer(conversations, new ConversationPromptService(null))
                                .prepare(generation("g1"), new TenantId(1), 2));
    }

    @Test
    void missingConversationThrows() {
        ConversationRepository conversations = mock(ConversationRepository.class);
        when(conversations.findMessage("m1", new TenantId(1), 2))
                .thenReturn(Optional.of(message()));
        when(conversations.findConversation("c1", new TenantId(1), 2))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new GenerationInputPreparer(conversations, new ConversationPromptService(null))
                                .prepare(generation("g1"), new TenantId(1), 2));
    }

    @Test
    void inputNotActiveLeafThrows() {
        ConversationRepository conversations = mock(ConversationRepository.class);
        Conversation conversation = conversation();
        Conversation stale =
                new Conversation(
                        conversation.id(),
                        conversation.tenantId(),
                        conversation.ownerUserId(),
                        conversation.sceneType(),
                        conversation.title(),
                        conversation.status(),
                        conversation.parentConversationId(),
                        conversation.branchFromMessageId(),
                        "m-other",
                        conversation.rollingSummary(),
                        conversation.platform(),
                        conversation.model(),
                        conversation.version(),
                        conversation.createdAt(),
                        conversation.updatedAt());
        when(conversations.findMessage("m1", new TenantId(1), 2))
                .thenReturn(Optional.of(message()));
        when(conversations.findConversation("c1", new TenantId(1), 2))
                .thenReturn(Optional.of(stale));

        assertThrows(
                IllegalStateException.class,
                () ->
                        new GenerationInputPreparer(conversations, new ConversationPromptService(null))
                                .prepare(generation("g1"), new TenantId(1), 2));
    }

    @Test
    void preparesMessagesAndEstimatesPromptTokens() {
        ConversationRepository conversations = mock(ConversationRepository.class);
        when(conversations.findMessage("m1", new TenantId(1), 2))
                .thenReturn(Optional.of(message()));
        when(conversations.findConversation("c1", new TenantId(1), 2))
                .thenReturn(Optional.of(conversation()));
        when(conversations.listMessages("c1", new TenantId(1), 2, 1000))
                .thenReturn(List.of(message()));

        GenerationInputPreparer.PreparedGeneration prepared =
                new GenerationInputPreparer(conversations, new ConversationPromptService(null))
                        .prepare(generation("g1"), new TenantId(1), 2);

        assertEquals("m1", prepared.input().id());
        assertEquals("c1", prepared.conversation().id());
        assertTrue(prepared.messages().size() >= 1);
        assertTrue(prepared.estimatedPromptTokens() > 0);
    }

    private static GenerationRun generation(String id) {
        Instant now = Instant.now();
        return new GenerationRun(
                id,
                "c1",
                "m1",
                null,
                null,
                "OPENAI",
                "gpt",
                GenerationStatus.CREATED,
                0,
                0,
                0,
                null,
                -1,
                false,
                0,
                now,
                now);
    }

    private static Conversation conversation() {
        Instant now = Instant.now();
        return new Conversation(
                "c1",
                1,
                2,
                "chat",
                "Chat",
                ConversationStatus.ACTIVE,
                null,
                null,
                "m1",
                null,
                "OPENAI",
                "gpt",
                0,
                now,
                now);
    }

    private static ConversationMessage message() {
        Instant now = Instant.now();
        return new ConversationMessage(
                "m1",
                "c1",
                null,
                null,
                MessageRole.USER,
                List.of(ContentPart.text("hello")),
                Map.of(),
                MessageStatus.COMPLETED,
                0,
                null,
                now,
                now);
    }
}

package com.shiyu.ai.conversation.implementation.web.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.conversation.contract.api.*;
import com.shiyu.ai.conversation.contract.model.*;
import com.shiyu.ai.conversation.implementation.application.*;
import com.shiyu.ai.conversation.implementation.application.ConversationService;
import com.shiyu.ai.conversation.implementation.application.GenerationRunner;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.*;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 验证消息控制器：编辑消息幂等回放、重试用户消息启动生成、准入未完成回放被拒、非法编辑与非用户重试被拒、幂等竞态与叶子移动冲突映射。
 */
class MessageControllerTest {
    private final ConversationService service = mock(ConversationService.class);
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final GenerationRepository generations = mock(GenerationRepository.class);
    private final GenerationRunner runner = mock(GenerationRunner.class);
    private final IdempotencyRepository idempotency = mock(IdempotencyRepository.class);
    private final MessageController controller =
            new MessageController(service, conversations, generations, runner, idempotency);
    private final Instant now = Instant.now();
    private final Conversation conversation =
            new Conversation(
                    "c1",
                    7,
                    8,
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
    private final ConversationMessage input =
            new ConversationMessage(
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
    private final ConversationMessage edited =
            new ConversationMessage(
                    "m2",
                    "c1",
                    null,
                    "m1",
                    MessageRole.USER,
                    List.of(ContentPart.text("updated")),
                    Map.of(),
                    MessageStatus.COMPLETED,
                    1,
                    null,
                    now,
                    now);

    @BeforeEach
    void installActor() {
        UserContext actor = new UserContext();
        actor.setUserId(8L);
        actor.setCurrentTenantId(7L);
        actor.setHomeTenantId(7L);
        UserContextHolder.setContext(actor);
    }

    @AfterEach
    void clearActor() {
        UserContextHolder.clearContext();
    }

    @Test
    void editsMessageAndSupportsIdempotentReplay() {
        when(conversations.findMessage("m1", new TenantId(7), 8)).thenReturn(Optional.of(input));
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(Optional.of(conversation));
        when(service.appendMessage(
                        eq(conversation),
                        isNull(),
                        eq(MessageRole.USER),
                        eq("updated"),
                        isNull(),
                        isNull(),
                        eq("m1")))
                .thenReturn(edited);
        MessageController.EditRequest request = new MessageController.EditRequest();
        request.setContent("updated");

        assertEquals(edited, controller.edit("m1", null, request).getData());
        when(idempotency.find(new TenantId(7), 8, "message.edit:m1", "key"))
                .thenReturn(Optional.of("m2"));
        when(idempotency.findFingerprint(new TenantId(7), 8, "message.edit:m1", "key"))
                .thenReturn(Optional.of(IdempotencyRepository.fingerprint("updated")));
        when(conversations.findMessage("m2", new TenantId(7), 8)).thenReturn(Optional.of(edited));
        assertEquals(edited, controller.edit("m1", "key", request).getData());
        request.setContent("different request");
        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.edit("m1", "key", request));
        request.setContent("updated");
    }

    @Test
    void retriesUserMessageAndStartsGeneration() {
        GenerationRun run =
                new GenerationRun(
                        "g1",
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
        when(conversations.findMessage("m1", new TenantId(7), 8)).thenReturn(Optional.of(input));
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(Optional.of(conversation));
        when(service.createGenerationIdempotent(
                        eq(conversation),
                        eq(input),
                        isNull(),
                        isNull(),
                        eq("message.generation:m1"),
                        eq("key"),
                        eq(IdempotencyRepository.fingerprint(null, null)),
                        anyString(),
                        eq(false)))
                .thenReturn(run);
        MessageController.RetryRequest request = new MessageController.RetryRequest();

        assertEquals(run, controller.retry("m1", "key", request).getData());
        verify(service)
                .createGenerationIdempotent(
                        eq(conversation),
                        eq(input),
                        isNull(),
                        isNull(),
                        eq("message.generation:m1"),
                        eq("key"),
                        eq(IdempotencyRepository.fingerprint(null, null)),
                        anyString(),
                        eq(false));
        verify(runner).start(run, new TenantId(7), 8);
    }

    @Test
    void rejectsIdempotentReplayWhileGenerationAdmissionIsPending() {
        GenerationRun pending =
                new GenerationRun(
                        "g-pending",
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
        when(idempotency.find(new TenantId(7), 8, "message.generation:m1", "pending"))
                .thenReturn(Optional.of(pending.id()));
        when(idempotency.findFingerprint(new TenantId(7), 8, "message.generation:m1", "pending"))
                .thenReturn(Optional.of(IdempotencyRepository.fingerprint(null, null)));
        when(generations.find(pending.id(), new TenantId(7), 8)).thenReturn(Optional.of(pending));

        org.springframework.web.server.ResponseStatusException failure =
                assertThrows(
                        org.springframework.web.server.ResponseStatusException.class,
                        () -> controller.retry("m1", "pending", null));

        assertEquals(org.springframework.http.HttpStatus.CONFLICT, failure.getStatusCode());
        verify(runner, never()).start(any(), any(), anyLong());
    }

    @Test
    void rejectsInvalidEditAndNonUserRetry() {
        when(conversations.findMessage("m1", new TenantId(7), 8)).thenReturn(Optional.of(input));
        MessageController.EditRequest blank = new MessageController.EditRequest();
        blank.setContent(" ");
        assertThrows(RuntimeException.class, () -> controller.edit("m1", null, blank));

        ConversationMessage assistant =
                new ConversationMessage(
                        "a1",
                        "c1",
                        "m1",
                        null,
                        MessageRole.ASSISTANT,
                        List.of(ContentPart.text("answer")),
                        Map.of(),
                        MessageStatus.COMPLETED,
                        1,
                        null,
                        now,
                        now);
        when(conversations.findMessage("a1", new TenantId(7), 8))
                .thenReturn(Optional.of(assistant));
        assertThrows(RuntimeException.class, () -> controller.retry("a1", null, null));
    }

    @Test
    void handlesIdempotencyRaceAndMovesRetryLeafWithConflictMapping() {
        when(conversations.findMessage("m1", new TenantId(7), 8)).thenReturn(Optional.of(input));
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(Optional.of(conversation));
        when(service.appendMessageIdempotent(
                        any(),
                        isNull(),
                        eq(MessageRole.USER),
                        eq("updated"),
                        eq("m1"),
                        same(idempotency),
                        eq("message.edit:m1"),
                        eq("key"),
                        eq(IdempotencyRepository.fingerprint("updated")),
                        anyString()))
                .thenThrow(new IllegalStateException("idempotency key is already in use"));
        when(idempotency.find(new TenantId(7), 8, "message.edit:m1", "key"))
                .thenReturn(Optional.empty());
        MessageController.EditRequest edit = new MessageController.EditRequest();
        edit.setContent("updated");
        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.edit("m1", "key", edit));

        Conversation branched =
                new Conversation(
                        "c1",
                        7,
                        8,
                        "chat",
                        "Chat",
                        ConversationStatus.ACTIVE,
                        null,
                        null,
                        "old-leaf",
                        null,
                        "OPENAI",
                        "gpt",
                        2,
                        now,
                        now);
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(Optional.of(branched));
        GenerationRun run =
                new GenerationRun(
                        "g2",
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
        when(conversations.updateConversation(any(Conversation.class), eq(2L))).thenReturn(1);
        when(service.createGeneration(any(), eq(input), isNull(), isNull())).thenReturn(run);
        assertEquals(run, controller.retry("m1", null, null).getData());
        verify(conversations)
                .updateConversation(argThat(c -> "m1".equals(c.activeLeafMessageId())), eq(2L));

        when(conversations.updateConversation(any(Conversation.class), eq(2L))).thenReturn(0);
        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.retry("m1", null, null));
    }
}

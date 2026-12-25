package com.shiyu.ai.conversation.implementation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationStatus;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.IdempotencyRepository;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

/** 验证消息发送编排下沉到应用层后，幂等回放与准入回滚语义可脱离 Web 层单测。 */
class ConversationMessageServiceTest {
    private final ConversationService conversations = mock(ConversationService.class);
    private final ConversationRepository conversationRepository =
            mock(ConversationRepository.class);
    private final GenerationRunner generationRunner = mock(GenerationRunner.class);
    private final IdempotencyRepository idempotency = mock(IdempotencyRepository.class);
    private final GenerationRepository generationRepository = mock(GenerationRepository.class);
    private final ConversationMessageService service =
            new ConversationMessageService(
                    conversations,
                    conversationRepository,
                    generationRunner,
                    idempotency,
                    generationRepository);
    private final TenantId tenant = new TenantId(7);
    private final Instant now = Instant.now();
    private final Conversation conversation =
            new Conversation(
                    "c1", 7, 8, "chat", "Chat", ConversationStatus.ACTIVE,
                    null, null, "m1", null, "OPENAI", "gpt", 0, now, now);

    private GenerationRun run(GenerationStatus status) {
        return new GenerationRun(
                "g1", "c1", "m2", null, null, "OPENAI", "gpt", status,
                0, 0, 0, null, -1, false, 0, now, now);
    }

    @Test
    void rejectsBlankContentBeforeAnyCollaboration() {
        ServiceException rejected =
                assertThrows(
                        ServiceException.class,
                        () -> service.sendMessage(tenant, 8, "c1", null, " ", null, null));
        assertEquals(Integer.valueOf(422), rejected.getCode());
        assertEquals("message content is required", rejected.getMessage());
        verify(conversationRepository, never()).findConversation(any(), any(), eq(8L));
    }

    @Test
    void rollsBackRejectedGenerationAndReportsAdmissionDenial() {
        GenerationRun created = run(GenerationStatus.CREATED);
        when(conversationRepository.findConversation("c1", tenant, 8))
                .thenReturn(Optional.of(conversation));
        when(conversations.createMessageGeneration(
                        eq(conversation),
                        eq("next"),
                        isNull(),
                        isNull(),
                        eq(idempotency),
                        eq("conversation.message:c1"),
                        isNull(),
                        eq(IdempotencyRepository.fingerprint("next", null, null)),
                        any(),
                        any(),
                        isNull()))
                .thenReturn(created);
        doThrow(new GenerationAdmissionException("QUOTA_EXCEEDED"))
                .when(generationRunner)
                .start(created, tenant, 8);

        ServiceException rejected =
                assertThrows(
                        ServiceException.class,
                        () -> service.sendMessage(tenant, 8, "c1", null, "next", null, null));

        assertEquals(Integer.valueOf(429), rejected.getCode());
        assertEquals("QUOTA_EXCEEDED", rejected.getMessage());
        verify(conversations)
                .rollbackRejectedGeneration(
                        created, tenant, 8, true, true, "m1", "conversation.message:c1", null);
    }

    @Test
    void refusesReplayWhileAdmissionIsStillInProgress() {
        when(idempotency.find(tenant, 8, "conversation.message:c1", "key"))
                .thenReturn(Optional.of("g1"));
        when(idempotency.findFingerprint(tenant, 8, "conversation.message:c1", "key"))
                .thenReturn(Optional.of(IdempotencyRepository.fingerprint("next", null, null)));
        when(generationRepository.find("g1", tenant, 8))
                .thenReturn(Optional.of(run(GenerationStatus.CREATED)));

        ServiceException rejected =
                assertThrows(
                        ServiceException.class,
                        () -> service.sendMessage(tenant, 8, "c1", "key", "next", null, null));

        assertEquals(Integer.valueOf(409), rejected.getCode());
        verify(generationRunner, never()).start(any(), any(), eq(8L));
    }
}

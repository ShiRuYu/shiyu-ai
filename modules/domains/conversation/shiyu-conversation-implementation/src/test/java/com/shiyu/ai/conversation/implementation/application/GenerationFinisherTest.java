package com.shiyu.ai.conversation.implementation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.conversation.contract.api.GenerationAdmission;
import com.shiyu.ai.conversation.contract.api.GenerationUsageSink;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.ContentPart;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEventType;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;
import com.shiyu.ai.conversation.implementation.domain.model.MessageStatus;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 验证终态收尾的配额/用量分发（从 GenerationRunner 拆出的接缝测试）：有后处理服务时终态清理归它，
 * 否则按终态结算或释放配额并上报用量。
 */
class GenerationFinisherTest {
    @Test
    void failureWithoutPostProcessingReleasesReservationAndReportsUsage() {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationUsageSink usageSink = mock(GenerationUsageSink.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationRun running = generation("g1").transition(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(running));
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), anyLong(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, running, 1, 2);

        new GenerationFinisher(generations, conversations, usageSink, admission, null)
                .finishFailure(context, new IllegalStateException("boom"));

        verify(admission)
                .release(
                        any(ActorContext.class),
                        argThat(run -> run.status() == GenerationStatus.FAILED));
        verify(usageSink)
                .failed(argThat(run -> run.status() == GenerationStatus.FAILED));
        verify(generations)
                .appendEvent(
                        argThat(event -> event.type() == GenerationEventType.FAILED),
                        eq(new TenantId(1L)));
        assertEquals(GenerationStatus.FAILED, context.currentRun().status());
        assertEquals("INTERNAL_ERROR", context.currentRun().errorCode());
    }

    @Test
    void failureWithPostProcessingDelegatesTerminalCleanup() {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationUsageSink usageSink = mock(GenerationUsageSink.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationPostProcessingService postProcessing = mock(GenerationPostProcessingService.class);
        GenerationRun running = generation("g1").transition(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(running));
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), anyLong(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, running, 1, 2);

        new GenerationFinisher(generations, conversations, usageSink, admission, postProcessing)
                .finishFailure(context, new IllegalStateException("boom"));

        verify(postProcessing).processGeneration("g1");
        verify(admission, never()).release(any(), any());
        verify(usageSink, never()).failed(any());
    }

    @Test
    void successWithoutPostProcessingSettlesReservationAndReportsUsage() {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationUsageSink usageSink = mock(GenerationUsageSink.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationRun running = generation("g1").transition(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(running));
        when(conversations.findMessage("m1", new TenantId(1), 2))
                .thenReturn(Optional.of(message()));
        when(conversations.findConversation("c1", new TenantId(1), 2))
                .thenReturn(Optional.of(conversation()));
        when(conversations.completeGeneration(
                        any(), anyLong(), any(), any(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, running, 1, 2);

        new GenerationFinisher(generations, conversations, usageSink, admission, null)
                .finishSuccess(context, "hello");

        verify(admission)
                .settle(
                        any(ActorContext.class),
                        argThat(run -> run.status() == GenerationStatus.COMPLETED));
        verify(usageSink)
                .completed(
                        argThat(run -> run.status() == GenerationStatus.COMPLETED),
                        eq(new TenantId(1L)),
                        eq(new UserId(2L)));
        verify(generations)
                .appendEvent(
                        argThat(event -> event.type() == GenerationEventType.COMPLETED),
                        eq(new TenantId(1L)));
        assertEquals(GenerationStatus.COMPLETED, context.currentRun().status());
    }

    @Test
    void successWithPostProcessingDelegatesTerminalCleanup() {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationUsageSink usageSink = mock(GenerationUsageSink.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationPostProcessingService postProcessing = mock(GenerationPostProcessingService.class);
        GenerationRun running = generation("g1").transition(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(running));
        when(conversations.findMessage("m1", new TenantId(1), 2))
                .thenReturn(Optional.of(message()));
        when(conversations.findConversation("c1", new TenantId(1), 2))
                .thenReturn(Optional.of(conversation()));
        when(conversations.completeGeneration(
                        any(), anyLong(), any(), any(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, running, 1, 2);

        new GenerationFinisher(generations, conversations, usageSink, admission, postProcessing)
                .finishSuccess(context, "hello");

        verify(postProcessing).processGeneration("g1");
        verify(admission, never()).settle(any(), any());
        verify(usageSink, never()).completed(any(), any(), any());
    }

    @Test
    void providerTerminalFailureReleasesReservationAndReportsUsage() {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationUsageSink usageSink = mock(GenerationUsageSink.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationRun running = generation("g1").transition(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(running));
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), anyLong(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, running, 1, 2);

        new GenerationFinisher(generations, conversations, usageSink, admission, null)
                .finishProviderTerminal(
                        context,
                        GenerationStatus.FAILED,
                        "UPSTREAM_RATE_LIMIT",
                        "model call failed",
                        "req-123");

        verify(admission)
                .release(
                        any(ActorContext.class),
                        argThat(run -> run.status() == GenerationStatus.FAILED));
        verify(usageSink)
                .failed(argThat(run -> run.status() == GenerationStatus.FAILED));
        verify(generations)
                .appendEvent(
                        argThat(
                                event ->
                                        event.type() == GenerationEventType.FAILED
                                                && event.payload().contains("UPSTREAM_RATE_LIMIT")
                                                && event.payload().contains("model call failed")
                                                && event.payload().contains("req-123")),
                        eq(new TenantId(1L)));
        assertEquals(GenerationStatus.FAILED, context.currentRun().status());
        assertEquals("UPSTREAM_RATE_LIMIT", context.currentRun().errorCode());
        assertTrue(context.currentRun().errorCode().indexOf(' ') < 0);
    }

    @Test
    void terminalCallOnNonRunningRunIsIgnored() {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationUsageSink usageSink = mock(GenerationUsageSink.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationRun failed = generation("g1").transition(GenerationStatus.FAILED);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(failed));
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, failed, 1, 2);

        new GenerationFinisher(generations, conversations, usageSink, admission, null)
                .finishFailure(context, new IllegalStateException("boom"));

        verifyNoInteractions(conversations);
        verify(admission, never()).release(any(), any());
        verify(usageSink, never()).failed(any());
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

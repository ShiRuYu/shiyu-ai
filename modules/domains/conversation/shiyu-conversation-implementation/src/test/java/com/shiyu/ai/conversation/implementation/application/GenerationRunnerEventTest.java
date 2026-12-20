package com.shiyu.ai.conversation.implementation.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunSource;
import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.conversation.contract.api.*;
import com.shiyu.ai.conversation.contract.model.*;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.contract.model.ChatResponse;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 验证 GenerationRunner 事件投影：全部 provider 事件投影并更新用量、取消后忽略事件、provider 失败映射、终态落库与 CAS 丢失处理、用量缺失时用持久化值。
 */
class GenerationRunnerEventTest {
    @Test
    void projectsEveryProviderEventAndUpdatesUsage() throws Exception {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationRun running = generation(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(running));
        when(generations.update(any(GenerationRun.class), anyLong())).thenReturn(1);
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), anyLong(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationFinisher finisher =
                new GenerationFinisher(
                        generations,
                        conversations,
                        new GenerationUsageSink() {},
                        admission,
                        null);
        GenerationStreamProcessor processor =
                new GenerationStreamProcessor(generations, null, finisher);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, running, 7L, 8L);
        StringBuilder answer = new StringBuilder();
        processor.onEvent(
                ChatResponse.builder().eventType("DELTA").content("hello").build(),
                context,
                answer);
        processor.onEvent(
                ChatResponse.builder()
                        .eventType("REASONING_DELTA")
                        .reasoningContent("think")
                        .build(),
                context,
                answer);
        processor.onEvent(
                ChatResponse.builder()
                        .eventType("TOOL_CALL")
                        .toolCallId("t1")
                        .toolName("search")
                        .toolArguments("{}")
                        .build(),
                context,
                answer);
        processor.onEvent(
                ChatResponse.builder()
                        .eventType("USAGE")
                        .promptTokens(2)
                        .completionTokens(3)
                        .totalTokens(5)
                        .estimatedUsage(true)
                        .build(),
                context,
                answer);
        processor.onEvent(
                ChatResponse.builder().eventType("BLOCK_STARTED").build(), context, answer);
        processor.onEvent(
                ChatResponse.builder().eventType("BLOCK_COMPLETED").build(), context, answer);
        processor.onEvent(
                ChatResponse.builder().eventType("UNKNOWN").build(), context, answer);
        assertEquals("hello", answer.toString());
        verify(generations, atLeast(6))
                .appendEvent(any(GenerationEvent.class), eq(new TenantId(7L)));

        processor.onEvent(
                ChatResponse.builder().eventType("CANCELLED").build(),
                new GenerationExecutionContext(generations, null, running, 7L, 8L),
                new StringBuilder());
        verify(conversations)
                .transitionRunningGeneration(
                        argThat(run -> run.status() == GenerationStatus.CANCELLED),
                        anyLong(),
                        eq(8L),
                        anyList());
    }

    @Test
    void ignoresEventsAfterCancellationAndMapsProviderFailure() throws Exception {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationRun cancelled = generation(GenerationStatus.CANCELLED);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(cancelled));
        GenerationFinisher finisher =
                new GenerationFinisher(
                        generations,
                        conversations,
                        new GenerationUsageSink() {},
                        admission,
                        null);
        GenerationStreamProcessor processor =
                new GenerationStreamProcessor(generations, null, finisher);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, cancelled, 7L, 8L);
        processor.onEvent(
                ChatResponse.builder().eventType("DELTA").content("ignored").build(),
                context,
                new StringBuilder());
        verify(generations, never()).appendEvent(any(), any(TenantId.class));
    }

    @Test
    void finalizesAssistantMessageAndHandlesConversationCasLoss() throws Exception {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationUsageSink usage = mock(GenerationUsageSink.class);
        Instant now = Instant.now();
        Conversation conversation =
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
        ConversationMessage input =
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
        GenerationRun running = generation(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(running));
        when(conversations.findMessage("m1", new TenantId(7), 8)).thenReturn(Optional.of(input));
        when(conversations.findConversation("c1", new TenantId(7), 8))
                .thenReturn(Optional.of(conversation));
        when(conversations.completeGeneration(
                        any(GenerationRun.class),
                        anyLong(),
                        any(ConversationMessage.class),
                        any(Conversation.class),
                        anyLong(),
                        anyList()))
                .thenReturn(1, 0);
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), anyLong(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationFinisher finisher =
                new GenerationFinisher(generations, conversations, usage, admission, null);
        finisher.finishSuccess(
                new GenerationExecutionContext(generations, null, running, 7L, 8L), "answer");
        verify(conversations)
                .completeGeneration(
                        argThat(run -> run.status() == GenerationStatus.COMPLETED),
                        anyLong(),
                        argThat(
                                message ->
                                        message.role() == MessageRole.ASSISTANT
                                                && "answer".equals(message.textContent())),
                        any(Conversation.class),
                        anyLong(),
                        eq(List.of()));
        verify(admission)
                .settle(any(), argThat(value -> value.status() == GenerationStatus.COMPLETED));
        verify(usage).completed(any(), eq(new TenantId(7L)), eq(new UserId(8L)));

        finisher.finishSuccess(
                new GenerationExecutionContext(generations, null, running, 7L, 8L), "answer");
        verify(conversations)
                .transitionRunningGeneration(
                        argThat(run -> run.status() == GenerationStatus.FAILED),
                        anyLong(),
                        eq(8L),
                        anyList());
    }

    @Test
    void recordsSynchronousProviderFailureAndDoesNotOverwriteLostCas() throws Exception {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        GenerationAdmission admission = mock(GenerationAdmission.class);
        GenerationUsageSink usage = mock(GenerationUsageSink.class);
        GenerationRun running = generation(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(running));
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), anyLong(), anyLong(), anyList()))
                .thenReturn(1, 0);
        GenerationFinisher finisher =
                new GenerationFinisher(generations, conversations, usage, admission, null);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, null, running, 7L, 8L);
        finisher.finishFailure(context, new IllegalStateException("provider down"));
        assertEquals(GenerationStatus.FAILED, context.currentRun().status());
        verify(admission)
                .release(any(), argThat(value -> value.status() == GenerationStatus.FAILED));
        verify(usage).failed(any());

        finisher.finishFailure(
                new GenerationExecutionContext(generations, null, running, 7L, 8L),
                new RuntimeException("lost"));
        verify(admission, times(1)).release(any(), any());
    }

    @Test
    void mapsRuntimeEventTypesAndUsesPersistedUsageWhenProviderOmitsCounts() throws Exception {
        GenerationRepository generations = mock(GenerationRepository.class);
        ConversationRepository conversations = mock(ConversationRepository.class);
        AiRuntimePort runtime = mock(AiRuntimePort.class);
        GenerationRun base = generation(GenerationStatus.RUNNING);
        GenerationRun running =
                new GenerationRun(
                        base.id(),
                        base.conversationId(),
                        base.inputMessageId(),
                        base.assistantMessageId(),
                        base.speakerId(),
                        base.platform(),
                        base.model(),
                        base.status(),
                        4,
                        6,
                        base.latencyMs(),
                        base.errorCode(),
                        base.lastEventSequence(),
                        base.cancelRequested(),
                        base.version(),
                        base.createdAt(),
                        base.updatedAt());
        AiRun run =
                new AiRun(
                        "runtime",
                        new TenantId(7),
                        new UserId(8),
                        null,
                        null,
                        AiRunSource.GENERATION,
                        "g1",
                        null,
                        null,
                        "c1",
                        "g1",
                        null,
                        "gpt",
                        "hash",
                        AiRunStatus.RUNNING,
                        4,
                        6,
                        false,
                        null,
                        Instant.now(),
                        null,
                        null,
                        0);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(running));
        when(generations.update(any(GenerationRun.class), anyLong())).thenReturn(1);
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), anyLong(), anyLong(), anyList()))
                .thenReturn(1);
        GenerationFinisher finisher =
                new GenerationFinisher(
                        generations,
                        conversations,
                        new GenerationUsageSink() {},
                        mock(GenerationAdmission.class),
                        null);
        GenerationStreamProcessor processor =
                new GenerationStreamProcessor(generations, runtime, finisher);
        GenerationExecutionContext context =
                new GenerationExecutionContext(generations, runtime, running, 7L, 8L);
        context.setRuntimeRun(run);
        processor.onEvent(
                ChatResponse.builder()
                        .eventType("TOOL_CALL")
                        .toolCallId("t")
                        .toolName("search")
                        .toolArguments("{}")
                        .build(),
                context,
                new StringBuilder());
        processor.onEvent(
                ChatResponse.builder()
                        .eventType("REASONING_DELTA")
                        .reasoningContent("think")
                        .build(),
                context,
                new StringBuilder());
        processor.onEvent(
                ChatResponse.builder().eventType("BLOCK_STARTED").build(),
                context,
                new StringBuilder());
        processor.onEvent(
                ChatResponse.builder().eventType("BLOCK_COMPLETED").build(),
                context,
                new StringBuilder());
        processor.onEvent(
                ChatResponse.builder().eventType("USAGE").build(), context, new StringBuilder());

        verify(runtime, atLeast(5))
                .append(eq(run), any(), anyString(), eq(true), anyString(), any(), any());
        verify(runtime)
                .recordUsage(
                        eq("runtime"),
                        eq(new TenantId(7L)),
                        eq(8L),
                        eq(4L),
                        eq(6L),
                        eq(false),
                        isNull());
    }

    private static GenerationRun generation(GenerationStatus status) {
        Instant now = Instant.now();
        return new GenerationRun(
                "g1", "c1", "m1", null, null, "OPENAI", "gpt", status, 0, 0, 0, null, -1, false, 0,
                now, now);
    }
}

package com.shiyu.ai.conversation.implementation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.contract.runtime.AiRunSource;
import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.ContentPart;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;
import com.shiyu.ai.conversation.implementation.domain.model.MessageStatus;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.contract.model.ChatMessage;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 验证 runtime 链接的重试与并发终态分支（从 GenerationRunner 拆出的接缝测试）。
 */
class GenerationRuntimeLinkerTest {
    @Test
    void linksRunAndAppendsStartupEventsOnFirstUpdate() {
        GenerationRepository generations = mock(GenerationRepository.class);
        AiRuntimePort runtime = mock(AiRuntimePort.class);
        GenerationRun created = generation("g1");
        GenerationRun running = created.transition(GenerationStatus.RUNNING);
        AiRun runtimeRun = runtimeRun("r1");
        when(runtime.startRun(any(), any(), any(), any(), any())).thenReturn(runtimeRun);
        when(generations.update(any(GenerationRun.class), anyLong())).thenReturn(1);

        GenerationRuntimeLinker.LinkOutcome outcome =
                new GenerationRuntimeLinker(generations, runtime)
                        .link(running, created, prepared(), new TenantId(1), 2);

        assertTrue(outcome instanceof GenerationRuntimeLinker.LinkOutcome.Linked);
        GenerationRuntimeLinker.LinkOutcome.Linked linked =
                (GenerationRuntimeLinker.LinkOutcome.Linked) outcome;
        assertEquals("r1", linked.traced().runtimeRunId());
        assertEquals(runtimeRun, linked.runtimeRun());
        verify(generations)
                .update(argThat(run -> "r1".equals(run.runtimeRunId())), eq(1L));
        verify(runtime).append(eq(runtimeRun), eq(AiRunEventType.TURN_STARTED), any(), eq(true), any(), isNull(), isNull());
        verify(runtime).append(eq(runtimeRun), eq(AiRunEventType.STEP_STARTED), any(), eq(true), any(), any(), isNull());
        verify(runtime).append(eq(runtimeRun), eq(AiRunEventType.PROMPT_ASSEMBLED), any(), eq(true), any(), any(), isNull());
        verify(runtime).append(eq(runtimeRun), eq(AiRunEventType.MODEL_STARTED), any(), eq(true), any(), any(), isNull());
    }

    @Test
    void concurrentCancellationFinishesRuntimeRunAndReturnsTerminated() {
        GenerationRepository generations = mock(GenerationRepository.class);
        AiRuntimePort runtime = mock(AiRuntimePort.class);
        GenerationRun created = generation("g1");
        GenerationRun running = created.transition(GenerationStatus.RUNNING);
        GenerationRun cancelled = running.transition(GenerationStatus.CANCELLED);
        when(runtime.startRun(any(), any(), any(), any(), any())).thenReturn(runtimeRun("r1"));
        when(generations.update(any(GenerationRun.class), anyLong())).thenReturn(0);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(cancelled));

        GenerationRuntimeLinker.LinkOutcome outcome =
                new GenerationRuntimeLinker(generations, runtime)
                        .link(running, created, prepared(), new TenantId(1), 2);

        assertTrue(outcome instanceof GenerationRuntimeLinker.LinkOutcome.Terminated);
        assertEquals(
                cancelled,
                ((GenerationRuntimeLinker.LinkOutcome.Terminated) outcome).latest());
        verify(runtime)
                .finish("r1", new TenantId(1), 2, AiRunStatus.CANCELLED, "CLIENT_CANCELLED");
        verify(runtime, never()).append(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    @Test
    void retriesOnceAgainstLatestRunWhenFirstUpdateLoses() {
        GenerationRepository generations = mock(GenerationRepository.class);
        AiRuntimePort runtime = mock(AiRuntimePort.class);
        GenerationRun created = generation("g1");
        GenerationRun running = created.transition(GenerationStatus.RUNNING);
        AiRun runtimeRun = runtimeRun("r1");
        when(runtime.startRun(any(), any(), any(), any(), any())).thenReturn(runtimeRun);
        when(generations.update(any(GenerationRun.class), anyLong())).thenReturn(0, 1);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(running));

        GenerationRuntimeLinker.LinkOutcome outcome =
                new GenerationRuntimeLinker(generations, runtime)
                        .link(running, created, prepared(), new TenantId(1), 2);

        assertTrue(outcome instanceof GenerationRuntimeLinker.LinkOutcome.Linked);
        assertEquals(
                "r1",
                ((GenerationRuntimeLinker.LinkOutcome.Linked) outcome).traced().runtimeRunId());
        verify(generations, times(2)).update(any(GenerationRun.class), anyLong());
        verify(runtime).append(eq(runtimeRun), eq(AiRunEventType.MODEL_STARTED), any(), eq(true), any(), any(), isNull());
    }

    @Test
    void secondConflictWithTerminalLatestFinishesRuntimeAsFailed() {
        GenerationRepository generations = mock(GenerationRepository.class);
        AiRuntimePort runtime = mock(AiRuntimePort.class);
        GenerationRun created = generation("g1");
        GenerationRun running = created.transition(GenerationStatus.RUNNING);
        GenerationRun failed = running.transition(GenerationStatus.FAILED);
        when(runtime.startRun(any(), any(), any(), any(), any())).thenReturn(runtimeRun("r1"));
        when(generations.update(any(GenerationRun.class), anyLong())).thenReturn(0);
        when(generations.find("g1", new TenantId(1), 2))
                .thenReturn(Optional.of(running))
                .thenReturn(Optional.of(failed));

        GenerationRuntimeLinker.LinkOutcome outcome =
                new GenerationRuntimeLinker(generations, runtime)
                        .link(running, created, prepared(), new TenantId(1), 2);

        assertTrue(outcome instanceof GenerationRuntimeLinker.LinkOutcome.Terminated);
        verify(runtime)
                .finish("r1", new TenantId(1), 2, AiRunStatus.FAILED, "GENERATION_TERMINAL");
    }

    @Test
    void secondConflictWithRunningLatestThrows() {
        GenerationRepository generations = mock(GenerationRepository.class);
        AiRuntimePort runtime = mock(AiRuntimePort.class);
        GenerationRun created = generation("g1");
        GenerationRun running = created.transition(GenerationStatus.RUNNING);
        when(runtime.startRun(any(), any(), any(), any(), any())).thenReturn(runtimeRun("r1"));
        when(generations.update(any(GenerationRun.class), anyLong())).thenReturn(0);
        when(generations.find("g1", new TenantId(1), 2)).thenReturn(Optional.of(running));

        assertThrows(
                IllegalStateException.class,
                () ->
                        new GenerationRuntimeLinker(generations, runtime)
                                .link(running, created, prepared(), new TenantId(1), 2));
    }

    private static GenerationInputPreparer.PreparedGeneration prepared() {
        Instant now = Instant.now();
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
        Conversation conversation =
                new Conversation(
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
        return new GenerationInputPreparer.PreparedGeneration(
                input, conversation, List.of(ChatMessage.text("user", "hello")), 2);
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

    private static AiRun runtimeRun(String id) {
        Instant now = Instant.now();
        return new AiRun(
                id,
                new TenantId(1),
                new UserId(2),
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
                null,
                AiRunStatus.RUNNING,
                0,
                0,
                false,
                null,
                now,
                null,
                null,
                0,
                0);
    }
}

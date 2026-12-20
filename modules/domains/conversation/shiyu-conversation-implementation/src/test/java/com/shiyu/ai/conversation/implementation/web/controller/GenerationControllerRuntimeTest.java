package com.shiyu.ai.conversation.implementation.web.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.conversation.contract.api.*;
import com.shiyu.ai.conversation.contract.api.GenerationAdmission;
import com.shiyu.ai.conversation.contract.model.*;
import com.shiyu.ai.conversation.implementation.application.*;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.*;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 验证生成控制器运行时路径：运行时投影流式与终态事件映射、经会话 CAS 取消、缺投影不掩盖失败、心跳跟随并在终态停止、事件类型全映射。
 */
@SuppressWarnings({"unchecked", "varargs"})
class GenerationControllerRuntimeTest {
    private final GenerationRepository generations = mock(GenerationRepository.class);
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final GenerationRunner runner = mock(GenerationRunner.class);
    private final AiRuntimePort runtime = mock(AiRuntimePort.class);
    private final GenerationController controller =
            new GenerationController(generations, runtime, runner, conversations);
    private final Instant now = Instant.now();

    @BeforeEach
    void actor() {
        UserContext context = new UserContext();
        context.setUserId(8L);
        context.setCurrentTenantId(7L);
        context.setHomeTenantId(7L);
        UserContextHolder.setContext(context);
    }

    @AfterEach
    void clear() {
        UserContextHolder.clearContext();
    }

    @Test
    void streamsRuntimeProjectionAndMapsTerminalEvents() {
        GenerationRun generation = generation(GenerationStatus.RUNNING);
        AiRun run =
                new AiRun(
                        "r1",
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
                        0,
                        0,
                        false,
                        null,
                        now,
                        null,
                        null,
                        0);
        AiRunEvent event =
                new AiRunEvent(
                        "r1",
                        new TenantId(7),
                        2,
                        AiRunEventType.RUN_COMPLETED,
                        1,
                        null,
                        null,
                        null,
                        null,
                        "g1",
                        null,
                        null,
                        null,
                        null,
                        null,
                        "{}",
                        true,
                        now);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(generation));
        when(runtime.requireGenerationRun("g1", new TenantId(7), 8)).thenReturn(run);
        when(runtime.events("r1", new TenantId(7), 8, 1, 1000)).thenReturn(List.of(event));
        var result = controller.stream("g1", -1, false, 1000, "1").collectList().block();
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(GenerationEventType.COMPLETED, result.getFirst().data().type());
        assertEquals("g1", result.getFirst().data().generationRunId());
    }

    @Test
    void cancelsThroughConversationCasAndRejectsCasConflict() {
        GenerationRun generation = generation(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(generation));
        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), eq(0L), eq(8L), anyList()))
                .thenReturn(1);
        assertTrue(controller.cancel("g1").isSuccess());
        verify(conversations)
                .transitionRunningGeneration(
                        argThat(
                                cancelled ->
                                        cancelled.status() == GenerationStatus.CANCELLED
                                                && cancelled.cancelRequested()
                                                && cancelled.version() == 1),
                        eq(0L),
                        eq(8L),
                        eq(List.of()));
        verify(runner).cancel("g1");
        verify(runner).processTerminalPostProcessing("g1");
        verify(generations, never()).update(any(GenerationRun.class), anyLong());
        verify(generations, never()).appendEvent(any(), any(TenantId.class));
        verify(runtime, never()).requireGenerationRun(anyString(), any(TenantId.class), anyLong());
        verify(runtime, never())
                .finish(anyString(), any(TenantId.class), anyLong(), any(), anyString());

        when(conversations.transitionRunningGeneration(
                        any(GenerationRun.class), eq(0L), eq(8L), anyList()))
                .thenReturn(0);
        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.cancel("g1"));
        verify(runner, times(1)).cancel("g1");
    }

    @Test
    void rejectsMissingRuntimeProjectionInsteadOfMaskingTheFailure() {
        GenerationRun generation = generation(GenerationStatus.RUNNING);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(generation));
        when(runtime.requireGenerationRun("g1", new TenantId(7), 8))
                .thenThrow(new IllegalStateException("projection missing"));
        assertThrows(
                IllegalStateException.class,
                () -> controller.stream("g1", -1, false, 1000, "not-a-number"));
        verify(generations, never())
                .listEvents(anyString(), any(TenantId.class), anyLong(), anyInt(), anyInt());
    }

    @Test
    void followsRuntimeWithHeartbeatAndStopsOnTerminalEvent() {
        GenerationRun generation = generation(GenerationStatus.RUNNING);
        AiRun run =
                new AiRun(
                        "r1",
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
                        0,
                        0,
                        false,
                        null,
                        now,
                        null,
                        null,
                        0);
        AiRunEvent terminal =
                new AiRunEvent(
                        "r1",
                        new TenantId(7),
                        2,
                        AiRunEventType.RUN_FAILED,
                        2,
                        null,
                        null,
                        null,
                        null,
                        "g1",
                        null,
                        null,
                        null,
                        null,
                        null,
                        "failed",
                        true,
                        now);
        when(generations.find("g1", new TenantId(7), 8)).thenReturn(Optional.of(generation));
        when(runtime.requireGenerationRun("g1", new TenantId(7), 8)).thenReturn(run);
        AtomicInteger eventCalls = new AtomicInteger();
        when(runtime.events(eq("r1"), eq(new TenantId(7L)), eq(8L), anyLong(), eq(1000)))
                .thenAnswer(
                        invocation -> {
                            assertEquals(Optional.of(new TenantId(7L)), TenantScope.current());
                            return eventCalls.getAndIncrement() == 0
                                    ? List.of()
                                    : List.of(terminal);
                        });
        var stream = controller.stream("g1", -1, true, 2000, null);
        UserContextHolder.clearContext();
        var result = stream.collectList().block(Duration.ofSeconds(3));
        assertNotNull(result);
        assertEquals(2, result.size());
        assertNull(result.getFirst().data());
        assertEquals(GenerationEventType.FAILED, result.get(1).data().type());
        verify(runtime, times(2))
                .events(eq("r1"), eq(new TenantId(7)), eq(8L), anyLong(), eq(1000));
    }

    @Test
    void mapsEveryRuntimeEventAndFallsBackToRunId() throws Exception {
        Method mapper =
                GenerationController.class.getDeclaredMethod(
                        "projectRuntimeEvent", AiRunEvent.class);
        mapper.setAccessible(true);
        for (AiRunEventType type : AiRunEventType.values()) {
            AiRunEvent event =
                    new AiRunEvent(
                            "r1",
                            new TenantId(7),
                            1,
                            type,
                            3,
                            null,
                            null,
                            null,
                            null,
                            type == AiRunEventType.RUN_STARTED ? null : "g1",
                            null,
                            null,
                            null,
                            null,
                            null,
                            "payload",
                            true,
                            now);
            GenerationEvent projected = (GenerationEvent) mapper.invoke(controller, event);
            assertNotNull(projected);
            if (type == AiRunEventType.MODEL_DELTA) {
                assertEquals(GenerationEventType.DELTA, projected.type());
            } else if (type == AiRunEventType.TURN_STARTED
                    || type == AiRunEventType.PROMPT_ASSEMBLED
                    || type == AiRunEventType.MODEL_STARTED) {
                assertEquals(GenerationEventType.METADATA, projected.type());
            }
            assertEquals(
                    type == AiRunEventType.RUN_STARTED ? "r1" : "g1", projected.generationRunId());
        }
        Method terminal =
                GenerationController.class.getDeclaredMethod(
                        "isTerminal", GenerationEventType.class);
        terminal.setAccessible(true);
        assertTrue((Boolean) terminal.invoke(controller, GenerationEventType.COMPLETED));
        assertTrue((Boolean) terminal.invoke(controller, GenerationEventType.FAILED));
        assertTrue((Boolean) terminal.invoke(controller, GenerationEventType.CANCELLED));
        assertFalse((Boolean) terminal.invoke(controller, GenerationEventType.DELTA));
    }

    private GenerationRun generation(GenerationStatus status) {
        return new GenerationRun(
                "g1", "c1", "m1", null, null, "OPENAI", "gpt", status, 0, 0, 0, null, -1, false, 0,
                now, now);
    }
}

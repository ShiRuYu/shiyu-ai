package com.shiyu.ai.agent.implementation.web;
import com.shiyu.ai.agent.implementation.runtime.model.AiApp;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppPreview;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppVersion;
import com.shiyu.ai.agent.implementation.runtime.service.AiAppService;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 验证 AI Runtime Controller Coverage 相关功能、边界条件、异常路径和协作行为。
 */
class AiRuntimeControllerCoverageTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7), new UserId(9), false);

    @Test
    void eventReplayRepairsRuntimeTerminalStateFromAuthoritativeExecution() {
        for (AiRunStatus terminal : List.of(AiRunStatus.COMPLETED, AiRunStatus.CANCELLED, AiRunStatus.FAILED)) {
            AiRuntimeService runtime = mock(AiRuntimeService.class);
            AgentRuntime agents = mock(AgentRuntime.class);
            AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), agents);
            AiRun current = run("reconcile", "generation", "execution");
            Execution execution = new Execution("agent", "v1", Map.of());
            execution.start();
            switch (terminal) {
                case COMPLETED -> execution.complete(Map.of("answer", "done"));
                case CANCELLED -> execution.cancel();
                default -> execution.fail("internal detail");
            }
            when(agents.getExecution(ACTOR, "execution")).thenReturn(execution);
            when(runtime.requireRun("reconcile", ACTOR.tenantId(), 9)).thenReturn(current);
            when(runtime.finish(eq("reconcile"), eq(ACTOR.tenantId()), eq(9L), eq(terminal), nullable(String.class)))
                    .thenReturn(current.transition(terminal));
            try (var auth = mockStatic(ActorContextHttpAdapter.class)) {
                auth.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
                auth.when(ActorContextHttpAdapter::userId).thenReturn(9L);
                auth.when(ActorContextHttpAdapter::currentActor).thenReturn(ACTOR);

                assertTrue(controller.events("reconcile", 0, 10, false, 1000, null).collectList().block().isEmpty());

                verify(runtime).finish("reconcile", ACTOR.tenantId(), 9, terminal,
                        terminal == AiRunStatus.FAILED ? "AGENT_EXECUTION_FAILED"
                                : terminal == AiRunStatus.CANCELLED ? "CLIENT_CANCELLED" : null);
            }
        }
    }

    @Test
    void eventReplayKeepsPersistedEventsAvailableWhenTerminalRepairConflictsOrFails() {
        for (boolean conflict : List.of(true, false)) {
            AiRuntimeService runtime = mock(AiRuntimeService.class);
            AgentRuntime agents = mock(AgentRuntime.class);
            AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), agents);
            AiRun current = run("repair", "generation", "execution");
            Execution execution = new Execution("agent", "v1", Map.of());
            execution.start();
            execution.cancel();
            when(agents.getExecution(ACTOR, "execution")).thenReturn(execution);
            when(runtime.requireRun("repair", ACTOR.tenantId(), 9)).thenReturn(current);
            if (conflict) when(runtime.finish("repair", ACTOR.tenantId(), 9, AiRunStatus.CANCELLED, "CLIENT_CANCELLED"))
                    .thenReturn(current.transition(AiRunStatus.COMPLETED));
            else when(runtime.finish("repair", ACTOR.tenantId(), 9, AiRunStatus.CANCELLED, "CLIENT_CANCELLED"))
                    .thenThrow(new IllegalStateException("storage temporarily unavailable"));
            AiRunEvent event = new AiRunEvent("repair", ACTOR.tenantId(), 1, AiRunEventType.MODEL_STARTED,
                    "{}", true, Instant.now());
            when(runtime.events("repair", ACTOR.tenantId(), 9, 0, 10)).thenReturn(List.of(event));
            try (var auth = mockStatic(ActorContextHttpAdapter.class)) {
                auth.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
                auth.when(ActorContextHttpAdapter::userId).thenReturn(9L);
                auth.when(ActorContextHttpAdapter::currentActor).thenReturn(ACTOR);
                var replay = controller.events("repair", 0, 10, false, 1000, null).collectList().block();
                assertEquals(1, replay.size());
                assertEquals(event, replay.getFirst().data());
            }
        }
    }

    @Test
    void eventReplayDoesNotOverwriteAnAlreadyTerminalRuntimeWinner() {
        for (AiRunStatus terminal : List.of(AiRunStatus.COMPLETED, AiRunStatus.CANCELLED, AiRunStatus.FAILED)) {
            AiRuntimeService runtime = mock(AiRuntimeService.class);
            AgentRuntime agents = mock(AgentRuntime.class);
            AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), agents);
            AiRun current = run("terminal", "generation", "execution").transition(terminal);
            Execution stale = new Execution("agent", "v1", Map.of());
            stale.start();
            stale.complete(Map.of("stale", true));
            when(agents.getExecution(ACTOR, "execution")).thenReturn(stale);
            when(runtime.requireRun("terminal", ACTOR.tenantId(), 9)).thenReturn(current);
            try (var auth = mockStatic(ActorContextHttpAdapter.class)) {
                auth.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
                auth.when(ActorContextHttpAdapter::userId).thenReturn(9L);
                auth.when(ActorContextHttpAdapter::currentActor).thenReturn(ACTOR);
                assertTrue(controller.events("terminal", 0, 10, false, 1000, null).collectList().block().isEmpty());
                verify(runtime, never()).finish(anyString(), any(), anyLong(), any(), nullable(String.class));
            }
        }
    }

    @Test
    void mapsCrudRunsSnapshotsAndNonFollowingStreams() {
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AgentRuntime agents = mock(AgentRuntime.class);
        AiAppService apps = mock(AiAppService.class);
        AiRuntimeController controller = new AiRuntimeController(runtime, apps, agents);
        AiApp app =
                new AiApp(
                        "app",
                        new TenantId(7),
                        new UserId(9),
                        "Demo",
                        "desc",
                        "ACTIVE",
                        "v1",
                        Instant.now(),
                        Instant.now());
        AiAppVersion version =
                new AiAppVersion(
                        "v1",
                        "app",
                        new TenantId(7),
                        "1",
                        "{\"agentId\":\"agent-1\"}",
                        "PUBLISHED",
                        Instant.now(),
                        Instant.now());
        AiRun run = run("run-1", "gen-1", "exec-1");
        AiRunEvent event =
                new AiRunEvent(
                        "run-1",
                        new TenantId(7),
                        1,
                        AiRunEventType.RUN_COMPLETED,
                        "{}",
                        true,
                        Instant.now());
        when(apps.createApp(new TenantId(7), 9, "Demo", "desc")).thenReturn(app);
        when(apps.listApps(new TenantId(7), 9, 50)).thenReturn(List.of(app));
        when(apps.createVersion(eq("app"), eq(new TenantId(7L)), eq(9L), eq("1"), anyString()))
                .thenReturn(version);
        when(apps.versions("app", new TenantId(7), 9)).thenReturn(List.of(version));
        when(apps.publish("app", "v1", new TenantId(7), 9)).thenReturn(version);
        when(apps.archive("app", "v1", new TenantId(7), 9)).thenReturn(version);
        when(apps.preview("app", "v1", new TenantId(7), 9, "hello"))
                .thenReturn(
                        new AiAppPreview(
                                "app", "v1", "PUBLISHED", "hash", "model", Map.of(), true));
        when(runtime.startRun(
                        any(AiRunContext.class),
                        eq(AiRunSource.API),
                        eq("src"),
                        eq("model"),
                        eq("hello")))
                .thenReturn(run);
        when(runtime.requireRun("run-1", new TenantId(7), 9)).thenReturn(run);
        when(runtime.requireGenerationRun("gen-1", new TenantId(7), 9)).thenReturn(run);
        when(runtime.events("run-1", new TenantId(7), 9, 0, 500)).thenReturn(List.of(event));
        when(runtime.events("run-1", new TenantId(7), 9, 0, 5000)).thenReturn(List.of(event));
        when(runtime.events("run-1", new TenantId(7), 9, 0, 1000)).thenReturn(List.of(event));
        when(runtime.finish("run-1", new TenantId(7), 9, AiRunStatus.CANCELLED, "CLIENT_CANCELLED"))
                .thenReturn(run);
        com.shiyu.ai.agent.implementation.execution.Execution cancelledExecution =
                new com.shiyu.ai.agent.implementation.execution.Execution("agent-1", "v1", Map.of());
        cancelledExecution.start();
        cancelledExecution.cancel();
        when(agents.cancel(ACTOR, "exec-1")).thenReturn(cancelledExecution);

        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(ACTOR);
            AiRuntimeController.AppRequest appRequest = new AiRuntimeController.AppRequest();
            appRequest.setName("Demo");
            appRequest.setDescription("desc");
            assertTrue(controller.createApp(appRequest).isSuccess());
            assertEquals(1, controller.apps(50).getData().size());
            AiRuntimeController.VersionRequest vr = new AiRuntimeController.VersionRequest();
            vr.setVersion("1");
            vr.setConfigJson("{}");
            assertTrue(controller.version("app", vr).isSuccess());
            assertTrue(controller.versions("app").isSuccess());
            assertTrue(controller.publish("app", "v1").isSuccess());
            assertTrue(controller.archive("app", "v1").isSuccess());
            AiRuntimeController.PreviewRequest pr = new AiRuntimeController.PreviewRequest();
            pr.setAppVersionId("v1");
            pr.setPrompt("hello");
            assertTrue(controller.preview("app", pr).isSuccess());
            AiRuntimeController.RunRequest rr = new AiRuntimeController.RunRequest();
            rr.setAppId("app");
            rr.setAppVersionId("v1");
            rr.setSourceId("src");
            rr.setModel("model");
            rr.setPrompt("hello");
            assertTrue(controller.startRun(rr).isSuccess());
            assertTrue(controller.run("run-1").isSuccess());
            assertTrue(controller.runs(50).isSuccess());
            assertEquals(
                    1,
                    controller
                            .events("run-1", 0, 500, false, 1000, "0")
                            .collectList()
                            .block()
                            .size());
            assertEquals(
                    1,
                    controller
                            .generationEvents("gen-1", 0, false, 1000, "0")
                            .collectList()
                            .block()
                            .size());
            assertEquals(1, controller.eventHistory("run-1", 0, 500).getData().size());
            assertEquals(1, controller.trajectory("run-1").getData().size());
            assertTrue(controller.promptSnapshot("run-1").getData().containsKey("promptHash"));
            assertTrue(controller.cancel("run-1").isSuccess());
            verify(agents).cancel(ACTOR, "exec-1");
        }
    }

    @Test
    void executesPublishedAppAndRejectsMismatchedOrIncompleteBindings() {
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AgentRuntime agents = mock(AgentRuntime.class);
        AiAppService apps = mock(AiAppService.class);
        AiRuntimeController controller = new AiRuntimeController(runtime, apps, agents);
        AiAppVersion version =
                new AiAppVersion(
                        "v1",
                        "app",
                        new TenantId(7),
                        "1",
                        "{\"agentId\":\"agent-1\"}",
                        "PUBLISHED",
                        Instant.now(),
                        Instant.now());
        Execution execution = new Execution("agent-1", "v1", Map.of());
        execution.start();
        execution.complete(Map.of("ok", true));
        AiRun run = run("run-1", null, execution.getExecutionId());
        when(apps.requirePublishedVersion("app", new TenantId(7), 9)).thenReturn(version);
        when(agents.execute(eq(ACTOR), eq("agent-1"), nullable(String.class), anyMap()))
                .thenReturn(execution);
        when(runtime.requireExecutionRun(execution.getExecutionId(), new TenantId(7), 9))
                .thenReturn(run);
        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(ACTOR);
            AiRuntimeController.AppExecutionRequest request =
                    new AiRuntimeController.AppExecutionRequest();
            request.setPrompt("go");
            request.setAppVersionId("v1");
            assertTrue(controller.executeApp("app", request).getData().containsKey("runtimeRunId"));
            request.setAppVersionId(" ");
            request.setPrompt(null);
            request.setInput(Map.of("extra", true));
            assertTrue(controller.executeApp("app", request).isSuccess());
            AiAppVersion versionWithAgentVersion =
                    new AiAppVersion(
                            "v3",
                            "app",
                            new TenantId(7),
                            "3",
                            "{\"agentId\":\"agent-1\",\"agentVersion\":\"v2\"}",
                            "PUBLISHED",
                            Instant.now(),
                            Instant.now());
            when(apps.requirePublishedVersion("app", new TenantId(7), 9))
                    .thenReturn(versionWithAgentVersion);
            request.setPrompt("with-version");
            assertTrue(controller.executeApp("app", request).isSuccess());
            request.setAppVersionId("other");
            assertThrows(
                    org.springframework.web.server.ResponseStatusException.class,
                    () -> controller.executeApp("app", request));
            when(apps.requirePublishedVersion("app", new TenantId(7), 9))
                    .thenReturn(
                            new AiAppVersion(
                                    "v2",
                                    "app",
                                    new TenantId(7),
                                    "2",
                                    "{}",
                                    "PUBLISHED",
                                    Instant.now(),
                                    Instant.now()));
            request.setAppVersionId(null);
            assertThrows(
                    org.springframework.web.server.ResponseStatusException.class,
                    () -> controller.executeApp("app", request));
        }
    }

    @Test
    void acceptsLastEventIdAndFallsBackForInvalidCursor() {
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), mock(AgentRuntime.class));
        AiRun run = run("run-1", "gen-1", null);
        when(runtime.requireRun("run-1", new TenantId(7), 9)).thenReturn(run);
        when(runtime.requireGenerationRun("gen-1", new TenantId(7), 9)).thenReturn(run);
        when(runtime.events("run-1", new TenantId(7), 9, 4, 1000)).thenReturn(List.of());
        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            assertNotNull(
                    controller.events("run-1", 4, 10, false, 1000, "bad").collectList().block());
            assertNotNull(
                    controller
                            .generationEvents("gen-1", 0, false, 1000, "4")
                            .collectList()
                            .block());
            verify(runtime).events("run-1", new TenantId(7), 9, 4, 10);
        }
    }

    @Test
    void classifiesAllTerminalEventTypes() throws Exception {
        AiRuntimeController controller =
                new AiRuntimeController(mock(AiRuntimeService.class), mock(AiAppService.class), mock(AgentRuntime.class));
        var method =
                AiRuntimeController.class.getDeclaredMethod("isTerminal", AiRunEventType.class);
        method.setAccessible(true);
        assertTrue((Boolean) method.invoke(controller, AiRunEventType.RUN_COMPLETED));
        assertTrue((Boolean) method.invoke(controller, AiRunEventType.RUN_FAILED));
        assertTrue((Boolean) method.invoke(controller, AiRunEventType.RUN_CANCELLED));
        assertFalse((Boolean) method.invoke(controller, AiRunEventType.MODEL_STARTED));
    }

    @Test
    void streamsFollowModeUntilTerminalEvent() {
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), mock(AgentRuntime.class));
        AiRun run = run("run-follow", "gen-follow", null);
        AiRunEvent terminal =
                new AiRunEvent(
                        "run-follow",
                        new TenantId(7),
                        2,
                        AiRunEventType.RUN_CANCELLED,
                        "{}",
                        true,
                        Instant.now());
        when(runtime.requireRun("run-follow", new TenantId(7), 9)).thenReturn(run);
        when(runtime.events("run-follow", new TenantId(7), 9, 0, 1000))
                .thenReturn(List.of(terminal));
        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            var events = controller.events("run-follow", 0, 1000, true, 1000, null)
                    .collectList().block();
            assertEquals(1, events.size());
            assertEquals(AiRunEventType.RUN_CANCELLED, events.get(0).data().type());
        }
    }

    @Test
    void followingStreamSendsHeartbeatBeforeLaterTerminalEvent() {
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), mock(AgentRuntime.class));
        AiRun run = run("run-follow", null, null);
        AiRunEvent terminal = new AiRunEvent("run-follow", new TenantId(7), 2,
                AiRunEventType.RUN_COMPLETED, "{}", true, Instant.now());
        AtomicInteger polls = new AtomicInteger();
        when(runtime.requireRun("run-follow", new TenantId(7), 9)).thenReturn(run);
        when(runtime.events(eq("run-follow"), eq(new TenantId(7)), eq(9L), anyLong(), eq(1000)))
                .thenAnswer(call -> polls.getAndIncrement() == 0 ? List.of() : List.of(terminal));

        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            var events = controller.events("run-follow", 0, 1000, true, 2000, null)
                    .collectList().block(Duration.ofSeconds(3));
            assertEquals("heartbeat", events.get(0).comment());
            assertEquals(AiRunEventType.RUN_COMPLETED, events.get(1).data().type());
            assertEquals(2, events.size());
        }
    }

    @Test
    void followingGenerationStreamBindsTenantOnPollingThread() {
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), mock(AgentRuntime.class));
        AiRun run = run("run-generation-follow", "gen-follow", null);
        AiRunEvent terminal =
                new AiRunEvent(
                        "run-generation-follow",
                        new TenantId(7),
                        1,
                        AiRunEventType.RUN_COMPLETED,
                        "{}",
                        true,
                        Instant.now());
        when(runtime.requireGenerationRun("gen-follow", new TenantId(7), 9)).thenReturn(run);
        when(
                        runtime.events(
                                eq("run-generation-follow"),
                                eq(new TenantId(7)),
                                eq(9L),
                                anyLong(),
                                eq(1000)))
                .thenAnswer(
                        invocation -> {
                            TenantScope.requireMatches(invocation.getArgument(1));
                            return List.of(terminal);
                        });

        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            var events =
                    TenantScope.withTenant(
                            new TenantId(7),
                            () ->
                                    controller
                                            .generationEvents("gen-follow", 0, true, 1000, null)
                                            .collectList()
                                            .block(Duration.ofSeconds(3)));

            assertEquals(1, events.size());
            assertEquals(AiRunEventType.RUN_COMPLETED, events.get(0).data().type());
        }
    }

    @Test
    void cancelPropagatesConflictWhenExecutionIsStillRunning() {
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AgentRuntime agents = mock(AgentRuntime.class);
        AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), agents);
        AiRun run = run("run-1", null, "exec-1");
        when(runtime.requireRun("run-1", new TenantId(7), 9)).thenReturn(run);
        doThrow(new IllegalStateException("execution changed state"))
                .when(agents).cancel(ACTOR, "exec-1");
        when(agents.getStatus(ACTOR, "exec-1"))
                .thenReturn(com.shiyu.ai.agent.implementation.execution.ExecutionStatus.RUNNING);

        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(ACTOR);
            assertThrows(IllegalStateException.class, () -> controller.cancel("run-1"));
            verify(runtime, never()).finish(eq("run-1"), any(), anyLong(), any(), any());
        }
    }

    @Test
    void cancelReturnsThePersistedTerminalRunWhenAgentFinishesConcurrently() {
        for (var terminalStatus : List.of(
                com.shiyu.ai.agent.implementation.execution.ExecutionStatus.COMPLETED,
                com.shiyu.ai.agent.implementation.execution.ExecutionStatus.FAILED,
                com.shiyu.ai.agent.implementation.execution.ExecutionStatus.CANCELLED)) {
            AiRuntimeService runtime = mock(AiRuntimeService.class);
            AgentRuntime agents = mock(AgentRuntime.class);
            AiRuntimeController controller = new AiRuntimeController(runtime, mock(AiAppService.class), agents);
            AiRun running = mock(AiRun.class);
            AiRun terminal = mock(AiRun.class);
            when(running.id()).thenReturn("run-1");
            when(running.status()).thenReturn(AiRunStatus.RUNNING);
            when(running.executionId()).thenReturn("exec-1");
            when(runtime.requireRun("run-1", new TenantId(7), 9))
                    .thenReturn(running, terminal);
            doThrow(new IllegalStateException("execution changed state"))
                    .when(agents).cancel(ACTOR, "exec-1");
            when(agents.getStatus(ACTOR, "exec-1")).thenReturn(terminalStatus);

            try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
                ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
                ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
                ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(ACTOR);
                assertSame(terminal, controller.cancel("run-1").getData());
            }
            verify(runtime, never()).finish(eq("run-1"), any(), anyLong(), any(), any());
        }
    }

    @Test
    void cancellingAnAlreadyTerminalRunDoesNotTouchTheAgentExecution() {
        for (AiRunStatus status : List.of(
                AiRunStatus.COMPLETED, AiRunStatus.FAILED, AiRunStatus.CANCELLED)) {
            AiRuntimeService runtime = mock(AiRuntimeService.class);
            AgentRuntime agents = mock(AgentRuntime.class);
            AiRun terminal = mock(AiRun.class);
            when(terminal.status()).thenReturn(status);
            when(runtime.requireRun("run-1", new TenantId(7), 9)).thenReturn(terminal);
            try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
                ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
                ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
                assertSame(terminal,
                        new AiRuntimeController(runtime, mock(AiAppService.class), agents).cancel("run-1").getData());
            }
            verifyNoInteractions(agents);
            verify(runtime, never()).finish(eq("run-1"), any(), anyLong(), any(), any());
        }
    }

    @Test
    void cancellingARunWithoutAnAgentExecutionFinishesItsOwnRuntimeRecord() {
        for (String executionId : new String[] {null, ""}) {
            AiRuntimeService runtime = mock(AiRuntimeService.class);
            AgentRuntime agents = mock(AgentRuntime.class);
            AiRun running = mock(AiRun.class);
            AiRun cancelled = mock(AiRun.class);
            when(running.id()).thenReturn("run-1");
            when(running.status()).thenReturn(AiRunStatus.RUNNING);
            when(running.executionId()).thenReturn(executionId);
            when(runtime.requireRun("run-1", new TenantId(7), 9)).thenReturn(running);
            when(runtime.finish("run-1", new TenantId(7), 9, AiRunStatus.CANCELLED,
                    "CLIENT_CANCELLED")).thenReturn(cancelled);

            try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
                ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
                ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
                assertSame(cancelled,
                        new AiRuntimeController(runtime, mock(AiAppService.class), agents).cancel("run-1").getData());
            }
            verifyNoInteractions(agents);
            verify(runtime).finish("run-1", new TenantId(7), 9, AiRunStatus.CANCELLED,
                    "CLIENT_CANCELLED");
        }
    }

    private static AiRun run(String id, String generation, String execution) {
        return new AiRun(
                id,
                new TenantId(7),
                new UserId(9),
                "app",
                "v1",
                AiRunSource.API,
                "src",
                null,
                "trace",
                "conv",
                generation,
                execution,
                "model",
                "hash",
                AiRunStatus.RUNNING,
                2,
                3,
                true,
                null,
                Instant.now(),
                null,
                null,
                1,
                0);
    }
}

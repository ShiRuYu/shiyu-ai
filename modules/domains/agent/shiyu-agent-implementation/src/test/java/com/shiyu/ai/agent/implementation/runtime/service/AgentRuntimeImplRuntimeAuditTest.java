package com.shiyu.ai.agent.implementation.runtime.service;
import com.shiyu.ai.agent.implementation.runtime.service.AgentRuntimeImpl;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.AgentVersion;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunSource;
import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.agent.implementation.cache.AgentCacheManager;
import com.shiyu.ai.agent.implementation.cache.AgentLoader;
import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.agent.implementation.graph.Graph;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.port.repository.AgentCheckpointRepository;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证应用执行准入并完成持久化运行记录，准入或启动事件失败时 fail-closed 且不留运行中执行。
 */
class AgentRuntimeImplRuntimeAuditTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(9L), new UserId(7L), false);

    @Test
    void admitsAndFinishesDurableRuntimeRunForAppExecution() {
        AgentExecutionRepository executions = mock(AgentExecutionRepository.class);
        when(executions.selectByExecutionId(any(TenantId.class), any(String.class)))
                .thenReturn(null);
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AiRun run = run();
        when(runtime.startRun(any(), any(AiRunSource.class), any(String.class), any(), any()))
                .thenReturn(run);
        when(runtime.requireRun("run-1", ACTOR.tenantId(), ACTOR.userId().value()))
                .thenReturn(run);
        when(runtime.finish("run-1", ACTOR.tenantId(), ACTOR.userId().value(),
                AiRunStatus.COMPLETED, null, null)).thenReturn(run.transition(AiRunStatus.COMPLETED));
        AgentRuntimeImpl service = newRuntime(executions, runtime);

        assertEquals(
                com.shiyu.ai.agent.implementation.execution.ExecutionStatus.COMPLETED,
                service.execute(ACTOR, "agent-1", Map.of("__appId", "app-1", "message", "hello"))
                        .getStatus());
        verify(runtime)
                .append(
                        run,
                        com.shiyu.ai.agent.contract.runtime.AiRunEventType.MODEL_STARTED,
                        "{\"platform\":\"default\"}",
                        true);
        verify(runtime).finish("run-1", new TenantId(9L), 7L, AiRunStatus.COMPLETED, null, null);
    }

    @Test
    void failsClosedWhenAppRuntimeAdmissionFails() {
        AgentExecutionRepository executions = mock(AgentExecutionRepository.class);
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        doThrow(new IllegalStateException("runtime unavailable"))
                .when(runtime)
                .startRun(any(), any(AiRunSource.class), any(String.class), any(), any());
        AgentRuntimeImpl service = newRuntime(executions, runtime);

        assertThrows(
                IllegalStateException.class,
                () -> service.execute(ACTOR, "agent-1", Map.of("__appId", "app-1")));
    }

    @Test
    void failedRuntimeAdmissionLeavesNoRunningExecutionForSyncOrStream() {
        for (boolean streaming : List.of(false, true)) {
            AgentExecutionRepository executions = mock(AgentExecutionRepository.class);
            AtomicReference<String> executionId = new AtomicReference<>();
            doAnswer(invocation -> {
                com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO saved =
                        invocation.getArgument(1);
                executionId.set(saved.getExecutionId());
                return null;
            }).when(executions).insert(any(TenantId.class), any());
            AiRuntimeService runtime = mock(AiRuntimeService.class);
            doThrow(new IllegalStateException("runtime unavailable"))
                    .when(runtime).startRun(any(), any(AiRunSource.class), anyString(),
                            nullable(String.class), anyString());
            AgentRuntimeImpl service = newRuntime(executions, runtime);

            assertThrows(IllegalStateException.class, () -> {
                if (streaming) {
                    service.executeStream(ACTOR, "agent-1", Map.of("__appId", "app-1"))
                            .collectList()
                            .block();
                } else {
                    service.execute(ACTOR, "agent-1", Map.of("__appId", "app-1"));
                }
            });

            verify(executions).insert(eq(ACTOR.tenantId()), argThat(saved ->
                    executionId.get().equals(saved.getExecutionId())
                            && Integer.valueOf(2).equals(saved.getStatus())));
            assertNull(service.getStatus(ACTOR, executionId.get()));
        }
    }

    @Test
    void failedStartedEventPublicationFinishesAdmittedRunAndClearsExecution() {
        AgentExecutionRepository executions = mock(AgentExecutionRepository.class);
        AtomicReference<String> executionId = new AtomicReference<>();
        doAnswer(invocation -> {
            com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO saved =
                    invocation.getArgument(1);
            executionId.set(saved.getExecutionId());
            return null;
        }).when(executions).insert(any(TenantId.class), any());
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AiRun run = run();
        when(runtime.startRun(any(), any(AiRunSource.class), anyString(),
                nullable(String.class), anyString())).thenReturn(run);
        when(runtime.requireRun("run-1", ACTOR.tenantId(), ACTOR.userId().value()))
                .thenReturn(run);
        when(runtime.finish("run-1", ACTOR.tenantId(), ACTOR.userId().value(),
                AiRunStatus.FAILED, "AGENT_EXECUTION_FAILED"))
                .thenReturn(run.transition(AiRunStatus.FAILED));
        DomainEventPublisher publisher = mock(DomainEventPublisher.class);
        doThrow(new IllegalStateException("event bus unavailable"))
                .when(publisher).publish(argThat(envelope -> envelope != null && envelope.event() instanceof AgentExecutionStartedEvent));
        AgentRuntimeImpl service = newRuntime(executions, runtime, publisher);

        assertThrows(IllegalStateException.class, () ->
                service.execute(ACTOR, "agent-1", Map.of("__appId", "app-1")));

        verify(executions).insert(eq(ACTOR.tenantId()), argThat(saved ->
                executionId.get().equals(saved.getExecutionId())
                        && Integer.valueOf(2).equals(saved.getStatus())));
        verify(runtime).finish("run-1", ACTOR.tenantId(), ACTOR.userId().value(),
                AiRunStatus.FAILED, "AGENT_EXECUTION_FAILED");
        assertNull(service.getStatus(ACTOR, executionId.get()));
    }

    @Test
    void keepsLegacyAgentExecutionTraceOptionalButDoesNotHideFinishFailure() {
        AgentExecutionRepository executions = mock(AgentExecutionRepository.class);
        when(executions.selectByExecutionId(any(TenantId.class), any(String.class)))
                .thenReturn(null);
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        doThrow(new IllegalStateException("runtime unavailable"))
                .when(runtime)
                .startRun(any(), any(AiRunSource.class), any(String.class), any(), any());
        AgentRuntimeImpl service = newRuntime(executions, runtime);

        assertEquals(
                com.shiyu.ai.agent.implementation.execution.ExecutionStatus.COMPLETED,
                service.execute(ACTOR, "agent-1", Map.of("message", "legacy")).getStatus());

        AiRun run = run();
        when(runtime.startRun(any(), any(AiRunSource.class), any(String.class), any(), any()))
                .thenReturn(run);
        doThrow(new IllegalStateException("finish unavailable"))
                .when(runtime)
                .finish(
                        anyString(),
                        any(TenantId.class),
                        anyLong(),
                        any(AiRunStatus.class),
                        nullable(String.class));
        assertEquals(
                com.shiyu.ai.agent.implementation.execution.ExecutionStatus.COMPLETED,
                service.execute(ACTOR, "agent-1", Map.of("__appId", "app-2")).getStatus());
    }

    private AgentRuntimeImpl newRuntime(
            AgentExecutionRepository executions, AiRuntimeService runtime) {
        return newRuntime(executions, runtime, mock(DomainEventPublisher.class));
    }

    private AgentRuntimeImpl newRuntime(
            AgentExecutionRepository executions, AiRuntimeService runtime,
            DomainEventPublisher publisher) {
        when(executions.updateCheckpointIfStatus(
                        any(TenantId.class), anyString(), anyString(), anyInt()))
                .thenReturn(1);
        AgentCacheManager cache =
                new AgentCacheManager(mock(AgentAdminRepository.class), mock(AgentLoader.class));
        BaseNode node =
                new BaseNode(
                        NodeConfig.builder()
                                .nodeId("node")
                                .nodeName("node")
                                .nodeType(NodeType.DEFAULT)
                                .timeout(0L)
                                .build()) {
                    @Override
                    protected NodeOutput doExecute(NodeInput input) {
                        NodeOutput output = new NodeOutput();
                        output.setSuccess(true);
                        output.addData("ok", true);
                        return output;
                    }
                };
        Graph graph =
                Graph.builder()
                        .name("audit")
                        .startNode("node")
                        .endNode("node")
                        .nodes(Map.of("node", node))
                        .edges(Map.of())
                        .conditionalEdges(Map.of())
                        .build();
        AgentVersion version = AgentVersion.builder().versionNumber("v1").graph(graph).build();
        AgentDefinition definition =
                AgentDefinition.builder().agentId("agent-1").currentVersion("v1").build();
        definition.addVersion(version);
        cache.putSystem(definition);
        return new AgentRuntimeImpl(
                cache,
                mock(AgentLoader.class),
                executions,
                mock(AgentCheckpointRepository.class),
                publisher,
                runtime);
    }

    private AiRun run() {
        return new AiRun(
                "run-1",
                new TenantId(9L),
                new UserId(7L),
                "app-1",
                null,
                AiRunSource.AGENT,
                "agent-1",
                null,
                null,
                null,
                null,
                "execution",
                "model",
                "prompt",
                AiRunStatus.RUNNING,
                0,
                0,
                true,
                null,
                Instant.now(),
                null,
                null,
                1L);
    }
}

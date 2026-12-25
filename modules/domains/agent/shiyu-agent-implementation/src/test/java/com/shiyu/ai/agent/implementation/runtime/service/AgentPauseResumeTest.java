package com.shiyu.ai.agent.implementation.runtime.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.AgentVersion;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.cache.AgentCacheManager;
import com.shiyu.ai.agent.implementation.cache.AgentLoader;
import com.shiyu.ai.agent.implementation.domain.model.AgentCheckpointBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.graph.Graph;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.port.repository.AgentCheckpointRepository;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证人工暂停真正停下图执行：节点边界停止、检查点落库、恢复不重跑已完成节点。
 */
class AgentPauseResumeTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7), new UserId(9), false);

    @Test
    void syncPauseStopsAtNodeBoundaryAndResumeDoesNotReplayCompletedNode() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", false);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(first.entered.await(5, TimeUnit.SECONDS), "first node should start");
            String executionId = harness.awaitExecutionId();

            runtime.pause(ACTOR, executionId);
            assertEquals(ExecutionStatus.PAUSED, runtime.getStatus(ACTOR, executionId));
            first.release.countDown();

            Execution paused = running.get(5, TimeUnit.SECONDS);
            assertEquals(ExecutionStatus.PAUSED, paused.getStatus(),
                    "pause must stop the flow instead of blocking the worker");
            assertEquals(1, first.calls.get());
            assertEquals(0, second.calls.get(), "second node must not run after pause");
            assertEquals("a", harness.latestCheckpoint().getNodeId());
            assertEquals(3, harness.storedExecution().getStatus());

            Execution resumed = runtime.resume(ACTOR, executionId);
            assertEquals(ExecutionStatus.COMPLETED, resumed.getStatus());
            assertEquals(1, first.calls.get(), "completed node must not replay on resume");
            assertEquals(1, second.calls.get());
        } finally {
            first.release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void pauseBeforeFirstNodeResumesFromInitialCheckpoint() throws Exception {
        CountingNode node = new CountingNode("a", false);
        Graph graph = Graph.builder().name("initial-pause")
                .startNode("a").endNode("a")
                .nodes(Map.of("a", node)).edges(Map.of()).conditionalEdges(Map.of())
                .build();
        Harness harness = new Harness(graph);
        CountDownLatch startedEntered = new CountDownLatch(1);
        CountDownLatch releaseStarted = new CountDownLatch(1);
        AtomicReference<String> executionId = new AtomicReference<>();
        DomainEventPublisher publisher = mock(DomainEventPublisher.class);
        doAnswer(invocation -> {
            AgentExecutionStartedEvent event =
                    (AgentExecutionStartedEvent)
                            ((com.shiyu.ai.kernel.event.DomainEventEnvelope<?>)
                                            invocation.getArgument(0))
                                    .event();
            executionId.set(event.getExecutionId());
            startedEntered.countDown();
            releaseStarted.await(5, TimeUnit.SECONDS);
            return null;
        }).when(publisher).publish(argThat(envelope -> envelope != null && envelope.event() instanceof AgentExecutionStartedEvent));
        AgentRuntimeImpl runtime = harness.runtime(publisher);

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(startedEntered.await(5, TimeUnit.SECONDS));
            runtime.pause(ACTOR, executionId.get());
            releaseStarted.countDown();

            Execution paused = running.get(5, TimeUnit.SECONDS);
            assertEquals(ExecutionStatus.PAUSED, paused.getStatus());
            assertEquals(0, node.calls.get(), "first node must not run after pause");
            assertTrue(harness.hasCheckpoint("__agent_initial__"),
                    "initial checkpoint must be persisted before invoke");

            Execution resumed = runtime.resume(ACTOR, executionId.get());
            assertEquals(ExecutionStatus.COMPLETED, resumed.getStatus());
            assertEquals(1, node.calls.get());
        } finally {
            releaseStarted.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void streamPauseEmitsPausedAndClosesThenResumeCompletes() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", false);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));
        CountDownLatch terminal = new CountDownLatch(1);
        List<Map<String, Object>> events = new CopyOnWriteArrayList<>();

        var disposable = runtime.executeStream(ACTOR, "agent-1", Map.of("message", "hello"))
                .subscribe(events::add, error -> terminal.countDown(), terminal::countDown);
        try {
            assertTrue(first.entered.await(5, TimeUnit.SECONDS), "first node should start");
            String executionId = harness.awaitExecutionId();
            runtime.pause(ACTOR, executionId);
            first.release.countDown();

            assertTrue(terminal.await(5, TimeUnit.SECONDS),
                    "paused stream should close instead of hanging");
            assertEquals("PAUSED", events.getLast().get("status"));
            assertTrue(events.stream().noneMatch(
                    event -> "COMPLETED".equals(event.get("status"))));
            assertEquals(0, second.calls.get());

            Execution resumed = runtime.resume(ACTOR, executionId);
            assertEquals(ExecutionStatus.COMPLETED, resumed.getStatus());
            assertEquals(1, first.calls.get(), "completed node must not replay on resume");
            assertEquals(1, second.calls.get());
        } finally {
            first.release.countDown();
            disposable.dispose();
        }
    }

    @Test
    void quickPauseResumeContinuesInPlaceWithoutRestartingGraph() throws Exception {
        CountingNode node = new CountingNode("a", true);
        Graph graph = Graph.builder().name("quick-resume")
                .startNode("a").endNode("a")
                .nodes(Map.of("a", node)).edges(Map.of()).conditionalEdges(Map.of())
                .build();
        Harness harness = new Harness(graph);
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(node.entered.await(5, TimeUnit.SECONDS));
            String executionId = harness.awaitExecutionId();

            runtime.pause(ACTOR, executionId);
            Execution resumed = runtime.resume(ACTOR, executionId);
            assertEquals(ExecutionStatus.RUNNING, resumed.getStatus(),
                    "worker still in node: resume continues in place");

            node.release.countDown();
            assertEquals(ExecutionStatus.COMPLETED,
                    running.get(5, TimeUnit.SECONDS).getStatus());
            assertEquals(1, node.calls.get());
        } finally {
            node.release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void pausedExecutionResumesFromDatabaseWithFreshRuntime() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", false);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(first.entered.await(5, TimeUnit.SECONDS));
            String executionId = harness.awaitExecutionId();
            runtime.pause(ACTOR, executionId);
            first.release.countDown();
            assertEquals(ExecutionStatus.PAUSED,
                    running.get(5, TimeUnit.SECONDS).getStatus());
        } finally {
            first.release.countDown();
            executor.shutdownNow();
        }

        // 新 runtime 实例没有内存中的活跃执行，只能从库里重建并按检查点续跑
        AgentRuntimeImpl restarted = harness.runtime(mock(DomainEventPublisher.class));
        Execution resumed = restarted.resume(ACTOR, harness.storedExecution().getExecutionId());
        assertEquals(ExecutionStatus.COMPLETED, resumed.getStatus());
        assertEquals(1, first.calls.get(), "completed node must not replay after restart");
        assertEquals(1, second.calls.get());
    }

    @Test
    void concurrentResumeClaimsOnlyOnce() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", true);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));

        var executor = Executors.newFixedThreadPool(3);
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(first.entered.await(5, TimeUnit.SECONDS));
            String executionId = harness.awaitExecutionId();
            runtime.pause(ACTOR, executionId);
            first.release.countDown();
            assertEquals(ExecutionStatus.PAUSED,
                    running.get(5, TimeUnit.SECONDS).getStatus());

            CountDownLatch startTogether = new CountDownLatch(1);
            Future<Object> resumeOne = executor.submit(() -> {
                startTogether.await();
                try {
                    return (Object) runtime.resume(ACTOR, executionId);
                } catch (IllegalStateException rejected) {
                    return rejected;
                }
            });
            Future<Object> resumeTwo = executor.submit(() -> {
                startTogether.await();
                try {
                    return (Object) runtime.resume(ACTOR, executionId);
                } catch (IllegalStateException rejected) {
                    return rejected;
                }
            });
            startTogether.countDown();
            // 并行跑全模块时线程调度可能延迟，放宽等待避免时序误报；语义断言不变。
            assertTrue(second.entered.await(15, TimeUnit.SECONDS),
                    "winning resume should reach second node");
            // 输家应在赢家还堵在第二节点时就被抢占校验拒绝
            Object firstResult = null;
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline
                    && !resumeOne.isDone() && !resumeTwo.isDone()) {
                Thread.sleep(10);
            }
            assertTrue(resumeOne.isDone() || resumeTwo.isDone(),
                    "losing resume should be rejected while winner is still running");
            second.release.countDown();
            Object resultOne = resumeOne.get(5, TimeUnit.SECONDS);
            Object resultTwo = resumeTwo.get(5, TimeUnit.SECONDS);
            firstResult = resultOne instanceof Execution ? resultOne : resultTwo;
            Object loser = resultOne instanceof Execution ? resultTwo : resultOne;
            assertEquals(ExecutionStatus.COMPLETED, ((Execution) firstResult).getStatus());
            assertTrue(loser instanceof IllegalStateException,
                    "exactly one resume may claim the paused execution");
            assertEquals(1, second.calls.get(), "second node must run exactly once");
        } finally {
            first.release.countDown();
            second.release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void resumeWithinRetentionReusesMemoryInstance() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", false);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(first.entered.await(5, TimeUnit.SECONDS));
            String executionId = harness.awaitExecutionId();
            runtime.pause(ACTOR, executionId);
            first.release.countDown();

            Execution paused = running.get(5, TimeUnit.SECONDS);
            assertEquals(ExecutionStatus.PAUSED, paused.getStatus());

            Execution resumed = runtime.resume(ACTOR, executionId);
            assertSame(paused, resumed,
                    "within retention TTL resume must reuse the in-memory instance");
            assertEquals(ExecutionStatus.COMPLETED, resumed.getStatus());
            assertEquals(1, first.calls.get(), "completed node must not replay on resume");
            assertEquals(1, second.calls.get());
        } finally {
            first.release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void resumeAfterRetentionExpiryReloadsFromDatabase() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", false);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(
                mock(DomainEventPublisher.class), Duration.ofMillis(50), 1000);

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(first.entered.await(5, TimeUnit.SECONDS));
            String executionId = harness.awaitExecutionId();
            runtime.pause(ACTOR, executionId);
            first.release.countDown();

            Execution paused = running.get(5, TimeUnit.SECONDS);
            assertEquals(ExecutionStatus.PAUSED, paused.getStatus());
            // 等保留区过期：内存副本被丢弃，库里状态与检查点不动
            Thread.sleep(300);
            assertEquals(3, harness.storedExecution().getStatus(),
                    "expiry must not change the persisted paused state");

            Execution resumed = runtime.resume(ACTOR, executionId);
            assertNotSame(paused, resumed,
                    "after expiry resume must rebuild the execution from the database");
            assertEquals(ExecutionStatus.COMPLETED, resumed.getStatus());
            assertEquals(1, first.calls.get(), "completed node must not replay on resume");
            assertEquals(1, second.calls.get());
        } finally {
            first.release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void resumeRefusedWhenDatabaseShowsResumedElsewhere() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", false);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(first.entered.await(5, TimeUnit.SECONDS));
            String executionId = harness.awaitExecutionId();
            runtime.pause(ACTOR, executionId);
            first.release.countDown();
            assertEquals(ExecutionStatus.PAUSED,
                    running.get(5, TimeUnit.SECONDS).getStatus());

            // 模拟其他实例已恢复续跑：库里回到 RUNNING，本地保留副本必须让位
            harness.storedExecution().setStatus(0);

            assertThrows(IllegalStateException.class,
                    () -> runtime.resume(ACTOR, executionId),
                    "database is authoritative over the retained memory copy");
            assertEquals(0, second.calls.get(), "refused resume must not run nodes");
        } finally {
            first.release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void cancelRetainedPausedExecutionRemovesItImmediately() throws Exception {
        CountingNode first = new CountingNode("a", true);
        CountingNode second = new CountingNode("b", false);
        Harness harness = new Harness(twoNodeGraph(first, second));
        AgentRuntimeImpl runtime = harness.runtime(mock(DomainEventPublisher.class));

        var executor = Executors.newSingleThreadExecutor();
        try {
            Future<Execution> running = executor.submit(
                    () -> runtime.execute(ACTOR, "agent-1", Map.of("message", "hello")));
            assertTrue(first.entered.await(5, TimeUnit.SECONDS));
            String executionId = harness.awaitExecutionId();
            runtime.pause(ACTOR, executionId);
            first.release.countDown();
            assertEquals(ExecutionStatus.PAUSED,
                    running.get(5, TimeUnit.SECONDS).getStatus());

            Execution cancelled = runtime.cancel(ACTOR, executionId);
            assertEquals(ExecutionStatus.CANCELLED, cancelled.getStatus());
            assertEquals(ExecutionStatus.CANCELLED, runtime.getStatus(ACTOR, executionId));
            assertThrows(IllegalStateException.class,
                    () -> runtime.resume(ACTOR, executionId),
                    "cancelled retained execution must not be resumable");
            assertEquals(0, second.calls.get());
        } finally {
            first.release.countDown();
            executor.shutdownNow();
        }
    }

    private static Graph twoNodeGraph(CountingNode first, CountingNode second) {
        return Graph.builder().name("pause-resume")
                .startNode("a").endNode("b")
                .nodes(Map.of("a", first, "b", second))
                .edges(Map.of("a", List.of("b")))
                .conditionalEdges(Map.of())
                .build();
    }

    /** 计数节点，可选在执行中阻塞等待放行。 */
    private static final class CountingNode extends BaseNode {
        private final String nodeId;
        private final AtomicInteger calls = new AtomicInteger();
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final boolean blocking;

        private CountingNode(String nodeId, boolean blocking) {
            super(NodeConfig.builder().nodeId(nodeId).nodeName(nodeId)
                    .nodeType(NodeType.DEFAULT).timeout(0L).build());
            this.nodeId = nodeId;
            this.blocking = blocking;
        }

        @Override
        public NodeOutput doExecute(NodeInput input) throws Exception {
            calls.incrementAndGet();
            entered.countDown();
            if (blocking) release.await();
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.addData("step", nodeId);
            return output;
        }

        @Override
        public List<NodeInputParam> getRequiredInputs() {
            return List.of();
        }
    }

    /**
     * 带 CAS 语义的内存仓储替身：执行记录与检查点都真实存取，
     * 使暂停落库、检查点指针推进和恢复抢占都走真实路径。
     */
    private static final class Harness {
        private final Graph graph;
        private final AgentExecutionRepository executions =
                mock(AgentExecutionRepository.class);
        private final AgentCheckpointRepository checkpoints =
                mock(AgentCheckpointRepository.class);
        private final List<AgentExecutionBO> storedExecutions = new CopyOnWriteArrayList<>();
        private final List<AgentCheckpointBO> storedCheckpoints = new CopyOnWriteArrayList<>();
        private final CountDownLatch inserted = new CountDownLatch(1);
        private final Object lock = new Object();

        private Harness(Graph graph) {
            this.graph = graph;
            doAnswer(invocation -> {
                storedExecutions.add(invocation.getArgument(1));
                inserted.countDown();
                return null;
            }).when(executions).insert(any(TenantId.class), any(AgentExecutionBO.class));
            when(executions.selectByExecutionId(any(TenantId.class), anyString()))
                    .thenAnswer(invocation -> storedExecutions.stream()
                            .filter(bo -> invocation.getArgument(1).equals(bo.getExecutionId()))
                            .findFirst().orElse(null));
            doAnswer(invocation -> {
                synchronized (lock) {
                    AgentExecutionBO update = invocation.getArgument(1);
                    AgentExecutionBO current = storedExecutions.stream()
                            .filter(bo -> update.getExecutionId().equals(bo.getExecutionId()))
                            .findFirst().orElse(null);
                    if (current == null || !java.util.Objects.equals(
                            current.getStatus(), invocation.getArgument(2))) return 0;
                    copyState(update, current);
                    return 1;
                }
            }).when(executions).updateIfStatus(
                    any(TenantId.class), any(AgentExecutionBO.class), anyInt());
            doAnswer(invocation -> {
                synchronized (lock) {
                    AgentExecutionBO current = storedExecutions.stream()
                            .filter(bo -> invocation.getArgument(1).equals(bo.getExecutionId()))
                            .findFirst().orElse(null);
                    if (current == null || !java.util.Objects.equals(
                            current.getStatus(), invocation.getArgument(3))) return 0;
                    current.setLastCheckpointId(invocation.getArgument(2));
                    return 1;
                }
            }).when(executions).updateCheckpointIfStatus(
                    any(TenantId.class), anyString(), anyString(), anyInt());
            doAnswer(invocation -> {
                synchronized (lock) {
                    AgentExecutionBO current = storedExecutions.stream()
                            .filter(bo -> invocation.getArgument(1).equals(bo.getExecutionId()))
                            .findFirst().orElse(null);
                    String expectedCheckpoint = invocation.getArgument(2);
                    if (current == null || !Integer.valueOf(3).equals(current.getStatus())
                            || !java.util.Objects.equals(
                                    current.getLastCheckpointId(), expectedCheckpoint)) {
                        return false;
                    }
                    current.setStatus(0);
                    return true;
                }
            }).when(executions).claimPausedForResume(
                    any(TenantId.class), anyString(), nullable(String.class));

            doAnswer(invocation -> {
                AgentCheckpointBO checkpoint = invocation.getArgument(1);
                checkpoint.setTenantId(ACTOR.tenantId().value());
                storedCheckpoints.add(checkpoint);
                return null;
            }).when(checkpoints).insert(any(TenantId.class), any(AgentCheckpointBO.class));
            when(checkpoints.selectLatestByExecutionId(any(TenantId.class), anyString()))
                    .thenAnswer(invocation -> storedCheckpoints.stream()
                            .filter(bo -> invocation.getArgument(1).equals(bo.getExecutionId()))
                            .reduce((earlier, later) -> later).orElse(null));
            when(checkpoints.listByExecutionId(any(TenantId.class), anyString()))
                    .thenAnswer(invocation -> storedCheckpoints.stream()
                            .filter(bo -> invocation.getArgument(1).equals(bo.getExecutionId()))
                            .toList());
            doAnswer(invocation -> {
                storedCheckpoints.removeIf(
                        bo -> invocation.getArgument(1).equals(bo.getExecutionId()));
                return null;
            }).when(checkpoints).deleteByExecutionId(any(TenantId.class), anyString());
        }

        private AgentRuntimeImpl runtime(DomainEventPublisher publisher) {
            return runtime(publisher, null, 1000);
        }

        private AgentRuntimeImpl runtime(
                DomainDomainEventPublisher publisher, Duration pausedRetention, long pausedRetentionMax) {
            AgentCacheManager cacheManager = new AgentCacheManager(
                    mock(AgentAdminRepository.class), mock(AgentLoader.class));
            AgentVersion version = AgentVersion.builder()
                    .versionNumber("v1").graph(graph).build();
            AgentDefinition definition = AgentDefinition.builder()
                    .agentId("agent-1").currentVersion("v1").build();
            definition.addVersion(version);
            cacheManager.putSystem(definition);
            return new AgentRuntimeImpl(cacheManager, mock(AgentLoader.class),
                    executions, checkpoints, publisher, null, null, null,
                    pausedRetention, pausedRetentionMax);
        }

        private String awaitExecutionId() throws Exception {
            assertTrue(inserted.await(5, TimeUnit.SECONDS),
                    "execution should be persisted on start");
            return storedExecutions.getFirst().getExecutionId();
        }

        private AgentExecutionBO storedExecution() {
            return storedExecutions.getFirst();
        }

        private AgentCheckpointBO latestCheckpoint() {
            return storedCheckpoints.getLast();
        }

        private boolean hasCheckpoint(String nodeId) {
            return storedCheckpoints.stream()
                    .anyMatch(bo -> nodeId.equals(bo.getNodeId()));
        }

        private static void copyState(AgentExecutionBO source, AgentExecutionBO target) {
            target.setStatus(source.getStatus());
            target.setSessionId(source.getSessionId());
            target.setLastCheckpointId(source.getLastCheckpointId());
            target.setInputData(source.getInputData());
            target.setOutputData(source.getOutputData());
            target.setErrorMessage(source.getErrorMessage());
            target.setStartTime(source.getStartTime());
            target.setEndTime(source.getEndTime());
            target.setDurationMs(source.getDurationMs());
        }
    }
}

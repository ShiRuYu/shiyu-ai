package com.shiyu.ai.agent.implementation.runtime.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.github.benmanes.caffeine.cache.Ticker;
import com.shiyu.ai.agent.implementation.checkpoint.CheckpointStore;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 验证暂停执行的内存 TTL 保留：期内复用同一实例，过期/淘汰只丢副本，
 * 终态立即移除，运行中登记不受 TTL 影响。
 */
class AgentRuntimeStateStoreRetentionTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7), new UserId(9), false);

    /** 可手动推进的假时钟，TTL 测试不必真等保留时长。 */
    private static final class FakeTicker implements Ticker {
        private final AtomicLong nanos = new AtomicLong();

        @Override
        public long read() {
            return nanos.get();
        }

        void advance(Duration duration) {
            nanos.addAndGet(duration.toNanos());
        }
    }

    private static Execution pausedExecution() {
        Execution execution = new Execution("agent-1", "v1", Map.of("tenantId", 7L));
        execution.start();
        execution.pause();
        return execution;
    }

    @Test
    void pausedExecutionIsRetainedAndReusedWithinTtl() {
        FakeTicker ticker = new FakeTicker();
        AgentRuntimeStateStore store = new AgentRuntimeStateStore(
                mock(AgentExecutionRepository.class), mock(CheckpointStore.class),
                Duration.ofMinutes(30), 1000, ticker);
        Execution paused = pausedExecution();
        store.put(paused);

        store.cleanup(ACTOR, paused);

        assertSame(paused, store.active(paused.getExecutionId()),
                "paused instance must stay in memory within the retention TTL");
        ticker.advance(Duration.ofMinutes(29));
        store.cleanUpRetention();
        assertSame(paused, store.active(paused.getExecutionId()));
    }

    @Test
    void retentionExpiryDropsOnlyTheMemoryCopy() {
        FakeTicker ticker = new FakeTicker();
        CheckpointStore checkpoints = mock(CheckpointStore.class);
        AgentRuntimeStateStore store = new AgentRuntimeStateStore(
                mock(AgentExecutionRepository.class), checkpoints,
                Duration.ofMinutes(30), 1000, ticker);
        Execution paused = pausedExecution();
        store.cleanup(ACTOR, paused);

        ticker.advance(Duration.ofMinutes(31));
        store.cleanUpRetention();

        assertNull(store.active(paused.getExecutionId()),
                "expired retention must drop the memory copy so resume reloads from DB");
        assertEquals(ExecutionStatus.PAUSED, paused.getStatus(),
                "expiry must not change the execution state itself");
        verify(checkpoints, never()).deleteByExecutionId(any(), any());
    }

    @Test
    void capacityLimitEvictsRetainedCopies() {
        FakeTicker ticker = new FakeTicker();
        AgentRuntimeStateStore store = new AgentRuntimeStateStore(
                mock(AgentExecutionRepository.class), mock(CheckpointStore.class),
                Duration.ofMinutes(30), 2, ticker);

        for (int i = 0; i < 5; i++) {
            store.cleanup(ACTOR, pausedExecution());
        }

        assertTrue(store.retainedCount() <= 2,
                "retention must stay within the configured capacity");
    }

    @Test
    void terminalCleanupRemovesRetainedCopyImmediately() {
        FakeTicker ticker = new FakeTicker();
        CheckpointStore checkpoints = mock(CheckpointStore.class);
        AgentRuntimeStateStore store = new AgentRuntimeStateStore(
                mock(AgentExecutionRepository.class), checkpoints,
                Duration.ofMinutes(30), 1000, ticker);
        Execution paused = pausedExecution();
        store.cleanup(ACTOR, paused);
        assertSame(paused, store.active(paused.getExecutionId()));

        paused.cancel();
        store.cleanup(ACTOR, paused);

        assertNull(store.active(paused.getExecutionId()),
                "cancelled execution must leave the registry immediately, not at TTL");
        verify(checkpoints).deleteByExecutionId(ACTOR.tenantId(), paused.getExecutionId());
    }

    @Test
    void runningRegistrationIsNotSubjectToRetentionTtl() {
        FakeTicker ticker = new FakeTicker();
        AgentRuntimeStateStore store = new AgentRuntimeStateStore(
                mock(AgentExecutionRepository.class), mock(CheckpointStore.class),
                Duration.ofMinutes(30), 1000, ticker);
        Execution paused = pausedExecution();
        store.cleanup(ACTOR, paused);

        // 恢复抢占后重新登记为运行中：长节点跑超过保留时长也不能被过期掉
        paused.resume();
        store.put(paused);
        ticker.advance(Duration.ofHours(2));
        store.cleanUpRetention();

        assertSame(paused, store.active(paused.getExecutionId()));
        assertEquals(0, store.retainedCount());
    }

    @Test
    void zeroRetentionDisablesMemoryCopy() {
        AgentRuntimeStateStore store = new AgentRuntimeStateStore(
                mock(AgentExecutionRepository.class), mock(CheckpointStore.class),
                Duration.ZERO, 1000, new FakeTicker());
        Execution paused = pausedExecution();

        store.cleanup(ACTOR, paused);

        assertNull(store.active(paused.getExecutionId()),
                "non-positive retention must keep phase-1 immediate removal");
    }

    @Test
    void evictOnlyRemovesTheSameInstance() {
        AgentRuntimeStateStore store = new AgentRuntimeStateStore(
                mock(AgentExecutionRepository.class), mock(CheckpointStore.class),
                Duration.ofMinutes(30), 1000, new FakeTicker());
        Execution paused = pausedExecution();
        store.cleanup(ACTOR, paused);
        Execution rebuilt = Execution.restore(
                paused.getExecutionId(), "agent-1", "v1", ExecutionStatus.PAUSED,
                Map.of("tenantId", 7L), null, null, 9L, null, null, null, null);

        store.evict(rebuilt);

        assertSame(paused, store.active(paused.getExecutionId()),
                "evicting a different instance must not drop the retained copy");
        store.evict(paused);
        assertNull(store.active(paused.getExecutionId()));
    }
}

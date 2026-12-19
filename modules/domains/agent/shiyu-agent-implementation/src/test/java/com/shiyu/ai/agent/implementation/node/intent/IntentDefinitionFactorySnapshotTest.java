package com.shiyu.ai.agent.implementation.node.intent;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 验证意图定义注册表的不可变快照语义：刷新与追加整体替换，读方永远看到完整一致的
 * 某一代数据，已返回的列表不被后续写入改动。
 */
class IntentDefinitionFactorySnapshotTest {

    @AfterEach
    void clearRegistry() {
        IntentDefinitionFactory.reloadFromDb(List.of());
    }

    @Test
    void registerAndReloadDoNotMutatePreviouslyReturnedLists() {
        IntentDefinitionFactory.reloadFromDb(List.of(definition("a-1"), definition("a-2")));
        List<IntentDefinition> before = IntentDefinitionFactory.getByCategory("agent-1", "TASK");
        assertEquals(2, before.size());
        assertThrows(
                UnsupportedOperationException.class,
                () -> before.add(IntentDefinition.builder().code("x").build()));

        IntentDefinitionFactory.register(
                "agent-1", "TASK", IntentDefinition.builder().code("a-3").build());
        assertEquals(2, before.size(), "已返回的列表不得被 register 改动");
        assertEquals(3, IntentDefinitionFactory.getByCategory("agent-1", "TASK").size());

        IntentDefinitionFactory.reloadFromDb(List.of(definition("b-1")));
        assertEquals(2, before.size(), "已返回的列表不得被 reload 改动");
        assertEquals(
                List.of("b-1"),
                IntentDefinitionFactory.getByCategory("agent-1", "TASK").stream()
                        .map(IntentDefinition::getCode)
                        .toList());
    }

    @Test
    void concurrentReadersAlwaysSeeOneCompleteGenerationDuringReload() throws Exception {
        List<IntentDefBO> generationA = generation("a", 40);
        List<IntentDefBO> generationB = generation("b", 25);
        IntentDefinitionFactory.reloadFromDb(generationA);

        int readers = 4;
        int reloads = 200;
        ExecutorService pool = Executors.newFixedThreadPool(readers + 1);
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<String> violations = new ConcurrentLinkedQueue<>();
        List<Future<?>> futures = new ArrayList<>();
        try {
            futures.add(
                    pool.submit(
                            () -> {
                                start.await();
                                for (int i = 0; i < reloads; i++) {
                                    IntentDefinitionFactory.reloadFromDb(
                                            i % 2 == 0 ? generationB : generationA);
                                }
                                return null;
                            }));
            for (int r = 0; r < readers; r++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    for (int i = 0; i < reloads * 20; i++) {
                                        List<IntentDefinition> defs =
                                                IntentDefinitionFactory.getByCategory(
                                                        "agent-1", "TASK");
                                        boolean allA =
                                                defs.size() == 40
                                                        && defs.stream()
                                                                .allMatch(
                                                                        d ->
                                                                                d.getCode()
                                                                                        .startsWith(
                                                                                                "a-"));
                                        boolean allB =
                                                defs.size() == 25
                                                        && defs.stream()
                                                                .allMatch(
                                                                        d ->
                                                                                d.getCode()
                                                                                        .startsWith(
                                                                                                "b-"));
                                        if (!allA && !allB) {
                                            violations.add(
                                                    "读到混合或残缺一代: size=" + defs.size());
                                            return null;
                                        }
                                    }
                                    return null;
                                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(violations.isEmpty(), () -> String.join("; ", violations));
    }

    private static List<IntentDefBO> generation(String prefix, int count) {
        List<IntentDefBO> defs = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            defs.add(definition(prefix + "-" + i));
        }
        return defs;
    }

    private static IntentDefBO definition(String code) {
        IntentDefBO value = new IntentDefBO();
        value.setCode(code);
        value.setAgentId("agent-1");
        value.setCategory("TASK");
        value.setTargetNode("task-node");
        value.setEnabled(true);
        value.setRequireSlotFilling(false);
        value.setPriority(50);
        return value;
    }
}

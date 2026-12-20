package com.shiyu.ai.agent.implementation.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** 验证节点超时执行走共享有界池：结果不变、超时仍打断、多节点共用同一池。 */
class BaseNodeExecutorTest {

    @Test
    void timedNodeRunsOnSharedPoolThreadAndReturnsResult() throws Exception {
        BaseNode node = new BaseNode(NodeConfig.builder().timeout(5000L).build()) {
            @Override
            protected NodeOutput doExecute(NodeInput input) {
                return NodeOutput.builder()
                        .success(true)
                        .data(Map.of("thread", Thread.currentThread().getName()))
                        .build();
            }
        };

        Object thread = node.apply(Map.of()).get("thread");

        assertTrue(
                String.valueOf(thread).startsWith("agent-node-"),
                "节点应在共享池线程执行，实际线程：" + thread);
    }

    @Test
    void timeoutInterruptsWorkerAndKeepsExceptionSemantics() throws Exception {
        AtomicBoolean interrupted = new AtomicBoolean();
        BaseNode node =
                new BaseNode(
                        NodeConfig.builder().nodeName("slow").timeout(100L).build()) {
                    @Override
                    protected NodeOutput doExecute(NodeInput input) throws Exception {
                        try {
                            Thread.sleep(10_000L);
                        } catch (InterruptedException e) {
                            interrupted.set(true);
                            throw e;
                        }
                        return NodeOutput.builder().success(true).build();
                    }
                };

        RuntimeException error = assertThrows(RuntimeException.class, () -> node.apply(Map.of()));

        assertTrue(
                error.getCause() != null
                        && String.valueOf(error.getCause().getMessage())
                                .contains("节点执行超时 (100ms): slow"),
                "超时异常类型与消息应保持不变，实际：" + error.getCause());
        long deadline = System.currentTimeMillis() + 2000L;
        while (!interrupted.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        assertTrue(interrupted.get(), "超时应通过 cancel(true) 打断工作线程");
    }

    @Test
    void callerInterruptPropagatesToWorkerThread() throws Exception {
        CountDownLatch workerStarted = new CountDownLatch(1);
        AtomicBoolean workerInterrupted = new AtomicBoolean();
        BaseNode node =
                new BaseNode(
                        NodeConfig.builder().nodeName("blocking").timeout(30_000L).build()) {
                    @Override
                    protected NodeOutput doExecute(NodeInput input) throws Exception {
                        workerStarted.countDown();
                        try {
                            Thread.sleep(10_000L);
                        } catch (InterruptedException e) {
                            workerInterrupted.set(true);
                            throw e;
                        }
                        return NodeOutput.builder().success(true).build();
                    }
                };

        Thread caller =
                new Thread(
                        () -> {
                            try {
                                node.apply(Map.of());
                            } catch (Exception expected) {
                                // 打断后 apply 抛错退出，属预期
                            }
                        });
        caller.start();
        assertTrue(workerStarted.await(5, TimeUnit.SECONDS), "节点工作线程应已进入执行");
        caller.interrupt();
        caller.join(5000L);

        assertTrue(!caller.isAlive(), "调用线程应在打断后退出");
        long deadline = System.currentTimeMillis() + 2000L;
        while (!workerInterrupted.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        assertTrue(workerInterrupted.get(), "取消/断开打断调用线程时应传播到节点工作线程");
    }

    @Test
    void unsuccessfulResultExceptionCarriesNodeIdentityAndReason() {
        BaseNode node =
                new BaseNode(
                        NodeConfig.builder()
                                .nodeId("intent-1")
                                .nodeName("意图识别")
                                .build()) {
                    @Override
                    protected NodeOutput doExecute(NodeInput input) {
                        return NodeOutput.builder()
                                .success(false)
                                .msg("意图识别失败，请稍后重试（原因：置信度过低）")
                                .build();
                    }
                };

        RuntimeException error = assertThrows(RuntimeException.class, () -> node.apply(Map.of()));

        assertTrue(error.getMessage().contains("nodeId=intent-1"), error.getMessage());
        assertTrue(error.getMessage().contains("nodeName=意图识别"), error.getMessage());
        assertTrue(
                error.getCause() != null
                        && String.valueOf(error.getCause().getMessage()).contains("置信度过低"),
                "cause 应带节点失败原因，实际：" + error.getCause());
    }

    @Test
    void nullResultExceptionIsDistinctFromUnsuccessfulResult() {
        BaseNode node =
                new BaseNode(
                        NodeConfig.builder().nodeId("empty-1").nodeName("空结果节点").build()) {
                    @Override
                    protected NodeOutput doExecute(NodeInput input) {
                        return null;
                    }
                };

        RuntimeException error = assertThrows(RuntimeException.class, () -> node.apply(Map.of()));

        assertTrue(
                error.getCause() != null
                        && String.valueOf(error.getCause().getMessage())
                                .contains("节点返回空结果: nodeId=empty-1"),
                "null 结果应单独报错，实际：" + error.getCause());
    }

    @Test
    void concurrentNodesShareSameExecutor() throws Exception {
        int parallelism = 8;
        CountDownLatch started = new CountDownLatch(parallelism);
        CountDownLatch release = new CountDownLatch(1);
        Set<String> workerThreads = ConcurrentHashMap.newKeySet();
        List<BaseNode> nodes = new ArrayList<>();
        for (int i = 0; i < parallelism; i++) {
            int index = i;
            nodes.add(
                    new BaseNode(NodeConfig.builder().timeout(5000L).build()) {
                        @Override
                        protected NodeOutput doExecute(NodeInput input) throws Exception {
                            workerThreads.add(Thread.currentThread().getName());
                            started.countDown();
                            if (!release.await(5, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("等待并发释放超时");
                            }
                            return NodeOutput.builder()
                                    .success(true)
                                    .data(Map.of("index", index))
                                    .build();
                        }
                    });
        }
        for (int i = 1; i < parallelism; i++) {
            assertSame(
                    nodes.get(0).getExecutionPolicy(),
                    nodes.get(i).getExecutionPolicy(),
                    "全部节点应共用同一重试/超时策略实例");
        }

        ExecutorService callers = Executors.newFixedThreadPool(parallelism);
        try {
            List<Future<Map<String, Object>>> futures = new ArrayList<>();
            for (BaseNode node : nodes) {
                futures.add(callers.submit(() -> node.apply(Map.of())));
            }
            assertTrue(started.await(5, TimeUnit.SECONDS), "8 个节点应并发进入执行");
            release.countDown();
            for (int i = 0; i < parallelism; i++) {
                assertEquals(i, futures.get(i).get(5, TimeUnit.SECONDS).get("index"));
            }
        } finally {
            callers.shutdownNow();
        }
        assertTrue(
                workerThreads.stream().allMatch(name -> name.startsWith("agent-node-")),
                "并发节点应全部在共享池线程执行，实际：" + workerThreads);
    }
}

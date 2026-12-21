package com.shiyu.ai.agent.implementation.graph;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.agent.contract.node.NodeActorContext;
import com.shiyu.ai.agent.contract.node.NodeDeltaSink;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallConfig;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallNode;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.bsc.langgraph4j.NodeOutput;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.streaming.StreamingOutput;
import reactor.core.publisher.Sinks;

/** 验证图流式执行向订阅者传递模型片段和失败。 */
class LlmGraphStreamingTest {
    @Test
    void modelFailureFailsGraphStream() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        Sinks.Many<ChatResponse> model = Sinks.many().unicast().onBackpressureBuffer();
        when(engine.stream(any())).thenReturn(model.asFlux());
        LlmCallNode node = LlmCallNode.builder().chatEngine(engine)
                .config(LlmCallConfig.builder().stream(true).build()).build();
        Graph graph = Graph.builder().startNode("llm").endNode("llm")
                .nodes(Map.of("llm", node)).build();
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        CompletableFuture<?> stream = CompletableFuture.runAsync(() -> {
            try {
                graph.executeStream(NodeActorContext.bind(actor, Map.of("query", "hello")))
                        .collectList().block(Duration.ofSeconds(5));
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        });
        verify(engine, timeout(2000)).stream(any());
        model.tryEmitError(new IllegalStateException("provider failed"));
        assertThrows(java.util.concurrent.ExecutionException.class,
                () -> stream.get(2, java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    void streamingContentIsDeliveredOnlyAfterModelCompletes() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        Sinks.Many<ChatResponse> model = Sinks.many().unicast().onBackpressureBuffer();
        when(engine.stream(any())).thenReturn(model.asFlux());
        LlmCallNode node = LlmCallNode.builder().chatEngine(engine)
                .config(LlmCallConfig.builder().stream(true).build()).build();
        Graph graph = Graph.builder().startNode("llm").endNode("llm")
                .nodes(Map.of("llm", node)).build();
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        CompletableFuture<java.util.List<NodeOutput<AgentState>>> collected =
                CompletableFuture.supplyAsync(() -> {
                    try {
                        return graph.executeStream(NodeActorContext.bind(actor, Map.of("query", "hello")))
                                .collectList().block(Duration.ofSeconds(10));
                    } catch (Exception error) {
                        throw new RuntimeException(error);
                    }
                });
        try {
            verify(engine, timeout(10000)).stream(any());
            model.tryEmitNext(ChatResponse.builder().eventType("DELTA").content("first").build());
            // P0-4 后的约定：节点等整条模型流结束才返回，图流在模型完成前不产生任何输出。
            Thread.sleep(1000);
            assertFalse(collected.isDone(), "graph stream must not finish before the model completes");
        } finally {
            model.tryEmitComplete();
        }
        java.util.List<NodeOutput<AgentState>> outputs =
                collected.get(10, java.util.concurrent.TimeUnit.SECONDS);
        assertTrue(outputs.stream().noneMatch(output -> output instanceof StreamingOutput<?>),
                "no incremental StreamingOutput is expected after the P0-4 streaming fix");
        assertTrue(outputs.stream()
                        .anyMatch(output -> "first".equals(output.state().data().get("content"))),
                "assembled streaming content must reach the final graph state");
    }

    @Test
    void deltaIsPublishedBeforeModelCompletes() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        Sinks.Many<ChatResponse> model = Sinks.many().unicast().onBackpressureBuffer();
        when(engine.stream(any())).thenReturn(model.asFlux());
        LlmCallNode node = LlmCallNode.builder().chatEngine(engine)
                .config(LlmCallConfig.builder().stream(true).build()).build();
        Graph graph = Graph.builder().startNode("llm").endNode("llm")
                .nodes(Map.of("llm", node)).build();
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        java.util.concurrent.BlockingQueue<NodeDeltaSink.Delta> deltas =
                new java.util.concurrent.LinkedBlockingQueue<>();
        CompletableFuture<?> collected = CompletableFuture.runAsync(() -> {
            NodeDeltaSink.bind(deltas::add);
            try {
                graph.executeStream(NodeActorContext.bind(actor, Map.of("query", "hello")))
                        .collectList().block(Duration.ofSeconds(10));
            } catch (Exception error) {
                throw new RuntimeException(error);
            } finally {
                NodeDeltaSink.clear();
            }
        });
        try {
            verify(engine, timeout(10000)).stream(any());
            model.tryEmitNext(ChatResponse.builder().eventType("DELTA").content("first").build());
            NodeDeltaSink.Delta delta = deltas.poll(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(delta != null && "first".equals(delta.content()),
                    "delta must be published while the model stream is still open");
            assertFalse(collected.isDone(), "graph must still be running when delta arrives");
        } finally {
            model.tryEmitComplete();
        }
        collected.get(10, java.util.concurrent.TimeUnit.SECONDS);
    }
}

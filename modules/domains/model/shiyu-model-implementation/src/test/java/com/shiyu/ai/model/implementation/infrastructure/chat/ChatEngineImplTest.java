package com.shiyu.ai.model.implementation.infrastructure.chat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.shiyu.ai.model.contract.model.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.model.implementation.domain.event.ModelCallEvent;
import com.shiyu.ai.model.implementation.infrastructure.service.ModelManager;
import com.shiyu.ai.model.implementation.infrastructure.adapter.impl.DeepSeekPlatformAdapter;
import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;
import com.shiyu.ai.model.implementation.infrastructure.adapter.impl.GenericPlatformAdapter;
import com.shiyu.ai.model.implementation.infrastructure.chat.impl.ChatEngineImpl;
import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelRoutePolicy;
import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelProviderCapabilities;
import com.shiyu.ai.model.implementation.infrastructure.gateway.service.ModelRouter;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.PartialToolCall;
import dev.langchain4j.model.output.FinishReason;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;


import reactor.core.publisher.Flux;

import java.io.IOException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 验证 ChatEngine：默认别名走租户默认 DeepSeek、同步与流式按请求租户选适配器、用量归属与发布、provider 元数据与工具调用映射、消息翻译（系统/助手/工具/图片/音频）、无效请求稳定失败、流生命周期与失败事件。
 */
class ChatEngineImplTest {
    @Test
    void defaultAliasUsesTenantDefaultDeepSeekForChatAndStream() {
        ModelManager manager = mock(ModelManager.class);
        ModelAdapter provider = stubNativeAdapter(manager, "DEEPSEEK");
        when(manager.getDefaultPlatform()).thenAnswer(invocation -> {
            assertEquals(new TenantId(7), TenantScope.current().orElse(null));
            return "DEEPSEEK";
        });
        when(provider.chat(any())).thenReturn(ChatResponse.builder()
                .success(true).content("ok").platform("DEEPSEEK")
                .model("deepseek-flash").build());
        when(provider.stream(any())).thenReturn(Flux.just(ChatResponse.builder()
                .eventType("COMPLETED").success(true).content("ok").build()));
        ChatEngineImpl engine = new ChatEngineImpl(manager,
                mock(ApplicationEventPublisher.class));

        assertTrue(engine.chat(request("default", null)).isSuccess());
        assertEquals("COMPLETED", engine.stream(request("default", null))
                .blockFirst().getEventType());
        verify(provider).chat(argThat(value -> "DEEPSEEK".equals(value.getPlatform())
                && value.getUserId() == 8));
        verify(provider).stream(argThat(value -> "DEEPSEEK".equals(value.getPlatform())
                && value.getUserId() == 8));
    }

    @Test
    void selectsSynchronousAndStreamingAdaptersUnderRequestTenant() {
        ModelManager manager = mock(ModelManager.class);
        java.util.concurrent.atomic.AtomicReference<TenantId> selectedTenant =
                new java.util.concurrent.atomic.AtomicReference<>();
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenAnswer(invocation -> {
            selectedTenant.set(TenantScope.current().orElse(null));
            return model;
        });
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(dev.langchain4j.model.chat.response.ChatResponse.builder()
                        .aiMessage(AiMessage.from("ok")).build());
        ChatEngineImpl engine = new ChatEngineImpl(manager,
                mock(ApplicationEventPublisher.class));

        assertTrue(engine.chat(request("OPENAI", "gpt")).isSuccess());
        assertEquals(new TenantId(7L), selectedTenant.get());

        StreamingChatModel streaming = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt")).thenAnswer(invocation -> {
            selectedTenant.set(TenantScope.current().orElse(null));
            return streaming;
        });
        selectedTenant.set(null);
        assertNotNull(engine.stream(request("OPENAI", "gpt")).blockFirst());
        assertEquals(new TenantId(7L), selectedTenant.get());
        assertTrue(TenantScope.current().isEmpty());
    }

    @Test
    void chatHandlesNullAiMessageAndPreservesProviderUsageMetadata() {
        ModelManager manager = mock(ModelManager.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        AiMessage aiMessage = mock(AiMessage.class);
        when(aiMessage.text()).thenReturn(null);
        when(aiMessage.toolExecutionRequests()).thenReturn(List.of());
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .modelName("provider-gpt")
                                .aiMessage(aiMessage)
                                .tokenUsage(new dev.langchain4j.model.output.TokenUsage(4, 6, 10))
                                .build());

        ChatResponse response =
                new ChatEngineImpl(manager, publisher).chat(request("OPENAI", "gpt"));

        assertTrue(response.isSuccess());
        assertEquals("provider-gpt", response.getModel());
        assertEquals("", response.getContent());
        assertEquals(4, response.getPromptTokens());
        assertEquals(6, response.getCompletionTokens());
        assertEquals(10, response.getTotalTokens());
        assertTrue(response.getToolCalls().isEmpty());
    }

    @Test
    void streamEmitsProviderMetadataAndFailedEventWhenCallbackErrors() {
        ModelManager manager = mock(ModelManager.class);
        StreamingChatModel model = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt")).thenReturn(model);
        doAnswer(
                        invocation -> {
                            var handler =
                                    invocation.getArgument(
                                            1,
                                            dev.langchain4j.model.chat.response
                                                    .StreamingChatResponseHandler.class);
                            handler.onCompleteResponse(
                                    dev.langchain4j.model.chat.response.ChatResponse.builder()
                                            .modelName("provider-gpt")
                                            .id("request-1")
                                            .finishReason(FinishReason.STOP)
                                            .aiMessage(AiMessage.from("done"))
                                            .tokenUsage(
                                                    new dev.langchain4j.model.output.TokenUsage(
                                                            2, 3, 5))
                                            .build());
                            return null;
                        })
                .when(model)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));

        List<ChatResponse> events =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .stream(request("OPENAI", "gpt")).collectList().block();
        assertNotNull(events);
        assertEquals(
                "USAGE",
                events.stream()
                        .filter(e -> "USAGE".equals(e.getEventType()))
                        .findFirst()
                        .orElseThrow()
                        .getEventType());
        ChatResponse usage =
                events.stream()
                        .filter(e -> "USAGE".equals(e.getEventType()))
                        .findFirst()
                        .orElseThrow();
        assertEquals(2, usage.getPromptTokens());
        assertEquals(3, usage.getCompletionTokens());
        assertEquals("STOP", usage.getFinishReason());
        assertTrue(
                events.stream()
                        .anyMatch(
                                e ->
                                        "DELTA".equals(e.getEventType())
                                                && "done".equals(e.getContent())));

        StreamingChatModel failing = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("failed")).thenReturn(failing);
        doAnswer(
                        invocation -> {
                            var handler =
                                    invocation.getArgument(
                                            1,
                                            dev.langchain4j.model.chat.response
                                                    .StreamingChatResponseHandler.class);
                            handler.onError(new IllegalStateException("provider failed"));
                            return null;
                        })
                .when(failing)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));
        List<ChatResponse> failedEvents =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .stream(request("OPENAI", "failed"))
                                .onErrorResume(error -> Flux.empty())
                                .collectList()
                                .block();
        assertNotNull(failedEvents);
        assertTrue(failedEvents.stream().anyMatch(e -> "FAILED".equals(e.getEventType())));
    }

    @Test
    void chatMapsProviderResponseAndPublishesUsage() {
        ModelManager manager = mock(ModelManager.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("hello"))
                                .modelName("gpt")
                                .tokenUsage(new dev.langchain4j.model.output.TokenUsage(3, 2, 5))
                                .build());

        ChatResponse response =
                new ChatEngineImpl(manager, publisher).chat(request("OPENAI", "gpt"));

        assertTrue(response.isSuccess());
        assertEquals("hello", response.getContent());
        assertEquals(3, response.getPromptTokens());
        assertEquals(2, response.getCompletionTokens());
        verify(publisher).publishEvent(any(Object.class));
    }

    @Test
    void rejectsUnattributedUsageWhenTenantIsMissing() {
        ModelManager manager = mock(ModelManager.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("hello"))
                                .modelName("gpt")
                                .build());

        ChatRequest request =
                ChatRequest.builder()
                        .platform("OPENAI")
                        .model("gpt")
                        .tenantId(0)
                        .userId(0)
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatResponse response = new ChatEngineImpl(manager, publisher).chat(request);
        assertFalse(response.isSuccess());
        assertEquals("tenantId is required", response.getErrorMessage());
        verifyNoInteractions(publisher, model);
    }

    @Test
    void rejectsNullRequestWhenBuildingUsageAttribution() throws Exception {
        ChatEngineImpl engine =
                new ChatEngineImpl(mock(ModelManager.class), mock(ApplicationEventPublisher.class));
        Method tenant = ChatEngineImpl.class.getDeclaredMethod("eventTenant", ChatRequest.class);
        Method user = ChatEngineImpl.class.getDeclaredMethod("eventUser", ChatRequest.class);
        tenant.setAccessible(true);
        user.setAccessible(true);
        assertNull(tenant.invoke(engine, new Object[] {null}));
        assertNull(user.invoke(engine, new Object[] {null}));
    }

    @Test
    void invalidAndUnavailableRequestsReturnStableFailure() {
        ModelManager manager = mock(ModelManager.class);
        ChatEngineImpl engine = new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class));

        ChatResponse invalid =
                engine.chat(ChatRequest.builder().platform("OPENAI").messages(List.of()).build());
        assertFalse(invalid.isSuccess());
        assertEquals("messages cannot be empty", invalid.getErrorMessage());

        ChatResponse unavailable = engine.chat(request("OPENAI", "missing"));
        assertFalse(unavailable.isSuccess());
        assertEquals("model call failed", unavailable.getErrorMessage());
    }

    @Test
    void streamEmitsLifecycleAndUsageEvents() {
        ModelManager manager = mock(ModelManager.class);
        StreamingChatModel model = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt")).thenReturn(model);
        doAnswer(
                        invocation -> {
                            dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                    handler = invocation.getArgument(1);
                            handler.onPartialResponse("hel");
                            handler.onCompleteResponse(
                                    dev.langchain4j.model.chat.response.ChatResponse.builder()
                                            .aiMessage(AiMessage.from("hello"))
                                            .modelName("gpt")
                                            .tokenUsage(
                                                    new dev.langchain4j.model.output.TokenUsage(
                                                            3, 2, 5))
                                            .build());
                            return null;
                        })
                .when(model)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));

        List<ChatResponse> events =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .stream(request("OPENAI", "gpt")).collectList().block();

        assertNotNull(events);
        assertEquals("BLOCK_STARTED", events.get(0).getEventType());
        assertTrue(
                events.stream()
                        .anyMatch(
                                event ->
                                        "DELTA".equals(event.getEventType())
                                                && "hel".equals(event.getContent())));
        assertTrue(events.stream().anyMatch(event -> "USAGE".equals(event.getEventType())));
        assertEquals("COMPLETED", events.get(events.size() - 1).getEventType());
    }

    @Test
    void streamPropagatesProviderErrorAfterFailureEvent() {
        ModelManager manager = mock(ModelManager.class);
        StreamingChatModel model = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt")).thenReturn(model);
        doAnswer(
                        invocation -> {
                            dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                    handler = invocation.getArgument(1);
                            handler.onError(new IllegalStateException("down"));
                            return null;
                        })
                .when(model)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));

        Flux<ChatResponse> stream =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .stream(request("OPENAI", "gpt"));
        assertThrows(Exception.class, () -> stream.collectList().block());
    }

    @Test
    void nativeMessageValidationRejectsUnsupportedFileContent() {
        ModelManager manager = mock(ModelManager.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        ChatMessage file =
                new ChatMessage(
                        "user",
                        List.of(new ChatMessage.ContentPart("file", null, "file://x", null)));
        ChatRequest request =
                ChatRequest.builder()
                        .platform("OPENAI")
                        .model("gpt")
                        .messages(List.of(file))
                        .build();

        ChatResponse response =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class)).chat(request);
        assertFalse(response.isSuccess());
        verifyNoInteractions(model);
    }

    @Test
    void chatEstimatesUsageAndMapsToolCallsWhenProviderOmitsUsage() {
        ModelManager manager = mock(ModelManager.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        dev.langchain4j.agent.tool.ToolExecutionRequest call =
                dev.langchain4j.agent.tool.ToolExecutionRequest.builder()
                        .id("call-1")
                        .name("search")
                        .arguments("{\"q\":\"hi\"}")
                        .build();
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("answer", List.of(call)))
                                .build());

        ChatResponse response =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .chat(request("OPENAI", "gpt"));

        assertTrue(response.isSuccess());
        assertTrue(response.isEstimatedUsage());
        assertEquals(1, response.getToolCalls().size());
        assertEquals("search", response.getToolCalls().get(0).name());
    }

    @Test
    void translatesSystemAssistantToolImageAndAudioMessages() {
        ModelManager manager = mock(ModelManager.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("ok"))
                                .build());
        ChatMessage assistant =
                new ChatMessage(
                        "assistant",
                        List.of(
                                new ChatMessage.ContentPart(
                                        "tool_call", "", null, null, "id", "search", "{}", 0)));
        ChatMessage tool =
                new ChatMessage(
                        "tool",
                        List.of(
                                new ChatMessage.ContentPart(
                                        "tool_result",
                                        "done",
                                        null,
                                        null,
                                        "id",
                                        "search",
                                        null,
                                        0)));
        List<ChatMessage> messages =
                List.of(
                        ChatMessage.text("system", "rules"),
                        assistant,
                        tool,
                        new ChatMessage(
                                "user",
                                List.of(
                                        new ChatMessage.ContentPart(
                                                "image", null, "https://img", "image/png"),
                                        new ChatMessage.ContentPart(
                                                "audio", null, "https://audio", "audio/wav"))));
        ChatRequest request =
                ChatRequest.builder()
                        .platform("OPENAI")
                        .model("gpt")
                        .tenantId(7)
                        .userId(8)
                        .messages(messages)
                        .build();

        assertTrue(
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .chat(request)
                        .isSuccess());
        verify(model).chat(any(dev.langchain4j.model.chat.request.ChatRequest.class));
    }

    @Test
    void translatesEmptyAssistantAndToolMessagesAndTextFallbackParts() {
        ModelManager manager = mock(ModelManager.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("ok"))
                                .build());
        List<ChatMessage> messages =
                List.of(
                        new ChatMessage(
                                "assistant",
                                List.of(
                                        new ChatMessage.ContentPart(
                                                "text", "assistant", null, null))),
                        new ChatMessage("tool", List.of()),
                        new ChatMessage(
                                "user",
                                List.of(
                                        new ChatMessage.ContentPart(
                                                "image", null, null, "image/png"),
                                        new ChatMessage.ContentPart(
                                                "audio", null, null, "audio/wav"),
                                        new ChatMessage.ContentPart(
                                                "reasoning", "internal", null, null),
                                        new ChatMessage.ContentPart(
                                                "text", "visible", null, null))));
        ChatRequest request =
                ChatRequest.builder()
                        .platform("OPENAI")
                        .model("gpt")
                        .tenantId(1)
                        .messages(messages)
                        .build();
        assertTrue(
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .chat(request)
                        .isSuccess());
    }

    @Test
    void deepSeekAdapterIsUsedForStructuredChat() {
        ModelManager manager = mock(ModelManager.class);
        ModelAdapter provider = stubNativeAdapter(manager, "DEEPSEEK");
        when(provider.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content("deep")
                                .model("deepseek")
                                .build());

        ChatRequest request = request("DEEPSEEK", "deepseek-chat");
        ChatResponse response =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class)).chat(request);

        assertTrue(response.isSuccess());
        assertEquals("deep", response.getContent());
        verify(provider).chat(request);
    }

    @Test
    void routesChatAndStreamThroughTenantScopedPolicy() {
        ModelManager manager = mock(ModelManager.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-1", 7L, "Primary", List.of("OPENAI:gpt-4o"), 1000, true, 1000));
        ChatModel chat = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt-4o")).thenReturn(chat);
        when(chat.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("routed"))
                                .build());
        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-1")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatEngineImpl engine = new ChatEngineImpl(manager, publisher, router);
        assertTrue(engine.chat(request).isSuccess());
        assertEquals("routed", engine.chat(request).getContent());

        StreamingChatModel streaming = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt-4o")).thenReturn(streaming);
        doAnswer(
                        invocation -> {
                            dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                    handler = invocation.getArgument(1);
                            handler.onPartialResponse("route");
                            handler.onCompleteResponse(
                                    dev.langchain4j.model.chat.response.ChatResponse.builder()
                                            .aiMessage(AiMessage.from("route"))
                                            .build());
                            return null;
                        })
                .when(streaming)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));
        router.markFailure(new TenantId(7), "OPENAI", "gpt-4o", "temporary failure");
        router.markFailure(new TenantId(7), "OPENAI", "gpt-4o", "temporary failure");
        List<ChatResponse> events = engine.stream(request).collectList().block();
        assertNotNull(events);
        assertTrue(events.stream().anyMatch(event -> "DELTA".equals(event.getEventType())));
        assertEquals(
                0,
                router.health("OPENAI", "gpt-4o", new TenantId(7)).consecutiveFailures());
    }

    @Test
    void routedChatKeepsUserIdAndRunContextInUsageEvent() {
        ModelManager manager = mock(ModelManager.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-1", 7L, "Primary", List.of("OPENAI:gpt-4o"), 1000, true, 1000));
        ChatModel chat = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt-4o")).thenReturn(chat);
        when(chat.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("routed"))
                                .tokenUsage(new dev.langchain4j.model.output.TokenUsage(3, 2, 5))
                                .build());
        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-1")
                        .tenantId(7)
                        .userId(8)
                        .generationRunId("run-9")
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatEngineImpl engine = new ChatEngineImpl(manager, publisher, router);
        assertTrue(engine.chat(request).isSuccess());

        // 路由复制请求时必须保留 userId，否则用量事件拿不到用户，按用户统计会漏记。
        ArgumentCaptor<ModelCallEvent> events = ArgumentCaptor.forClass(ModelCallEvent.class);
        verify(publisher, atLeastOnce()).publishEvent(events.capture());
        assertFalse(events.getAllValues().isEmpty());
        ModelCallEvent usage = events.getAllValues().get(0);
        assertNotNull(usage.getUserId());
        assertEquals(8L, usage.getUserId().value());
        assertEquals("run-9", usage.getGenerationRunId());
        assertEquals(7L, usage.getTenantId().value());
    }

    @Test
    void appliesRouteTokenLimitToSynchronousAndStreamingProviderRequests() {
        ModelManager manager = mock(ModelManager.class);
        ModelAdapter provider = stubNativeAdapter(manager, "DEEPSEEK");
        when(provider.chat(any()))
                .thenReturn(ChatResponse.builder().success(true).content("ok").build());
        when(provider.stream(any()))
                .thenReturn(
                        Flux.just(
                                ChatResponse.builder()
                                        .success(true)
                                        .eventType("COMPLETED")
                                        .content("ok")
                                        .build()));
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-limit",
                        7,
                        "limited",
                        List.of("DEEPSEEK:deepseek-flash"),
                        1000,
                        true,
                        1234));
        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-limit")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatEngineImpl engine =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class), router);

        engine.chat(request);
        engine.stream(request).collectList().block();

        org.mockito.ArgumentCaptor<ChatRequest> requests =
                org.mockito.ArgumentCaptor.forClass(ChatRequest.class);
        verify(provider).chat(requests.capture());
        verify(provider).stream(requests.capture());
        assertEquals(1234, requests.getAllValues().get(0).getMaxOutputTokens());
        assertEquals(1234, requests.getAllValues().get(1).getMaxOutputTokens());
    }

    @Test
    void routeTimeoutCancelsAStalledProviderStream() {
        ModelManager manager = mock(ModelManager.class);
        ModelAdapter provider = stubNativeAdapter(manager, "DEEPSEEK");
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean();
        when(provider.stream(any()))
                .thenReturn(Flux.<ChatResponse>never().doOnCancel(() -> cancelled.set(true)));
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-timeout",
                        7,
                        "short timeout",
                        List.of("DEEPSEEK:deepseek-flash"),
                        50,
                        false,
                        1000));
        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-timeout")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatEngineImpl engine =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class), router);

        assertThrows(
                RuntimeException.class,
                () -> engine.stream(request).collectList().block(Duration.ofSeconds(1)));

        assertTrue(cancelled.get());
        assertEquals(
                1,
                router.health("DEEPSEEK", "deepseek-flash", new TenantId(7))
                        .consecutiveFailures());
    }


    @Test
    void routedStreamDoesNotReserveCooldownProbeUntilSubscribed() throws InterruptedException {
        ModelManager manager = mock(ModelManager.class);
        ModelRouter router =
                registerLegacy(
                        new ModelRouter(
                                java.time.Clock.systemUTC(), java.time.Duration.ofMillis(20)));
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-1", 7L, "Primary", List.of("OPENAI:gpt-4o"), 1000, true, 1000));
        for (int attempt = 0; attempt < 3; attempt++)
            router.markFailure(new TenantId(7), "OPENAI", "gpt-4o", "provider down");
        Thread.sleep(50);

        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-1")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatEngineImpl engine =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class), router);

        Flux<ChatResponse> stream = engine.stream(request);

        assertNotNull(stream);
        assertTrue(router.health("OPENAI", "gpt-4o", new TenantId(7)).healthy());
    }

    @Test
    void rejectsRouteWithoutHealthyCandidates() {
        ModelManager manager = mock(ModelManager.class);
        ModelRouter router = registerLegacy(new ModelRouter());
        router.markFailure(new TenantId(7), "default", "configured", "down");
        router.markFailure(new TenantId(7), "default", "configured", "down");
        router.markFailure(new TenantId(7), "default", "configured", "down");
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-2", 7L, "Missing", List.of("configured"), 1000, false, 1000));
        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-2")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatEngineImpl engine =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class), router);
        assertFalse(engine.chat(request).isSuccess());
        assertThrows(Exception.class, () -> engine.stream(request).collectList().block());
    }

    @Test
    void streamCoversThinkingToolCallsEmptyDeltasAndFinalFlush() {
        ModelManager manager = mock(ModelManager.class);
        StreamingChatModel model = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt")).thenReturn(model);
        doAnswer(
                        invocation -> {
                            dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                    handler = invocation.getArgument(1);
                            handler.onPartialResponse("");
                            handler.onPartialResponse(null);
                            handler.onPartialThinking(null);
                            PartialThinking emptyThinking = mock(PartialThinking.class);
                            when(emptyThinking.text()).thenReturn("");
                            handler.onPartialThinking(emptyThinking);
                            handler.onPartialThinking(new PartialThinking("reason"));
                            handler.onPartialToolCall(
                                    PartialToolCall.builder()
                                            .index(0)
                                            .id("call")
                                            .name("search")
                                            .partialArguments("{}")
                                            .build());
                            handler.onCompleteResponse(
                                    dev.langchain4j.model.chat.response.ChatResponse.builder()
                                            .aiMessage(AiMessage.from("final"))
                                            .modelName(null)
                                            .tokenUsage(null)
                                            .build());
                            return null;
                        })
                .when(model)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));

        List<ChatResponse> events =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .stream(request("OPENAI", "gpt")).collectList().block();
        assertNotNull(events);
        assertTrue(events.stream().anyMatch(e -> "REASONING_DELTA".equals(e.getEventType())));
        assertTrue(events.stream().anyMatch(e -> "TOOL_CALL".equals(e.getEventType())));
        assertTrue(
                events.stream()
                        .anyMatch(
                                e ->
                                        "DELTA".equals(e.getEventType())
                                                && "final".equals(e.getContent())));
        assertEquals("COMPLETED", events.getLast().getEventType());
    }

    @Test
    void validatesMalformedMessagesAndHandlesDeepSeekAndUnavailableStreaming() {
        ChatEngineImpl engine =
                new ChatEngineImpl(mock(ModelManager.class), mock(ApplicationEventPublisher.class));
        assertEquals("platform is required", engine.chat(null).getErrorMessage());
        assertEquals(
                "platform is required",
                engine.chat(ChatRequest.builder().messages(List.of()).build()).getErrorMessage());
        ChatMessage malformed = mock(ChatMessage.class);
        when(malformed.role()).thenReturn(null);
        when(malformed.content()).thenReturn(List.of());
        assertEquals(
                "message role is required",
                engine.chat(
                                ChatRequest.builder()
                                        .platform("OPENAI")
                                        .messages(List.of(malformed))
                                        .build())
                        .getErrorMessage());
        ChatMessage badPart =
                new ChatMessage(
                        "user", List.of(new ChatMessage.ContentPart("unknown", "x", null, null)));
        assertEquals(
                "unsupported content part type: unknown",
                engine.chat(
                                ChatRequest.builder()
                                        .platform("OPENAI")
                                        .messages(List.of(badPart))
                                        .build())
                        .getErrorMessage());

        ModelManager deepManager = mock(ModelManager.class);
        ModelAdapter deepSeek = stubNativeAdapter(deepManager, "DEEPSEEK");
        when(deepSeek.stream(any()))
                .thenReturn(Flux.just(ChatResponse.builder().eventType("USAGE").build()));
        List<ChatResponse> deepEvents =
                new ChatEngineImpl(deepManager, mock(ApplicationEventPublisher.class))
                        .stream(request("DEEPSEEK", "deepseek-chat")).collectList().block();
        assertEquals(1, deepEvents.size());

        ModelManager unavailable = mock(ModelManager.class);
        when(stubAdapter(unavailable, "OPENAI").getStreamingChatModel("missing")).thenReturn(null);
        assertThrows(
                Exception.class,
                () ->
                        new ChatEngineImpl(unavailable, mock(ApplicationEventPublisher.class))
                                .stream(request("OPENAI", "missing")).collectList().block());
    }

    @Test
    void rejectsUnavailableDeepSeekAndHandlesNullProviderResponse() {
        ModelManager deepManager = mock(ModelManager.class);
        when(deepManager.getAdapter("DEEPSEEK"))
                .thenReturn(
                        new DeepSeekPlatformAdapter(
                                "DEEPSEEK",
                                "https://api.deepseek.com",
                                "",
                                "deepseek-chat",
                                "deepseek-chat"));
        ChatEngineImpl engine =
                new ChatEngineImpl(deepManager, mock(ApplicationEventPublisher.class));
        assertFalse(engine.chat(request("DEEPSEEK", "deepseek-chat")).isSuccess());
        assertThrows(
                Exception.class,
                () -> engine.stream(request("DEEPSEEK", "deepseek-chat")).collectList().block());

        ModelManager manager = mock(ModelManager.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(null);
        assertFalse(
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .chat(request("OPENAI", "gpt"))
                        .isSuccess());
    }

    @Test
    void serializesToolDefinitionsAndRejectsMalformedToolDefinitions() {
        ModelManager manager = mock(ModelManager.class);
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt")).thenReturn(model);
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("ok"))
                                .build());
        ChatRequest request =
                ChatRequest.builder()
                        .platform("OPENAI")
                        .model("gpt")
                        .tenantId(7)
                        .userId(8)
                        .temperature(0.2)
                        .maxOutputTokens(32)
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .tools(
                                List.of(
                                        new ChatRequest.ToolDefinition(
                                                "search",
                                                "search docs",
                                                "{\"type\":\"object\",\"properties\":{}}")))
                        .build();
        assertTrue(
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .chat(request)
                        .isSuccess());
        ChatRequest malformed =
                ChatRequest.builder()
                        .platform("OPENAI")
                        .model("gpt")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .tools(List.of(new ChatRequest.ToolDefinition("", null, "{}")))
                        .build();
        assertFalse(
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                        .chat(malformed)
                        .isSuccess());
    }

    @Test
    void routesMultimodalToolRequestThroughCapabilitySelection() {
        ModelManager manager = mock(ModelManager.class);
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-mm", 7L, "MM", List.of("OPENAI:gpt-4o"), 1000, true, 1000));
        ChatModel model = mock(ChatModel.class);
        when(stubAdapter(manager, "OPENAI").getChatModel("gpt-4o")).thenReturn(model);
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class)))
                .thenReturn(
                        dev.langchain4j.model.chat.response.ChatResponse.builder()
                                .aiMessage(AiMessage.from("ok"))
                                .build());
        ChatRequest request =
                ChatRequest.builder()
                        .platform("OPENAI")
                        .model("ignored")
                        .modelRouteId("route-mm")
                        .tenantId(7)
                        .messages(
                                List.of(
                                        new ChatMessage(
                                                "user",
                                                List.of(
                                                        new ChatMessage.ContentPart(
                                                                "image",
                                                                null,
                                                                "https://img",
                                                                "image/png")))))
                        .tools(List.of(new ChatRequest.ToolDefinition("search", null, null)))
                        .build();
        assertFalse(
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class), router)
                        .chat(request)
                        .isSuccess());
    }

    @Test
    void routedChatUsesStructuredDeepSeekCandidate() {
        ModelManager manager = mock(ModelManager.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-deep",
                        7L,
                        "Deep",
                        List.of("DEEPSEEK:deepseek-v4-flash"),
                        1000,
                        false,
                        1000));
        ModelAdapter provider = stubNativeAdapter(manager, "DEEPSEEK");
        when(provider.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content("deep")
                                .model("deepseek-v4-flash")
                                .build());

        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-deep")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        ChatResponse result = new ChatEngineImpl(manager, publisher, router).chat(request);

        assertTrue(result.isSuccess());
        assertEquals("deep", result.getContent());
        verify(provider).chat(any());
        verify(publisher).publishEvent(any(Object.class));
    }

    @Test
    void routedStreamFallsBackWhenFirstProviderFailsBeforeVisibleOutput() {
        ModelManager manager = mock(ModelManager.class);
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-stream-fallback",
                        7L,
                        "Fallback",
                        List.of("OPENAI:gpt-4o", "default:configured"),
                        1000,
                        true,
                        1000));
        StreamingChatModel first = mock(StreamingChatModel.class);
        StreamingChatModel second = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt-4o")).thenReturn(first);
        when(manager.getDefaultPlatform()).thenReturn("OPENAI");
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("configured")).thenReturn(second);
        doAnswer(
                        invocation -> {
                            var handler =
                                    invocation.getArgument(
                                            1,
                                            dev.langchain4j.model.chat.response
                                                    .StreamingChatResponseHandler.class);
                            handler.onError(new IllegalStateException("first provider down"));
                            return null;
                        })
                .when(first)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));
        doAnswer(
                        invocation -> {
                            var handler =
                                    invocation.getArgument(
                                            1,
                                            dev.langchain4j.model.chat.response
                                                    .StreamingChatResponseHandler.class);
                            handler.onPartialResponse("fallback");
                            handler.onCompleteResponse(
                                    dev.langchain4j.model.chat.response.ChatResponse.builder()
                                            .aiMessage(AiMessage.from("fallback"))
                                            .build());
                            return null;
                        })
                .when(second)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));

        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-stream-fallback")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        List<ChatResponse> events =
                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class), router)
                        .stream(request).collectList().block();

        assertNotNull(events);
        assertTrue(
                events.stream()
                        .anyMatch(
                                event ->
                                        "DELTA".equals(event.getEventType())
                                                && "fallback".equals(event.getContent())));
        verify(second)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));
    }

    @Test
    void routedStreamDoesNotFallbackAfterVisibleOutput() {
        ModelManager manager = mock(ModelManager.class);
        ModelRouter router = registerLegacy(new ModelRouter());
        router.savePolicy(
                new ModelRoutePolicy(
                        "route-visible",
                        7L,
                        "Visible",
                        List.of("OPENAI:gpt-4o", "default:configured"),
                        1000,
                        true,
                        1000));
        StreamingChatModel first = mock(StreamingChatModel.class);
        StreamingChatModel second = mock(StreamingChatModel.class);
        when(stubAdapter(manager, "OPENAI").getStreamingChatModel("gpt-4o")).thenReturn(first);
        when(stubAdapter(manager, "default").getStreamingChatModel("configured")).thenReturn(second);
        doAnswer(
                        invocation -> {
                            var handler =
                                    invocation.getArgument(
                                            1,
                                            dev.langchain4j.model.chat.response
                                                    .StreamingChatResponseHandler.class);
                            handler.onPartialResponse("visible");
                            handler.onError(new IllegalStateException("after output"));
                            return null;
                        })
                .when(first)
                .chat(
                        any(dev.langchain4j.model.chat.request.ChatRequest.class),
                        any(
                                dev.langchain4j.model.chat.response.StreamingChatResponseHandler
                                        .class));
        ChatRequest request =
                ChatRequest.builder()
                        .modelRouteId("route-visible")
                        .tenantId(7)
                        .platform("OPENAI")
                        .model("ignored")
                        .messages(List.of(ChatMessage.text("user", "hello")))
                        .build();
        assertThrows(
                Exception.class,
                () ->
                        new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class), router)
                                .stream(request).collectList().block());
        verifyNoInteractions(second);
    }

    @Test
    void preflightFailureReturnsDisplayableErrorWithoutUsageEvent() {
        ModelManager manager = mock(ModelManager.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ModelAdapter adapter = stubAdapter(manager, "OLLAMA");
        when(adapter.probeConnectivity(any()))
                .thenReturn(
                        com.shiyu.ai.model.implementation.infrastructure.preflight
                                .PlatformProbeResult.failed(
                                        "连接被拒绝，服务未启动或地址错误",
                                        ChatErrorCode.UPSTREAM_UNAVAILABLE));

        ChatResponse response =
                new ChatEngineImpl(manager, publisher).chat(request("OLLAMA", "gemma3:4b"));

        assertFalse(response.isSuccess());
        assertEquals("UPSTREAM_UNAVAILABLE", response.getErrorCode());
        assertEquals("平台 OLLAMA 不可用：连接被拒绝，服务未启动或地址错误", response.getErrorMessage());
        verify(adapter, never()).getChatModel(any());
        verifyNoInteractions(publisher);
    }

    @Test
    void preflightFailureStreamEmitsFailedEventThenError() {
        ModelManager manager = mock(ModelManager.class);
        ModelAdapter adapter = stubAdapter(manager, "OLLAMA");
        when(adapter.probeConnectivity(any()))
                .thenReturn(
                        com.shiyu.ai.model.implementation.infrastructure.preflight
                                .PlatformProbeResult.failed(
                                        "连接超时（3 秒内无响应）", ChatErrorCode.UPSTREAM_TIMEOUT));

        java.util.List<ChatResponse> events = new java.util.ArrayList<>();
        Throwable error =
                assertThrows(
                        Throwable.class,
                        () ->
                                new ChatEngineImpl(manager, mock(ApplicationEventPublisher.class))
                                        .stream(request("OLLAMA", "gemma3:4b"))
                                        .doOnNext(events::add)
                                        .blockLast());

        assertEquals(1, events.size());
        assertEquals("FAILED", events.get(0).getEventType());
        assertEquals("UPSTREAM_TIMEOUT", events.get(0).getErrorCode());
        assertTrue(events.get(0).getErrorMessage().contains("OLLAMA"));
        assertTrue(error.getMessage().contains("OLLAMA"));
        verify(adapter, never()).getStreamingChatModel(any());
    }

    /**
     * 按管理器与平台缓存适配器桩，保证同一测试内多次打桩落在同一个适配器上。
     */
    private final java.util.Map<ModelManager, java.util.Map<String, ModelAdapter>> stubAdapters =
            new java.util.IdentityHashMap<>();

    private ModelAdapter stubAdapter(ModelManager manager, String platform) {
        return stubAdapters
                .computeIfAbsent(manager, ignored -> new java.util.HashMap<>())
                .computeIfAbsent(
                        platform,
                        ignored -> {
                            ModelAdapter adapter = mock(ModelAdapter.class);
                            when(manager.getAdapter(platform)).thenReturn(adapter);
                            when(adapter.getPlatformType()).thenReturn(platform);
                            when(adapter.isAvailable()).thenReturn(true);
                            when(adapter.probeConnectivity(any()))
                                    .thenReturn(
                                            com.shiyu.ai.model.implementation.infrastructure
                                                    .preflight.PlatformProbeResult.ok());
                            when(adapter.probeFingerprint()).thenReturn(platform);
                            return adapter;
                        });
    }

    private ModelAdapter stubNativeAdapter(ModelManager manager, String platform) {
        ModelAdapter adapter = stubAdapter(manager, platform);
        when(adapter.supportsNativeChat()).thenReturn(true);
        return adapter;
    }

    private ChatRequest request(String platform, String model) {
        return ChatRequest.builder()
                .platform(platform)
                .model(model)
                .tenantId(7)
                .userId(8)
                .messages(List.of(ChatMessage.text("user", "hello")))
                .build();
    }
    /** 手工注册原硬编码目录条目，目录派生后测试显式声明所需模型。 */
    private static ModelRouter registerLegacy(ModelRouter router) {
        java.util.Set<String> features =
                java.util.Set.of("chat", "stream", "tool_calls", "structured");
        router.register(new ModelProviderCapabilities("default", "configured", features, 128000));
        router.register(new ModelProviderCapabilities("OPENAI", "gpt-4o", features, 128000));
        router.register(
                new ModelProviderCapabilities("DEEPSEEK", "deepseek-flash", features, 128000));
        router.register(
                new ModelProviderCapabilities("DEEPSEEK", "deepseek-v4-flash", features, 128000));
        return router;
    }

}

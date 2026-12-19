package com.shiyu.ai.conversation.implementation.web.adapter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.model.contract.api.ModelRoutingPort;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 直接验证 OpenAI 协议适配器的请求解析、响应组装和流事件翻译，不依赖 Web 控制器。
 */
class OpenAiProtocolAdapterTest {
    private final ModelRoutingPort models = mock(ModelRoutingPort.class);
    private final OpenAiProtocolAdapter adapter = new OpenAiProtocolAdapter(models);

    @Test
    void translatesModelsPlatformAndChatRequest() {
        when(models.availableModels())
                .thenReturn(List.of(new ModelRoutingPort.ModelDescriptor("gpt", "OPENAI")));
        when(models.resolvePlatform("gpt")).thenReturn("OPENAI");

        Map<String, Object> modelList = adapter.models();
        assertEquals("list", modelList.get("object"));
        assertEquals(
                "gpt", ((List<Map<String, Object>>) modelList.get("data")).getFirst().get("id"));
        assertEquals("OPENAI", adapter.platform("gpt", " openai "));
        assertEquals("OPENAI", adapter.platform("gpt", null));

        OpenAiProtocolAdapter.ChatCompletionRequest request =
                new OpenAiProtocolAdapter.ChatCompletionRequest(
                        "gpt",
                        null,
                        List.of(
                                Map.of("role", "user", "content", "hello"),
                                Map.of(
                                        "role",
                                        "assistant",
                                        "content",
                                        List.of(
                                                Map.of(
                                                        "type",
                                                        "input_image",
                                                        "image_url",
                                                        Map.of("url", "https://img")))),
                                Map.of(
                                        "role",
                                        "assistant",
                                        "content",
                                        "",
                                        "tool_calls",
                                        List.of(
                                                Map.of(
                                                        "id",
                                                        "call1",
                                                        "function",
                                                        Map.of(
                                                                "name",
                                                                "search",
                                                                "arguments",
                                                                "{\"q\":\"x\"}")))),
                                Map.of(
                                        "role",
                                        "tool",
                                        "content",
                                        "found",
                                        "tool_call_id",
                                        "call1",
                                        "name",
                                        "search")),
                        false,
                        true,
                        0.3,
                        999999,
                        List.of(
                                Map.of(
                                        "function",
                                        Map.of(
                                                "name",
                                                "search",
                                                "description",
                                                "find",
                                                "parameters",
                                                Map.of("type", "object")))),
                        "c1",
                        "high");
        List<ChatMessage> messages = adapter.messages(request);
        assertEquals(4, messages.size());
        assertEquals("image", messages.get(1).content().getFirst().type());
        assertEquals(2, messages.get(2).content().size());
        assertEquals("text", messages.get(2).content().getFirst().type());
        assertEquals("tool_call", messages.get(2).content().get(1).type());
        assertEquals("tool_result", messages.get(3).content().getFirst().type());

        ChatRequest internal = adapter.chatRequest(request, messages, "OPENAI", 7, 8);
        assertEquals("OPENAI", internal.getPlatform());
        assertEquals(7, internal.getTenantId());
        assertEquals(8, internal.getUserId());
        assertEquals(128000, internal.getMaxOutputTokens());
        assertEquals("search", internal.getTools().getFirst().name());
        assertTrue(adapter.shouldStore(request.store(), request.conversationId()));
    }

    @Test
    void translatesResponsesInputAndRejectsInvalidProtocolInput() {
        OpenAiProtocolAdapter.ResponsesRequest text =
                new OpenAiProtocolAdapter.ResponsesRequest(
                        "gpt", null, "hello", false, false, null, null, null, null, null);
        assertEquals("hello", adapter.messages(text).getFirst().content().getFirst().text());

        OpenAiProtocolAdapter.ResponsesRequest structured =
                new OpenAiProtocolAdapter.ResponsesRequest(
                        "gpt",
                        null,
                        List.of(
                                Map.of(
                                        "role",
                                        "user",
                                        "content",
                                        List.of(Map.of("type", "input_text", "text", "hi")))),
                        false,
                        false,
                        null,
                        null,
                        null,
                        null,
                        null);
        assertEquals("hi", adapter.messages(structured).getFirst().content().getFirst().text());

        OpenAiProtocolAdapter.ChatCompletionRequest empty =
                new OpenAiProtocolAdapter.ChatCompletionRequest(
                        "gpt", null, List.of(), false, false, null, null, null, null, null);
        assertThrows(ResponseStatusException.class, () -> adapter.messages(empty));

        OpenAiProtocolAdapter.ChatCompletionRequest invalidTool =
                new OpenAiProtocolAdapter.ChatCompletionRequest(
                        "gpt",
                        null,
                        List.of(Map.of("role", "user", "content", "hi")),
                        false,
                        false,
                        null,
                        null,
                        List.of(Map.of("function", Map.of("description", "missing name"))),
                        null,
                        null);
        List<ChatMessage> messages = adapter.messages(invalidTool);
        assertThrows(
                ResponseStatusException.class,
                () -> adapter.chatRequest(invalidTool, messages, "OPENAI", 7, 8));
    }

    @Test
    void assemblesCompletionAndResponsesPayloads() {
        ChatResponse response =
                ChatResponse.builder()
                        .success(true)
                        .content("answer")
                        .promptTokens(3)
                        .completionTokens(2)
                        .totalTokens(5)
                        .toolCalls(List.of(new ChatResponse.ToolCall("call1", "search", "{}")))
                        .build();

        Map<String, Object> completion = adapter.completion("gpt", response);
        assertEquals("chat.completion", completion.get("object"));
        assertEquals(5, ((Map<?, ?>) completion.get("usage")).get("total_tokens"));
        assertTrue(completion.toString().contains("tool_calls"));

        Map<String, Object> responses = adapter.response("gpt", response);
        assertEquals("response", responses.get("object"));
        assertEquals(3, ((Map<?, ?>) responses.get("usage")).get("prompt_tokens"));
        assertTrue(responses.toString().contains("output_text"));
        assertTrue(responses.toString().contains("tool_calls"));

        assertEquals(
                "provider down",
                adapter.failureMessage(
                        ChatResponse.builder().errorMessage("provider down").build()));
        assertEquals(
                OpenAiProtocolAdapter.PUBLIC_MODEL_FAILURE,
                adapter.failureMessage(ChatResponse.builder().build()));
    }

    @Test
    void translatesChatAndResponsesStreamEvents() {
        OpenAiProtocolAdapter.StreamTranslator chat =
                adapter.streamTranslator("chat.completion", "gpt");
        ChatResponse delta = ChatResponse.builder().content("hello").build();
        ServerSentEvent<String> deltaEvent = chat.translate(delta, chat.eventType(delta));
        assertEquals("chat.completion", deltaEvent.event());
        assertTrue(deltaEvent.data().contains("\"content\":\"hello\""));
        assertEquals("hello", chat.answer());

        ChatResponse completed = ChatResponse.builder().eventType("COMPLETED").build();
        ServerSentEvent<String> completedEvent =
                chat.translate(completed, chat.eventType(completed));
        assertTrue(completedEvent.data().contains("\"finish_reason\":\"stop\""));
        assertEquals("COMPLETED", chat.terminalType());
        assertEquals("[DONE]", chat.done().data());

        OpenAiProtocolAdapter.StreamTranslator responses =
                adapter.streamTranslator("response.output_text.delta", "gpt");
        ChatResponse tool =
                ChatResponse.builder()
                        .eventType("TOOL_CALL")
                        .toolCallId("call1")
                        .toolName("search")
                        .toolArguments("{}")
                        .build();
        ServerSentEvent<String> toolEvent = responses.translate(tool, responses.eventType(tool));
        assertTrue(
                toolEvent.data().contains("response.function_call_arguments.delta"));

        ChatResponse failed =
                ChatResponse.builder().eventType("FAILED").errorMessage("provider secret").build();
        ServerSentEvent<String> failedEvent =
                responses.translate(failed, responses.eventType(failed));
        assertFalse(failedEvent.data().contains("provider secret"));
        assertTrue(failedEvent.data().contains(OpenAiProtocolAdapter.PUBLIC_MODEL_FAILURE));
        assertEquals("FAILED", responses.terminalType());
    }
}

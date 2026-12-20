package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;

import org.junit.jupiter.api.Test;

/**
 * 验证 Ollama 适配器：缓存模型创建与默认值/动态配置、未配置 baseUrl 时不构建 provider 客户端即被拒。
 */
class OllamaPlatformAdapterTest {
    @Test
    void createsCachedModelsAndHonorsDefaultsAndDynamicConfiguration() {
        OllamaPlatformAdapter adapter =
                new OllamaPlatformAdapter("http://127.0.0.1:11434", "llama3", 0.2, 2);

        assertTrue(adapter.isAvailable());
        assertFalse(adapter.supportsNativeChat());
        assertNotNull(adapter.getChatModel(null));
        assertNotNull(adapter.getStreamingChatModel("default"));
        assertNotNull(adapter.createChatModel(null, "llama3"));
        assertNotNull(adapter.createStreamingChatModel(null, "llama3"));

        PlatformConfig config =
                new PlatformConfig(
                        "OLLAMA", "http://127.0.0.1:11435", null, "llama3", 0.3, 1024, 1);
        ChatModel dynamic = adapter.createChatModel(config, "llama3");
        StreamingChatModel dynamicStream = adapter.createStreamingChatModel(config, "llama3");
        assertNotNull(dynamic);
        assertNotNull(dynamicStream);
        assertThrows(
                IllegalStateException.class,
                () ->
                        adapter.createChatModel(
                                new PlatformConfig(
                                        "OPENAI", "http://localhost", "key", "gpt", 0.2, 10, 1),
                                "gpt"));
        PlatformConfig emptyUrl = new PlatformConfig("OLLAMA", " ", null, "llama3", 0.3, 1024, 1);
        assertThrows(
                IllegalStateException.class, () -> adapter.createChatModel(emptyUrl, "llama3"));
        assertThrows(
                IllegalStateException.class,
                () -> adapter.createStreamingChatModel(emptyUrl, "llama3"));
    }

    @Test
    void rejectsUnconfiguredBaseUrlWithoutBuildingProviderClients() {
        OllamaPlatformAdapter adapter = new OllamaPlatformAdapter("  ", null, null, null);

        assertTrue(!adapter.isAvailable());
        IllegalStateException failure =
                assertThrows(IllegalStateException.class, () -> adapter.getChatModel("llama3"));
        assertTrue(failure.getMessage().contains("OLLAMA"));
        assertTrue(failure.getMessage().contains("llama3"));
        assertTrue(failure.getMessage().contains("not configured"));
        assertThrows(IllegalStateException.class, () -> adapter.getStreamingChatModel("llama3"));
    }
}

package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;

import org.junit.jupiter.api.Test;

/**
 * 验证通用平台适配器：构建 OpenAI 客户端并应用动态重试边界、缺 API key 返回 null、不匹配的动态平台被拒。
 */
class GenericPlatformAdapterTest {
    @Test
    void buildsOpenAiClientsAndAppliesDynamicRetryBounds() {
        GenericPlatformAdapter openai =
                new GenericPlatformAdapter("OPENAI", "http://localhost", "key", "gpt", -3);
        assertTrue(openai.isAvailable());
        assertNotNull(openai.getChatModel(null));
        assertNotNull(openai.getStreamingChatModel("default"));

        PlatformConfig config =
                new PlatformConfig("OPENAI", "http://localhost", "key", "gpt", .4, 100, 99);
        assertNotNull(openai.createChatModel(config, "gpt-config"));
        assertNotNull(openai.createStreamingChatModel(config, "gpt-config-stream"));
        assertNotNull(openai.createChatModel(null, "gpt-null-config"));

        // Generic 适配器不提供原生执行，DeepSeek 由 DeepSeekPlatformAdapter 承担。
        assertFalse(openai.supportsNativeChat());
        assertThrows(UnsupportedOperationException.class, () -> openai.chat(null));
        assertThrows(UnsupportedOperationException.class, () -> openai.stream(null));
    }

    @Test
    void returnsNullWhenApiKeyIsMissingAndRejectsMismatchedDynamicPlatform() {
        GenericPlatformAdapter missing =
                new GenericPlatformAdapter("OPENAI", "http://localhost", " ", "gpt");
        assertTrue(!missing.isAvailable());
        assertNull(missing.getChatModel("gpt"));
        assertNull(missing.getStreamingChatModel("gpt"));

        assertThrows(
                IllegalStateException.class,
                () ->
                        missing.createChatModel(
                                new PlatformConfig(
                                        "DEEPSEEK", "http://localhost", "key", "gpt", .2, 10, 1),
                                "gpt"));
        assertNull(
                missing.createChatModel(
                        new PlatformConfig("OPENAI", "http://localhost", " ", "gpt", .2, 10, 1),
                        "gpt"));
        assertNull(
                missing.createStreamingChatModel(
                        new PlatformConfig("OPENAI", "http://localhost", " ", "gpt", .2, 10, 1),
                        "gpt"));
        GenericPlatformAdapter noDefault =
                new GenericPlatformAdapter("OPENAI", "http://localhost", "key", null);
        assertThrows(IllegalStateException.class, () -> noDefault.getChatModel(null));
        assertThrows(IllegalStateException.class, () -> noDefault.getStreamingChatModel(null));
    }
}

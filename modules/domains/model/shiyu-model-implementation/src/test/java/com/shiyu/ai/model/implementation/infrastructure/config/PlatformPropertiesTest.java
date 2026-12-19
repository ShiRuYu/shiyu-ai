package com.shiyu.ai.model.implementation.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/** 验证平台配置 Map 绑定、历史顶层键兼容与默认值补齐。 */
class PlatformPropertiesTest {

    @Test
    void mapEntriesResolveByCanonicalCodeAndKeepDefaults() {
        PlatformProperties properties = new PlatformProperties();
        Map<String, PlatformProperties.PlatformConfig> platforms = new LinkedHashMap<>();
        PlatformProperties.PlatformConfig openai = new PlatformProperties.PlatformConfig();
        openai.setApiKey("map-key");
        platforms.put("openai", openai);
        PlatformProperties.PlatformConfig custom = new PlatformProperties.PlatformConfig();
        custom.setBaseUrl("https://custom.example/v1");
        custom.setApiKey("custom-key");
        custom.setModel("custom-model");
        platforms.put("custom_platform", custom);
        properties.setPlatforms(platforms);
        properties.init();

        // 部分配置只给 api-key 时，内置 baseUrl 与默认模型保留。
        assertEquals("map-key", properties.getApiKey("OPENAI"));
        assertEquals("https://api.openai.com/v1", properties.config("openai").getBaseUrl());
        assertEquals("gpt-4o-mini", properties.getDefaultModel("OpenAI"));
        // 新平台直接进 Map，未知编码原样大写归一。
        assertEquals("custom-key", properties.getApiKey("CUSTOM_PLATFORM"));
        assertEquals("custom-model", properties.getDefaultModel("custom_platform"));
        // 未配置的已知平台仍有内置默认，未知平台返回 null。
        assertEquals("deepseek-flash", properties.getDefaultModel("DEEPSEEK"));
        assertNull(properties.getApiKey("MISSING"));
        assertNull(properties.config(null));
    }

    @Test
    void legacyTopLevelKeysMergeIntoPlatformMap() {
        PlatformProperties properties = new PlatformProperties();
        PlatformProperties.PlatformConfig deepseek = new PlatformProperties.PlatformConfig();
        deepseek.setApiKey("legacy-key");
        properties.setDeepseek(deepseek);
        PlatformProperties.PlatformConfig siliconflow = new PlatformProperties.PlatformConfig();
        siliconflow.setModel("legacy-model");
        properties.setSiliconflow(siliconflow);
        properties.init();

        assertEquals("legacy-key", properties.getApiKey("DEEPSEEK"));
        assertEquals("https://api.deepseek.com", properties.getDeepseek().getBaseUrl());
        assertEquals("deepseek-flash", properties.getDefaultModel("deepseek"));
        assertEquals("legacy-model", properties.getDefaultModel("SILICON_FLOW"));
        assertEquals("legacy-model", properties.getDefaultModel("siliconflow"));
    }
}

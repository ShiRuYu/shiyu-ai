package com.shiyu.ai.model.implementation.infrastructure.adapter;

import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;

import com.shiyu.ai.model.implementation.infrastructure.service.ModelManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;
import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;
import com.shiyu.ai.model.implementation.domain.port.repository.AiModelRepository;
import com.shiyu.ai.model.implementation.domain.port.repository.AiPlatformRepository;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.shiyu.ai.model.implementation.infrastructure.config.PlatformProperties;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 深覆盖 ModelManager：通用与 Ollama 数据库适配器加载与回退字段、空数据库与空适配器回退、注册表刷新替换、配置重载与懒缓存生命周期、数据库加载失败回退。
 */
class ModelManagerDeepCoverageTest {
    @Test
    void loadsGenericAndOllamaDatabaseAdaptersWithFallbackFields() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties properties = new PlatformProperties();
        properties.setTenantId(3L);
        properties.getOpenai().setApiKey("external-openai");
        properties.init();
        AiPlatformBO openai = platform(1L, "OPENAI", "http://openai");
        AiPlatformBO ollama = platform(2L, "OLLAMA", "http://ollama");
        AiModelBO model = new AiModelBO();
        model.setModelName("gpt-db");
        when(platforms.selectAllEnabled(new TenantId(3L))).thenReturn(List.of(openai, ollama));
        when(models.selectDefaultByPlatformId(new TenantId(3L), 1L)).thenReturn(model);
        when(models.selectDefaultByPlatformId(new TenantId(3L), 2L))
                .thenThrow(new IllegalStateException("db"));
        when(platforms.selectDefault(new TenantId(3L))).thenReturn(openai);

        ModelManager manager = new ModelManager(platforms, models, properties);
        manager.reloadFromDb();
        assertTrue(manager.isDbLoaded());
        assertEquals("OPENAI", manager.defaultPlatform());
        assertEquals("gpt-db", manager.getDefaultModelName("OPENAI"));
        assertTrue(manager.isPlatformAvailable("OPENAI"));
        assertFalse(manager.getAvailablePlatforms().isEmpty());
        assertEquals("OPENAI", manager.resolvePlatform("gpt-db"));
        assertEquals("OPENAI", manager.resolvePlatform(" "));
        assertNull(manager.getDefaultModelName("MISSING"));

        PlatformConfig config =
                new PlatformConfig("OPENAI", "http://override", "key", "configured", .2, 10, 1);
        assertTrue(manager.getChatModel(config, "gpt-db") != null);
        assertTrue(manager.getStreamingChatModel(config, null) != null);
        manager.refreshCache("MISSING");
    }

    @Test
    void handlesEmptyDatabaseAndEmptyAdapterFallbacks() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties properties = new PlatformProperties();
        properties.setTenantId(4L);
        when(platforms.selectAllEnabled(new TenantId(4L))).thenReturn(List.of());
        ModelManager manager = new ModelManager(platforms, models, properties);
        manager.reloadFromDb();
        assertFalse(manager.isDbLoaded());
        // 未配置默认平台时，按平台标识排序取第一个：硬编码的 5 个默认平台中 DEEPSEEK 排最前。
        assertEquals("DEEPSEEK", manager.getDefaultPlatform());
        assertTrue(manager.availableModels().size() >= 5);
        manager.getAdapter("OPENAI");
        verify(platforms, times(1)).selectAllEnabled(new TenantId(4L));

        PlatformProperties noTenant = new PlatformProperties();
        ModelManager empty = new ModelManager(platforms, models, noTenant);
        // 该管理器从未加载过适配器（构造器不调 reloadFromDb），无任何可用平台时返回固定兜底。
        assertEquals("SILICON_FLOW", empty.getDefaultPlatform());
        assertThrows(IllegalArgumentException.class, () -> empty.getAdapter("missing"));
    }

    @Test
    void refreshesAndReplacesRegisteredAdapters() {
        ModelManager manager =
                new ModelManager(
                        mock(AiPlatformRepository.class),
                        mock(AiModelRepository.class),
                        new PlatformProperties());
        ModelAdapter adapter = mock(ModelAdapter.class);
        when(adapter.getPlatformType()).thenReturn("CUSTOM");
        when(adapter.getDefaultModelName()).thenReturn("");
        when(adapter.isAvailable()).thenReturn(false);
        manager.registerAdapter(adapter);
        assertEquals("CUSTOM", manager.getAllAdapters().get("CUSTOM").getPlatformType());
        assertTrue(
                manager.availableModels().stream().anyMatch(value -> "CUSTOM".equals(value.id())));
        assertFalse(manager.isPlatformAvailable("CUSTOM"));
        manager.refreshAllCache();
        manager.unregisterAdapter("CUSTOM");
        assertFalse(manager.isPlatformAvailable("CUSTOM"));
    }

    @Test
    void validatesConfigOverloadsAndLazyCacheLifecycle() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties properties = new PlatformProperties();
        ModelManager manager = new ModelManager(platforms, models, properties);
        assertThrows(
                IllegalArgumentException.class, () -> manager.getChatModel((PlatformConfig) null));
        assertThrows(
                IllegalArgumentException.class,
                () -> manager.getStreamingChatModel((PlatformConfig) null));
        assertThrows(
                IllegalArgumentException.class, () -> manager.getChatModel("UNKNOWN", "model"));
        assertThrows(
                IllegalArgumentException.class,
                () -> manager.getStreamingChatModel("UNKNOWN", "model"));
        manager.markDirty();
        assertFalse(manager.isDbLoaded());
        assertTrue(manager.getAllAdapters().isEmpty() || manager.getAllAdapters().size() >= 5);
        manager.refreshAllCache();
    }

    @Test
    void fallsBackWhenDatabaseLoadFailsAndCoversOptionalConfigValues() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties properties = new PlatformProperties();
        properties.setTenantId(9L);
        properties.getDeepseek().setBaseUrl("http://deepseek");
        properties.getDeepseek().setModel("deep-model");
        when(platforms.selectAllEnabled(new TenantId(9L)))
                .thenThrow(new IllegalStateException("database down"));
        when(platforms.selectDefault(new TenantId(9L)))
                .thenThrow(new IllegalStateException("database down"));

        ModelManager manager = new ModelManager(platforms, models, properties);
        manager.reloadFromDb();

        assertFalse(manager.isDbLoaded());
        assertTrue(manager.getAllAdapters().containsKey("DEEPSEEK"));
        assertEquals("DEEPSEEK", manager.resolvePlatform("deep-model"));
        manager.refreshCache("DEEPSEEK");
        manager.unregisterAdapter("MISSING");
    }

    @Test
    void handlesNullPlatformListAndConfigModelFallback() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties properties = new PlatformProperties();
        properties.setTenantId(10L);
        when(platforms.selectAllEnabled(new TenantId(10L))).thenReturn(null);
        ModelManager manager = new ModelManager(platforms, models, properties);
        manager.reloadFromDb();
        PlatformConfig config =
                new PlatformConfig("OPENAI", null, null, "gpt-4o", null, null, null);
        assertThrows(IllegalStateException.class, () -> manager.getChatModel(config));
        assertThrows(IllegalStateException.class, () -> manager.getStreamingChatModel(config));
    }

    private AiPlatformBO platform(long id, String code, String url) {
        AiPlatformBO value = new AiPlatformBO();
        value.setId(id);
        value.setCode(code);
        value.setName(code);
        value.setBaseUrl(url);
        return value;
    }
}

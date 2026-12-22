package com.shiyu.ai.model.implementation.infrastructure.adapter;

import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;

import com.shiyu.ai.model.implementation.infrastructure.service.ModelManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;
import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;
import com.shiyu.ai.model.implementation.domain.port.repository.AiModelRepository;
import com.shiyu.ai.model.implementation.domain.port.repository.AiPlatformRepository;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.shiyu.ai.model.implementation.infrastructure.adapter.impl.DeepSeekPlatformAdapter;
import com.shiyu.ai.model.implementation.infrastructure.adapter.impl.OllamaPlatformAdapter;
import com.shiyu.ai.model.implementation.infrastructure.config.PlatformProperties;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证 ModelManager：适配器查找不回退他人租户平台、配置租户绑定、DeepSeek 数据库刷新与硬编码目录解析、按 adapterType 选型、畸形平台跳过不丢有效项、数据库不可用回退默认、可路由模型由租户平台与模型行派生。
 */
class ModelManagerTest {
    @Test
    void adapterLookupNeverFallsBackToAnotherTenantsPlatform() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.getOpenai().setApiKey("tenant-nine-key");
        props.init();
        AiPlatformBO owner = new AiPlatformBO();
        owner.setId(1L);
        owner.setCode("OPENAI");
        owner.setBaseUrl("http://tenant-nine.test/v1");
        when(platforms.selectAllEnabled(new TenantId(9L))).thenReturn(List.of(owner));
        AiModelBO ownerModel = new AiModelBO();
        ownerModel.setModelName("private-nine-model");
        when(models.selectDefaultByPlatformId(new TenantId(9L), 1L)).thenReturn(ownerModel);
        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();

        TenantScope.withTenant(new TenantId(10L), () -> {
            assertThrows(IllegalArgumentException.class, () -> manager.getAdapter("OPENAI"));
            return null;
        });

        AiPlatformBO other = new AiPlatformBO();
        other.setId(2L);
        other.setCode("OPENAI");
        other.setBaseUrl("http://tenant-ten.test/v1");
        other.setStatus(1);
        when(platforms.selectByCode(new TenantId(10L), "OPENAI")).thenReturn(other);
        when(platforms.selectAllEnabled(new TenantId(10L))).thenReturn(List.of(other));
        when(platforms.selectDefault(new TenantId(10L))).thenReturn(other);
        AiModelBO otherModel = new AiModelBO();
        otherModel.setModelName("private-ten-model");
        when(models.selectDefaultByPlatformId(new TenantId(10L), 2L)).thenReturn(otherModel);

        String selected = TenantScope.withTenant(new TenantId(10L),
                () -> manager.getAdapter("OPENAI").getDefaultModelName());
        assertEquals("private-ten-model", selected);
        assertFalse(TenantScope.withTenant(new TenantId(10L),
                () -> manager.getAdapter("OPENAI").isAvailable()));
        assertEquals("private-ten-model", TenantScope.withTenant(new TenantId(10L),
                () -> manager.availableModels().getFirst().id()));
        assertEquals("OPENAI", TenantScope.withTenant(new TenantId(10L),
                manager::getDefaultPlatform));
        assertEquals("private-nine-model", manager.getAdapter("OPENAI").getDefaultModelName());
    }

    @Test
    void bindsConfiguredTenantForStartupAndLazyRepositoryReads() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.init();
        AiPlatformBO platform = new AiPlatformBO();
        platform.setId(7L);
        platform.setCode("OPENAI");
        platform.setBaseUrl("https://93.184.216.34/v1");
        when(platforms.selectAllEnabled(new TenantId(9L))).thenAnswer(invocation -> {
            assertEquals(new TenantId(9L), TenantScope.require());
            return List.of(platform);
        });
        when(models.selectDefaultByPlatformId(new TenantId(9L), 7L)).thenAnswer(invocation -> {
            assertEquals(new TenantId(9L), TenantScope.require());
            return null;
        });
        when(platforms.selectDefault(new TenantId(9L))).thenAnswer(invocation -> {
            assertEquals(new TenantId(9L), TenantScope.require());
            return platform;
        });

        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();
        assertTrue(manager.isDbLoaded());
        assertEquals("OPENAI", manager.getDefaultPlatform());
        assertTrue(TenantScope.current().isEmpty());
    }

    @Test
    void refreshesDeepSeekAdapterFromDatabase() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.init();
        AiPlatformBO platform = new AiPlatformBO();
        platform.setId(2L);
        platform.setCode("DEEPSEEK");
        platform.setBaseUrl("https://api.deepseek.com");
        platform.setApiKey("test-only-key");
        when(platforms.selectAllEnabled(new TenantId(9))).thenReturn(List.of(platform));
        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();
        ModelAdapter adapter = manager.getAdapter("DEEPSEEK");
        assertInstanceOf(DeepSeekPlatformAdapter.class, adapter);
        assertTrue(adapter.supportsNativeChat());
        assertTrue(adapter.isAvailable());
        // 数据库无默认模型行时，配置侧默认模型名保持为空，目录条目回退平台代码，
        // 与入体系前 Generic 注册条目的可观测行为一致。
        assertNull(adapter.getDefaultModelName());
        assertTrue(
                manager.availableModels().stream()
                        .anyMatch(
                                value ->
                                        "DEEPSEEK".equals(value.id())
                                                && "DEEPSEEK".equals(value.platform())));
        platform.setApiKey("");
        manager.markDirty();
        assertFalse(manager.getAdapter("DEEPSEEK").isAvailable());
    }

    @Test
    void hardcodedDeepSeekAdapterKeepsCatalogResolutionAndDefaultPlatform() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(null);
        props.getDeepseek().setApiKey("test-only-key");
        props.init();
        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();

        ModelAdapter adapter = manager.getAdapter("DEEPSEEK");
        assertInstanceOf(DeepSeekPlatformAdapter.class, adapter);
        assertTrue(adapter.supportsNativeChat());
        assertTrue(adapter.isAvailable());
        assertEquals("deepseek-flash", adapter.getDefaultModelName());
        // 三条活路径：模型目录含 DeepSeek 模型、按模型名解析平台、默认平台兜底。
        assertTrue(
                manager.availableModels().stream()
                        .anyMatch(
                                value ->
                                        "deepseek-flash".equals(value.id())
                                                && "DEEPSEEK".equals(value.platform())));
        assertEquals("DEEPSEEK", manager.resolvePlatform("deepseek-flash"));
        assertEquals("DEEPSEEK", manager.getDefaultPlatform());
        // 平台代码大小写不敏感查找与入体系前的 DeepSeek 特判拦截一致。
        assertSame(adapter, manager.getAdapter("deepseek"));
    }

    @Test
    void loadsDatabaseAdaptersAndRoutesByModel() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.getOpenai().setApiKey("key");
        props.init();
        AiPlatformBO platform = new AiPlatformBO();
        platform.setId(1L);
        platform.setCode("OPENAI");
        platform.setName("OpenAI");
        platform.setBaseUrl("http://openai");
        AiModelBO model = new AiModelBO();
        model.setModelName("gpt-test");
        when(platforms.selectAllEnabled(new TenantId(9L))).thenReturn(List.of(platform));
        when(models.selectDefaultByPlatformId(new TenantId(9L), 1L)).thenReturn(model);
        when(platforms.selectDefault(new TenantId(9L))).thenReturn(platform);
        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();
        assertTrue(manager.isDbLoaded());
        assertEquals("OPENAI", manager.getDefaultPlatform());
        assertEquals("gpt-test", manager.getDefaultModelName("OPENAI"));
        assertEquals("OPENAI", manager.resolvePlatform("gpt-test"));
        assertTrue(manager.getAvailablePlatforms().contains("OPENAI"));
        assertTrue(manager.availableModels().stream().anyMatch(x -> x.platform().equals("OPENAI")));
        PlatformConfig config =
                new PlatformConfig("OPENAI", "http://openai", "key", "gpt-test", .7, 10, 1);
        assertNotNull(manager.getChatModel(config));
        assertNotNull(manager.getStreamingChatModel(config));
        manager.markDirty();
        assertFalse(manager.isDbLoaded());
        assertNotNull(manager.getAdapter("OPENAI"));
        manager.refreshCache("OPENAI");
        manager.refreshAllCache();
        manager.unregisterAdapter("OPENAI");
        assertFalse(manager.isPlatformAvailable("OPENAI"));
        assertThrows(IllegalArgumentException.class, () -> manager.getAdapter("MISSING"));
    }

    @Test
    void selectsAdapterByConfiguredAdapterTypeInsteadOfPlatformCode() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.init();

        AiPlatformBO platform = new AiPlatformBO();
        platform.setId(7L);
        platform.setCode("LOCAL_OLLAMA");
        platform.setName("本地 Ollama");
        platform.setBaseUrl("http://localhost:11434");
        platform.setAdapterType("OLLAMA");
        AiModelBO model = new AiModelBO();
        model.setModelName("llama3");

        when(platforms.selectAllEnabled(new TenantId(9L))).thenReturn(List.of(platform));
        when(models.selectDefaultByPlatformId(new TenantId(9L), 7L)).thenReturn(model);
        when(platforms.selectDefault(new TenantId(9L))).thenReturn(platform);

        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();

        assertInstanceOf(OllamaPlatformAdapter.class, manager.getAdapter("LOCAL_OLLAMA"));
    }

    @Test
    void skipsMalformedPlatformWithoutDiscardingValidDatabaseAdapters() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.init();

        AiPlatformBO valid = new AiPlatformBO();
        valid.setId(8L);
        valid.setCode("VALID");
        valid.setName("有效平台");
        valid.setBaseUrl("http://valid");
        valid.setAdapterType("OPENAI_COMPATIBLE");
        AiPlatformBO malformed = new AiPlatformBO();
        malformed.setId(9L);
        malformed.setCode("BROKEN");
        malformed.setName("错误平台");
        malformed.setBaseUrl("http://broken");
        malformed.setAdapterType("UNKNOWN");

        when(platforms.selectAllEnabled(new TenantId(9L))).thenReturn(List.of(valid, malformed));
        when(platforms.selectDefault(new TenantId(9L))).thenReturn(valid);

        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();

        assertTrue(manager.isDbLoaded());
        assertNotNull(manager.getAdapter("VALID"));
        assertThrows(IllegalArgumentException.class, () -> manager.getAdapter("BROKEN"));
    }

    @Test
    void skipsPlatformWithMissingCodeWithoutDiscardingValidDatabaseAdapters() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.init();

        AiPlatformBO valid = new AiPlatformBO();
        valid.setId(10L);
        valid.setCode("VALID");
        valid.setName("有效平台");
        valid.setBaseUrl("http://valid");
        AiPlatformBO missingCode = new AiPlatformBO();
        missingCode.setId(11L);
        missingCode.setName("缺少编码");
        missingCode.setBaseUrl("http://broken");

        when(platforms.selectAllEnabled(new TenantId(9L))).thenReturn(List.of(valid, missingCode));

        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();

        assertTrue(manager.isDbLoaded());
        assertNotNull(manager.getAdapter("VALID"));
    }

    @Test
    void selectsAdapterByAdapterTypeForStandaloneConfiguration() {
        ModelManager manager =
                new ModelManager(
                        mock(AiPlatformRepository.class),
                        mock(AiModelRepository.class),
                        new PlatformProperties());
        PlatformConfig config =
                new PlatformConfig(
                        "LOCAL", "OLLAMA", "http://localhost:11434", null, "llama3", .7, 128, 1);

        assertNotNull(manager.getChatModel(config));
    }

    @Test
    void doesNotReuseOllamaAdapterForExplicitOpenAiCompatibleConfiguration() {
        ModelManager manager =
                new ModelManager(
                        mock(AiPlatformRepository.class),
                        mock(AiModelRepository.class),
                        new PlatformProperties());
        manager.registerAdapter(
                new OllamaPlatformAdapter("http://localhost:11434", "llama3", .7, 1));
        PlatformConfig config =
                new PlatformConfig(
                        "OLLAMA",
                        "OPENAI_COMPATIBLE",
                        "http://openai",
                        "key",
                        "gpt-test",
                        .7,
                        128,
                        1);

        assertNotNull(manager.getChatModel(config));
    }

    @Test
    void fallsBackToDefaultsWhenDatabaseUnavailableAndSupportsRegistration() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(null);
        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();
        assertFalse(manager.isDbLoaded());
        // 未配置默认平台时，按平台标识排序取第一个：硬编码的 5 个默认平台中 DEEPSEEK 排最前。
        assertEquals("DEEPSEEK", manager.getDefaultPlatform());
        ModelAdapter adapter = mock(ModelAdapter.class);
        when(adapter.getPlatformType()).thenReturn("CUSTOM");
        when(adapter.isAvailable()).thenReturn(true);
        when(adapter.getDefaultModelName()).thenReturn("custom-model");
        manager.registerAdapter(adapter);
        assertTrue(manager.isPlatformAvailable("CUSTOM"));
        assertEquals("CUSTOM", manager.resolvePlatform("custom-model"));
        manager.unregisterAdapter("CUSTOM");
        verify(adapter).clearCache();
        assertThrows(
                IllegalArgumentException.class, () -> manager.getChatModel((PlatformConfig) null));
    }

    @Test
    void defaultPlatformIsStableAcrossCallsAndRegistrationOrder() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(null);
        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();
        assertFalse(manager.isDbLoaded());
        // 多次调用必须稳定返回同一个默认平台。
        for (int i = 0; i < 20; i++) {
            assertEquals("DEEPSEEK", manager.getDefaultPlatform());
        }

        // 注册顺序不同也不应改变默认平台：按平台标识排序后取第一个。
        ModelManager first = new ModelManager(platforms, models, props);
        ModelManager second = new ModelManager(platforms, models, props);
        ModelAdapter zebra = mock(ModelAdapter.class);
        when(zebra.getPlatformType()).thenReturn("ZEBRA");
        ModelAdapter alpha = mock(ModelAdapter.class);
        when(alpha.getPlatformType()).thenReturn("ALPHA");
        first.registerAdapter(zebra);
        first.registerAdapter(alpha);
        second.registerAdapter(alpha);
        second.registerAdapter(zebra);
        assertEquals("ALPHA", first.getDefaultPlatform());
        assertEquals("ALPHA", second.getDefaultPlatform());
    }
    @Test
    void routableModelsDerivesFromTenantPlatformAndModelRows() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.init();
        AiPlatformBO custom = new AiPlatformBO();
        custom.setId(3L);
        custom.setCode("CUSTOM");
        custom.setAvailableModels("[\"listed-model\", \"row-model\"]");
        when(platforms.selectAllEnabled(new TenantId(9L))).thenReturn(List.of(custom));
        AiModelBO row = new AiModelBO();
        row.setModelName("row-model");
        AiModelBO second = new AiModelBO();
        second.setModelName("second-model");
        when(models.selectByPlatformId(new TenantId(9L), 3L)).thenReturn(List.of(row, second));
        when(platforms.selectAllEnabled(new TenantId(10L))).thenReturn(List.of());
        ModelManager manager = new ModelManager(platforms, models, props);

        assertEquals(
                List.of("row-model", "second-model", "listed-model"),
                manager.routableModels(new TenantId(9L)).stream()
                        .map(descriptor -> descriptor.id())
                        .toList());
        assertTrue(
                manager.routableModels(new TenantId(9L)).stream()
                        .allMatch(descriptor -> "CUSTOM".equals(descriptor.platform())));
        // 其他租户无平台行时目录为空，不借用配置租户的平台。
        assertTrue(manager.routableModels(new TenantId(10L)).isEmpty());
    }

    @Test
    void skipsPrivateBaseUrlPlatformAtCallTimeExceptOllama() {
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelRepository models = mock(AiModelRepository.class);
        PlatformProperties props = new PlatformProperties();
        props.setTenantId(9L);
        props.init();
        // 直插数据库的非 Ollama 平台指向内网：调用侧复核拦截，reload 时跳过该平台。
        AiPlatformBO intranet = new AiPlatformBO();
        intranet.setId(11L);
        intranet.setCode("INTRANET");
        intranet.setBaseUrl("http://10.0.0.1:8080/v1");
        intranet.setAdapterType("OPENAI_COMPATIBLE");
        when(platforms.selectAllEnabled(new TenantId(9L))).thenReturn(List.of(intranet));
        ModelManager manager = new ModelManager(platforms, models, props);
        manager.reloadFromDb();
        assertTrue(manager.isDbLoaded());
        assertTrue(manager.getAllAdapters().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> manager.getAdapter("INTRANET"));

        // 动态配置同样复核；Ollama 本地地址放行。
        PlatformConfig intranetConfig = new PlatformConfig(
                "OPENAI", "http://127.0.0.1:9999/v1", "key", "gpt-test", .7, 10, 1);
        assertThrows(IllegalArgumentException.class,
                () -> manager.getChatModel(intranetConfig));
        PlatformConfig ollamaConfig = new PlatformConfig(
                "LOCAL_OLLAMA", "OLLAMA", "http://localhost:11434", "", "llama3", .7, 10, 1);
        assertNotNull(manager.getChatModel(ollamaConfig));
    }

}

package com.shiyu.ai.model.implementation.application.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.implementation.application.service.impl.AiModelServiceImpl;
import com.shiyu.ai.model.implementation.application.service.impl.AiPlatformServiceImpl;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;
import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;
import com.shiyu.ai.model.implementation.domain.port.repository.AiModelRepository;
import com.shiyu.ai.model.implementation.domain.port.repository.AiPlatformRepository;
import com.shiyu.ai.model.implementation.infrastructure.config.PlatformProperties;
import com.shiyu.ai.model.implementation.web.request.AiModelRequest;
import com.shiyu.ai.model.implementation.web.request.AiPlatformRequest;
import com.shiyu.ai.model.implementation.web.response.AiModelResponse;
import com.shiyu.ai.model.implementation.web.response.AiPlatformResponse;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.List;

/**
 * 验证模型目录服务：平台配置缺 code 被拒与默认值解析、平台查询租户范围与 API key 处理、更新时保留或显式清除已存 key、模型创建更新填平台并清默认。
 */
class ModelCatalogServiceTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(81), new UserId(82), false);

    @Test
    void platformPropertiesRejectsMissingCodeAndResolvesDefaults() {
        PlatformProperties properties = new PlatformProperties();
        properties.init();

        assertNull(properties.getDefaultModel(null));
        assertEquals("gpt-4o-mini", properties.getDefaultModel("openai"));
    }

    @Test
    void platformServiceScopesQueriesAndHandlesDefaultsAndApiKeys() throws Exception {
        AiPlatformRepository repository = mock(AiPlatformRepository.class);
        PlatformProperties properties = new PlatformProperties();
        properties.getDeepseek().setApiKey("secret");
        AiPlatformServiceImpl service =
                inject(new AiPlatformServiceImpl(), "aiPlatformRepository", repository);
        inject(service, "platformProperties", properties);

        AiPlatformBO platform = new AiPlatformBO();
        platform.setId(1L);
        platform.setName("DeepSeek");
        platform.setCode("DEEPSEEK");
        platform.setIsDefault("Y");
        AiPlatformResponse response = new AiPlatformResponse();
        response.setCode("DEEPSEEK");
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AiPlatformBO.class), eq(AiPlatformResponse.class)))
                    .thenReturn(response);
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AiPlatformRequest.class), eq(AiPlatformBO.class)))
                    .thenReturn(platform);
            when(repository.selectPage(ACTOR.tenantId(), 1, 10, "deep", "deepseek"))
                    .thenReturn(new PageData<>(List.of(platform), 1L));
            when(repository.selectAllEnabled(ACTOR.tenantId())).thenReturn(List.of(platform));
            when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(platform);
            when(repository.selectByCode(ACTOR.tenantId(), "DEEPSEEK")).thenReturn(platform);
            when(repository.selectDefault(ACTOR.tenantId())).thenReturn(platform);
            when(repository.create(eq(ACTOR.tenantId()), any())).thenReturn(platform);
            when(repository.update(eq(ACTOR.tenantId()), any())).thenReturn(platform);

            assertEquals(
                    "DEEPSEEK",
                    service.pageResponse(ACTOR, 1, 10, "deep", "deepseek")
                            .getItems()
                            .get(0)
                            .getCode());
            assertEquals(1, service.enabledResponse(ACTOR).size());
            assertNotNull(service.detailResponse(ACTOR, 1L));
            assertNotNull(service.codeResponse(ACTOR, "DEEPSEEK"));
            assertNotNull(service.defaultResponse(ACTOR));

            AiPlatformRequest request = new AiPlatformRequest();
            request.setName("DeepSeek");
            request.setCode("DEEPSEEK");
            request.setIsDefault("Y");
            assertNotNull(service.createResponse(ACTOR, request));
            ArgumentCaptor<AiPlatformBO> createdPlatform =
                    ArgumentCaptor.forClass(AiPlatformBO.class);
            verify(repository).create(eq(ACTOR.tenantId()), createdPlatform.capture());
            assertEquals("OPENAI_COMPATIBLE", createdPlatform.getValue().getAdapterType());
            assertNotNull(service.updateResponse(ACTOR, 1L, request));
            assertNotNull(service.setDefaultResponse(ACTOR, 1L));
            service.deleteById(ACTOR, 1L);
            service.getOptions(ACTOR);
            verify(repository, atLeastOnce()).clearDefaultExcept(eq(ACTOR.tenantId()), anyLong());
            when(repository.selectById(ACTOR.tenantId(), 99L)).thenReturn(null);
            IllegalArgumentException missingPlatform =
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> service.setDefaultResponse(ACTOR, 99L));
            assertEquals("平台不存在: 99", missingPlatform.getMessage());
        }
    }

    @Test
    void platformUpdatePreservesStoredApiKeyWhenRequestOmitsIt() throws Exception {
        AiPlatformRepository repository = mock(AiPlatformRepository.class);
        AiPlatformServiceImpl service =
                inject(new AiPlatformServiceImpl(), "aiPlatformRepository", repository);
        inject(service, "platformProperties", new PlatformProperties());

        AiPlatformBO mappedRequest = new AiPlatformBO();
        mappedRequest.setName("DeepSeek");
        mappedRequest.setCode("DEEPSEEK");
        mappedRequest.setAdapterType("OPENAI_COMPATIBLE");
        mappedRequest.setApiKey("");
        AiPlatformBO existing = new AiPlatformBO();
        existing.setId(1L);
        existing.setCode("DEEPSEEK");
        existing.setApiKey("stored-secret");
        AiPlatformResponse response = new AiPlatformResponse();

        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(existing);
        when(repository.update(eq(ACTOR.tenantId()), any(AiPlatformBO.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AiPlatformRequest.class), eq(AiPlatformBO.class)))
                    .thenReturn(mappedRequest);
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AiPlatformBO.class), eq(AiPlatformResponse.class)))
                    .thenReturn(response);

            AiPlatformRequest request = new AiPlatformRequest();
            request.setName("DeepSeek");
            request.setCode("DEEPSEEK");
            request.setAdapterType("OPENAI_COMPATIBLE");
            service.updateResponse(ACTOR, 1L, request);
        }

        ArgumentCaptor<AiPlatformBO> updated = ArgumentCaptor.forClass(AiPlatformBO.class);
        verify(repository).update(eq(ACTOR.tenantId()), updated.capture());
        assertEquals("stored-secret", updated.getValue().getApiKey());
    }

    @Test
    void platformUpdateClearsStoredApiKeyOnlyWhenExplicitlyRequested() throws Exception {
        AiPlatformRepository repository = mock(AiPlatformRepository.class);
        AiPlatformServiceImpl service =
                inject(new AiPlatformServiceImpl(), "aiPlatformRepository", repository);
        inject(service, "platformProperties", new PlatformProperties());
        AiPlatformBO mappedRequest = new AiPlatformBO();
        mappedRequest.setName("DeepSeek");
        mappedRequest.setCode("DEEPSEEK");
        mappedRequest.setAdapterType("OPENAI_COMPATIBLE");
        AiPlatformBO existing = new AiPlatformBO();
        existing.setId(1L);
        existing.setApiKey("stored-secret");
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(existing);
        when(repository.update(eq(ACTOR.tenantId()), any(AiPlatformBO.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(
                    any(AiPlatformRequest.class), eq(AiPlatformBO.class)))
                    .thenReturn(mappedRequest);
            mapper.when(() -> MapstructUtils.convert(
                    any(AiPlatformBO.class), eq(AiPlatformResponse.class)))
                    .thenReturn(new AiPlatformResponse());
            AiPlatformRequest request = new AiPlatformRequest();
            request.setName("DeepSeek");
            request.setCode("DEEPSEEK");
            request.setClearApiKey(true);
            service.updateResponse(ACTOR, 1L, request);
        }
        ArgumentCaptor<AiPlatformBO> updated = ArgumentCaptor.forClass(AiPlatformBO.class);
        verify(repository).update(eq(ACTOR.tenantId()), updated.capture());
        assertEquals("", updated.getValue().getApiKey());
    }

    @Test
    void modelServiceFillsPlatformAndClearsDefaultOnCreateAndUpdate() throws Exception {
        AiModelRepository repository = mock(AiModelRepository.class);
        AiPlatformRepository platforms = mock(AiPlatformRepository.class);
        AiModelServiceImpl service =
                inject(new AiModelServiceImpl(), "aiModelRepository", repository);
        inject(service, "aiPlatformRepository", platforms);
        AiPlatformBO platform = new AiPlatformBO();
        platform.setId(2L);
        platform.setName("OpenAI");
        AiModelBO model = new AiModelBO();
        model.setId(3L);
        model.setPlatformId(2L);
        model.setModelName("gpt");
        model.setIsDefault("Y");
        AiModelResponse response = new AiModelResponse();
        response.setPlatformName("OpenAI");
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AiModelBO.class), eq(AiModelResponse.class)))
                    .thenReturn(response);
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(AiModelRequest.class), eq(AiModelBO.class)))
                    .thenReturn(model);
            when(platforms.selectById(ACTOR.tenantId(), 2L)).thenReturn(platform);
            when(repository.selectPage(ACTOR.tenantId(), 2L, 1, 10))
                    .thenReturn(new PageData<>(List.of(model), 1L));
            when(repository.selectByPlatformId(ACTOR.tenantId(), 2L)).thenReturn(List.of(model));
            when(platforms.selectByCode(ACTOR.tenantId(), "OPENAI")).thenReturn(platform);
            when(repository.selectById(ACTOR.tenantId(), 3L)).thenReturn(model);
            when(repository.selectDefaultByPlatformId(ACTOR.tenantId(), 2L)).thenReturn(model);
            when(repository.create(eq(ACTOR.tenantId()), any())).thenReturn(model);
            when(repository.update(eq(ACTOR.tenantId()), any())).thenReturn(model);

            assertEquals(
                    "OpenAI",
                    service.pageResponse(ACTOR, 2L, 1, 10).getItems().get(0).getPlatformName());
            assertEquals(1, service.byPlatformResponse(ACTOR, 2L).size());
            assertEquals(1, service.byPlatformCodeResponse(ACTOR, "OPENAI").size());
            assertNotNull(service.detailResponse(ACTOR, 3L));
            assertNotNull(service.defaultResponse(ACTOR, 2L));

            AiModelRequest request = new AiModelRequest();
            request.setPlatformId(2L);
            request.setModelName("gpt");
            request.setIsDefault("Y");
            assertNotNull(service.createResponse(ACTOR, request));
            assertNotNull(service.updateResponse(ACTOR, 3L, request));
            assertNotNull(service.setDefaultResponse(ACTOR, 3L));
            service.deleteById(ACTOR, 3L);
            service.deleteByIds(ACTOR, List.of(3L));
            service.getOptions(ACTOR, 2L);
            verify(repository, atLeastOnce())
                    .clearDefaultExcept(eq(ACTOR.tenantId()), eq(2L), any());
            when(repository.selectById(ACTOR.tenantId(), 99L)).thenReturn(null);
            IllegalArgumentException missingModel =
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> service.setDefaultResponse(ACTOR, 99L));
            assertEquals("模型不存在: 99", missingModel.getMessage());
            when(platforms.selectByCode(ACTOR.tenantId(), "MISSING")).thenReturn(null);
            assertTrue(service.byPlatformCodeResponse(ACTOR, "MISSING").isEmpty());
        }
    }

    @Test
    void platformSaveRejectsPrivateBaseUrlExceptOllamaLocalDeployment() throws Exception {
        AiPlatformRepository repository = mock(AiPlatformRepository.class);
        AiPlatformServiceImpl service =
                inject(new AiPlatformServiceImpl(), "aiPlatformRepository", repository);
        inject(service, "platformProperties", new PlatformProperties());
        when(repository.create(eq(ACTOR.tenantId()), any(AiPlatformBO.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(repository.update(eq(ACTOR.tenantId()), any(AiPlatformBO.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        AiPlatformBO existingOllama = new AiPlatformBO();
        existingOllama.setId(5L);
        existingOllama.setCode("LOCAL_OLLAMA");
        existingOllama.setAdapterType("OLLAMA");
        existingOllama.setBaseUrl("http://localhost:11434");
        existingOllama.setApiKey("stored-secret");
        when(repository.selectById(ACTOR.tenantId(), 5L)).thenReturn(existingOllama);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(
                            any(AiPlatformRequest.class), eq(AiPlatformBO.class)))
                    .thenAnswer(invocation -> {
                        AiPlatformRequest request = invocation.getArgument(0);
                        AiPlatformBO bo = new AiPlatformBO();
                        bo.setName(request.getName());
                        bo.setCode(request.getCode());
                        bo.setAdapterType(request.getAdapterType());
                        bo.setBaseUrl(request.getBaseUrl());
                        bo.setApiKey(request.getApiKey());
                        return bo;
                    });
            mapper.when(() -> MapstructUtils.convert(
                            any(AiPlatformBO.class), eq(AiPlatformResponse.class)))
                    .thenReturn(new AiPlatformResponse());

            // 非 Ollama 平台指向回环/CGNAT/ULA/userinfo/非 http 均在落库前拒绝。
            for (String baseUrl : List.of(
                    "http://127.0.0.1:11434/v1",
                    "http://100.64.0.1/v1",
                    "http://[fd00::1]/v1",
                    "https://user:secret@93.184.216.34/v1",
                    "ftp://93.184.216.34/v1")) {
                assertThrows(IllegalArgumentException.class, () -> service.createResponse(
                        ACTOR, platformRequest("CUSTOM", "OPENAI_COMPATIBLE", baseUrl)), baseUrl);
            }
            // Ollama 本地部署放行回环与局域网，但元数据地址恒拒绝；
            // DEEPSEEK 编码实际走原生适配器，写 OLLAMA 类型也不放行本地地址。
            assertThrows(IllegalArgumentException.class, () -> service.createResponse(
                    ACTOR, platformRequest("LOCAL_OLLAMA", "OLLAMA",
                            "http://169.254.169.254/latest/meta-data")));
            assertThrows(IllegalArgumentException.class, () -> service.createResponse(
                    ACTOR, platformRequest("DEEPSEEK", "OLLAMA", "http://localhost:11434")));
            verify(repository, never()).create(any(), any());

            assertNotNull(service.createResponse(ACTOR, platformRequest(
                    "LOCAL_OLLAMA", "OLLAMA", "http://localhost:11434")));
            assertNotNull(service.createResponse(ACTOR, platformRequest(
                    "LAN_OLLAMA", "OLLAMA", "http://192.168.1.10:11434")));
            assertNotNull(service.createResponse(ACTOR, platformRequest(
                    "CUSTOM", "OPENAI_COMPATIBLE", "https://93.184.216.34/v1")));

            // 更新时 baseUrl 空白保留旧值：把本地 Ollama 改成 OpenAI 兼容协议后，
            // 生效组合（旧 localhost + 非 Ollama）仍须拒绝。
            assertThrows(IllegalArgumentException.class, () -> service.updateResponse(
                    ACTOR, 5L, platformRequest("LOCAL_OLLAMA", "OPENAI_COMPATIBLE", null)));
            verify(repository, never()).update(any(), any());
        }
    }

    private static AiPlatformRequest platformRequest(
            String code, String adapterType, String baseUrl) {
        AiPlatformRequest request = new AiPlatformRequest();
        request.setName(code);
        request.setCode(code);
        request.setAdapterType(adapterType);
        request.setBaseUrl(baseUrl);
        request.setApiKey("test-only-key");
        return request;
    }

    private static <T> T inject(T target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
        return target;
    }
}

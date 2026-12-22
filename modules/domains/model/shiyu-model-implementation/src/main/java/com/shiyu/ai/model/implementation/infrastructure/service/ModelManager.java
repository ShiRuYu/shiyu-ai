package com.shiyu.ai.model.implementation.infrastructure.service;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.model.contract.model.PlatformCode;
import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.model.contract.api.ModelRoutingPort;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;
import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;
import com.shiyu.ai.model.contract.model.PlatformAdapterType;
import com.shiyu.ai.model.implementation.domain.port.repository.AiModelRepository;
import com.shiyu.ai.model.implementation.domain.port.repository.AiPlatformRepository;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.shiyu.ai.model.implementation.infrastructure.adapter.impl.DeepSeekPlatformAdapter;
import com.shiyu.ai.model.implementation.infrastructure.adapter.impl.GenericPlatformAdapter;
import com.shiyu.ai.model.implementation.infrastructure.adapter.impl.OllamaPlatformAdapter;
import com.shiyu.ai.model.implementation.infrastructure.config.PlatformProperties;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 平台适配器注册表：启动时从数据库加载配置租户的启用平台并构建适配器，
 * 无启用平台或加载失败时回退硬编码默认平台（OpenAI/DeepSeek/OpenRouter/硅基流动/Ollama）。
 *
 * <p>非配置租户不共用注册表：每次取适配器都按该租户自己的平台行现建，
 * 平台停用或不存在即拒绝，避免借用其他租户的凭据。外部配置的 API Key
 * 只覆盖配置租户的数据库凭据。还提供默认平台/模型解析与可路由目录派生。
 */
@Slf4j
@Service
public class ModelManager implements ApplicationRunner, ModelRoutingPort {

    private final Map<String, ModelAdapter> adapterMap = new ConcurrentHashMap<>();

    /**
     * 适配器是否来自数据库平台行；回退硬编码默认或 markDirty 后为 false。
     */
    private volatile boolean dbLoaded = false;
    /**
     * 注册表是否已完成加载；为 false 时首次取适配器触发懒加载。
     */
    private volatile boolean initialized = false;

    /**
     * AI 平台仓储，读启用平台、默认平台与按代码查平台。
     */
    private final AiPlatformRepository platformRepository;
    /**
     * AI 模型仓储，读平台默认模型与模型清单。
     */
    private final AiModelRepository modelRepository;
    /**
     * 平台外部配置：配置租户 id、各平台外部 API Key 与 DeepSeek 默认值。
     */
    private final PlatformProperties platformProperties;
    /**
     * 装配模型管理器；适配器不在构造时加载，启动后由 {@link #run} 或首次访问触发。
     *
     * @param platformRepository AI 平台仓储
     * @param modelRepository AI 模型仓储
     * @param platformProperties 平台外部配置
     */
    public ModelManager(
            AiPlatformRepository platformRepository,
            AiModelRepository modelRepository,
            PlatformProperties platformProperties) {
        this.platformRepository = platformRepository;
        this.modelRepository = modelRepository;
        this.platformProperties = platformProperties;
        log.info("模型管理器已创建，等待启动后加载适配器");
    }

    /**
     * 应用启动后加载平台适配器（见 {@link #reloadFromDb()}）。
     *
     * @param args 启动参数，未使用
     */
    @Override
    public void run(ApplicationArguments args) {
        reloadFromDb();
    }

    /**
     * 重建配置租户的适配器注册表：先清旧适配器模型缓存，再按数据库启用平台行逐个建适配器
     * （DeepSeek 建原生适配器、adapterType=OLLAMA 建 Ollama 适配器、其余建通用适配器，
     * 默认模型取平台默认模型行）；单个平台协议配置无效只跳过该平台。
     * 无启用平台或加载异常时回退硬编码默认平台，dbLoaded 置 false。
     */
    public synchronized void reloadFromDb() {
        log.info("=== 开始加载平台适配器 ===");
        initialized = false;

        adapterMap.values().forEach(ModelAdapter::clearCache);
        adapterMap.clear();

        TenantId tenantId = null;
        try {
            tenantId = configuredTenant();
            TenantId loadTenantId = tenantId;
            List<AiPlatformBO> platforms = TenantScope.withTenant(loadTenantId,
                    () -> platformRepository.selectAllEnabled(loadTenantId));
            if (platforms != null && !platforms.isEmpty()) {
                for (AiPlatformBO platform : platforms) {
                    try {
                        ModelAdapter adapter = TenantScope.withTenant(loadTenantId,
                                () -> createAdapterFromDb(loadTenantId, platform));
                        if (adapter != null) {
                            adapterMap.put(platform.getCode(), adapter);
                            log.info("从数据库注册适配器: {} ({})", platform.getCode(), platform.getName());
                        }
                    } catch (IllegalArgumentException e) {
                        log.error(
                                "跳过协议配置无效的平台: tenantId={}, platformId={}, code={}, name={}",
                                tenantId,
                                platform.getId(),
                                platform.getCode(),
                                platform.getName(),
                                e);
                    }
                }
                dbLoaded = true;
                log.info("数据库加载完成，共注册 {} 个平台适配器", adapterMap.size());
            } else {
                log.warn("数据库中无启用的平台配置，使用硬编码默认值");
                loadHardcodedDefaults();
            }
        } catch (Exception e) {
            log.warn("从数据库加载平台配置失败，使用硬编码默认值: tenantId={}", tenantId, e);
            loadHardcodedDefaults();
        }

        log.info("=== 平台适配器加载结果 ===");
        adapterMap.forEach(
                (code, adapter) -> {
                    log.info(
                            "  {} | {} | 默认模型: {}",
                            code,
                            adapter.isAvailable() ? "可用" : "不可用",
                            adapter.getDefaultModelName() != null
                                    ? adapter.getDefaultModelName()
                                    : "未配置");
                });
        log.info("==========================");
        initialized = true;
    }

    private ModelAdapter createAdapterFromDb(TenantId tenantId, AiPlatformBO platform) {
        if (platform == null || StringUtils.isBlank(platform.getCode())) {
            throw new IllegalArgumentException("平台编码不能为空");
        }
        String code = platform.getCode();
        String baseUrl = platform.getBaseUrl();
        String apiKey = platform.getApiKey();

        String externalApiKey = tenantId.equals(configuredTenant())
                ? getExternalApiKey(code) : null;
        if (StringUtils.isNotBlank(externalApiKey)) {
            apiKey = externalApiKey;
            log.debug("平台 {} 使用外部配置 apiKey", code);
        }

        double temperature = platform.getTemperature() != null ? platform.getTemperature() : 0.7;
        int maxTokens = platform.getMaxTokens() != null ? platform.getMaxTokens() : 4096;
        int maxRetries = platform.getMaxRetries() != null ? platform.getMaxRetries() : 3;

        String defaultModelName = null;
        AiModelBO defaultModel = null;
        try {
            defaultModel =
                    modelRepository.selectDefaultByPlatformId(tenantId, platform.getId());
            if (defaultModel != null) {
                defaultModelName = defaultModel.getModelName();
            }
        } catch (Exception e) {
            log.warn(
                    "查询平台默认模型失败: tenantId={}, platformId={}, code={}",
                    tenantId,
                    platform.getId(),
                    code,
                    e);
        }

        PlatformAdapterType adapterType = PlatformAdapterType.parse(platform.getAdapterType());
        // 调用侧 SSRF 复核：覆盖直插数据库/历史行与保存后 DNS 变更指向内网的情况；
        // reloadFromDb 时命中校验的平台会被跳过并记日志，不打挂其余平台。
        PlatformBaseUrlValidator.validateForCall(
                code, adapterType, baseUrl, platformProperties.isAllowPrivateBaseUrls());
        if (PlatformCode.DEEPSEEK.matches(code)) {
            // DeepSeek 统一注册原生适配器，不再同时维护 Generic 注册条目与独立 Provider。
            // 执行侧兜底默认模型保持入体系前的取值：配置租户以数据库默认模型优先、
            // 空白时回退配置模型；其他租户仅在无数据库默认模型行时回退配置模型。
            String providerDefaultModel =
                    tenantId.equals(configuredTenant())
                            ? StringUtils.defaultIfBlank(
                                    defaultModelName, platformProperties.getDeepseek().getModel())
                            : defaultModel == null
                                    ? platformProperties.getDeepseek().getModel()
                                    : defaultModelName;
            return new DeepSeekPlatformAdapter(
                    code, baseUrl, apiKey, defaultModelName, providerDefaultModel);
        }
        if (PlatformAdapterType.OLLAMA == adapterType) {
            return new OllamaPlatformAdapter(baseUrl, defaultModelName, temperature, maxRetries);
        }

        return new GenericPlatformAdapter(code, baseUrl, apiKey, defaultModelName, maxRetries);
    }

    private String getExternalApiKey(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        return platformProperties.getApiKey(code);
    }

    private void loadHardcodedDefaults() {
        adapterMap.put(
                PlatformCode.OPENAI.code(),
                new GenericPlatformAdapter(
                        PlatformCode.OPENAI.code(),
                        "https://api.openai.com/v1",
                        StringUtils.getIfEmpty(getExternalApiKey(PlatformCode.OPENAI.code()), () -> ""),
                        "gpt-4o",
                        3));

        adapterMap.put(
                PlatformCode.DEEPSEEK.code(),
                new DeepSeekPlatformAdapter(
                        PlatformCode.DEEPSEEK.code(),
                        platformProperties.getDeepseek().getBaseUrl(),
                        StringUtils.getIfEmpty(getExternalApiKey(PlatformCode.DEEPSEEK.code()), () -> ""),
                        platformProperties.getDeepseek().getModel(),
                        platformProperties.getDeepseek().getModel()));

        adapterMap.put(
                PlatformCode.OPENROUTER.code(),
                new GenericPlatformAdapter(
                        PlatformCode.OPENROUTER.code(),
                        "https://openrouter.ai/api",
                        StringUtils.getIfEmpty(getExternalApiKey(PlatformCode.OPENROUTER.code()), () -> ""),
                        "x-ai/grok-4.1-fast",
                        3));

        adapterMap.put(
                PlatformCode.SILICON_FLOW.code(),
                new GenericPlatformAdapter(
                        PlatformCode.SILICON_FLOW.code(),
                        "https://api.siliconflow.cn",
                        StringUtils.getIfEmpty(getExternalApiKey(PlatformCode.SILICON_FLOW.code()), () -> ""),
                        "THUDM/GLM-Z1-9B-0414",
                        3));

        adapterMap.put(
                PlatformCode.OLLAMA.code(), new OllamaPlatformAdapter("http://localhost:11434", "gemma3:4b", 0.7, 3));

        dbLoaded = false;
        log.info("已加载 {} 个硬编码默认平台适配器", adapterMap.size());
    }

    /**
     * 把适配器注册进配置租户注册表，同平台代码的旧适配器被覆盖（不清理其缓存）。
     *
     * @param adapter 待注册适配器，以其 platformType 为键
     */
    public void registerAdapter(ModelAdapter adapter) {
        String platformType = adapter.getPlatformType();
        adapterMap.put(platformType, adapter);
        log.info("注册平台适配器：{}", platformType);
    }

    /**
     * 从注册表注销平台适配器并清空其模型缓存；平台不存在时无操作。
     *
     * @param platformType 平台代码
     */
    public void unregisterAdapter(String platformType) {
        ModelAdapter removed = adapterMap.remove(platformType);
        if (removed != null) {
            removed.clearCache();
            log.info("注销平台适配器：{}", platformType);
        }
    }

    /**
     * 取指定平台的同步聊天模型（模型名为空时用平台默认模型，实例由适配器缓存）。
     *
     * @param platformType 平台代码
     * @param modelName 模型名，可为空
     * @return 同步聊天模型；平台未配置凭据时抛 IllegalStateException
     * @throws IllegalArgumentException 平台适配器不存在或在当前租户不可用时抛出
     */
    public ChatModel getChatModel(String platformType, String modelName) {
        return getAdapter(platformType).getChatModel(modelName);
    }

    /**
     * 按动态平台配置新建同步聊天模型：adapterType=OLLAMA 时现建 Ollama 适配器，
     * 否则优先复用注册表中的同平台适配器（但模型参数取自配置），无注册时现建通用适配器。
     *
     * @param config 动态平台配置，不能为 null
     * @param modelName 模型名；为 null 时用配置中的 modelName
     * @return 新建的同步聊天模型；配置未带凭据时抛 IllegalStateException
     * @throws IllegalArgumentException config 为 null 时抛出
     */
    public ChatModel getChatModel(PlatformConfig config, String modelName) {
        if (config == null) {
            throw new IllegalArgumentException("平台配置不能为空");
        }
        ModelAdapter adapter = adapterForConfig(config);
        return adapter.createChatModel(
                config, modelName != null ? modelName : config.getModelName());
    }

    /**
     * 按动态平台配置新建同步聊天模型，模型名取配置中的 modelName。
     *
     * @param config 动态平台配置，不能为 null
     * @return 新建的同步聊天模型；配置未带凭据时抛 IllegalStateException
     */
    public ChatModel getChatModel(PlatformConfig config) {
        return getChatModel(config, null);
    }

    /**
     * 取指定平台的流式聊天模型（模型名为空时用平台默认模型，实例由适配器缓存）。
     *
     * @param platformType 平台代码
     * @param modelName 模型名，可为空
     * @return 流式聊天模型；平台未配置凭据时抛 IllegalStateException
     * @throws IllegalArgumentException 平台适配器不存在或在当前租户不可用时抛出
     */
    public StreamingChatModel getStreamingChatModel(String platformType, String modelName) {
        return getAdapter(platformType).getStreamingChatModel(modelName);
    }

    /**
     * 按动态平台配置新建流式聊天模型，适配器选择规则同 {@link #getChatModel(PlatformConfig, String)}。
     *
     * @param config 动态平台配置，不能为 null
     * @param modelName 模型名；为 null 时用配置中的 modelName
     * @return 新建的流式聊天模型；配置未带凭据时抛 IllegalStateException
     * @throws IllegalArgumentException config 为 null 时抛出
     */
    public StreamingChatModel getStreamingChatModel(PlatformConfig config, String modelName) {
        if (config == null) {
            throw new IllegalArgumentException("平台配置不能为空");
        }
        ModelAdapter adapter = adapterForConfig(config);
        return adapter.createStreamingChatModel(
                config, modelName != null ? modelName : config.getModelName());
    }

    /**
     * 按动态平台配置新建流式聊天模型，模型名取配置中的 modelName。
     *
     * @param config 动态平台配置，不能为 null
     * @return 新建的流式聊天模型；配置未带凭据时抛 IllegalStateException
     */
    public StreamingChatModel getStreamingChatModel(PlatformConfig config) {
        return getStreamingChatModel(config, null);
    }

    private ModelAdapter adapterForConfig(PlatformConfig config) {
        PlatformAdapterType adapterType = PlatformAdapterType.parse(config.getAdapterType());
        // 动态配置的 baseUrl 同样复核：复用注册适配器时请求仍按 config.baseUrl 发出。
        PlatformBaseUrlValidator.validateForCall(
                config.getPlatformType(), adapterType, config.getBaseUrl(),
                platformProperties.isAllowPrivateBaseUrls());
        if (adapterType == PlatformAdapterType.OLLAMA) {
            return new OllamaPlatformAdapter(
                    config.getBaseUrl(),
                    config.getModelName(),
                    config.getTemperature(),
                    config.getMaxRetries());
        }

        String platformType =
                StringUtils.defaultIfBlank(config.getPlatformType(), "OPENAI_COMPATIBLE");
        ModelAdapter registered = adapterMap.get(platformType);
        if (registered != null && !(registered instanceof OllamaPlatformAdapter)) {
            return registered;
        }
        return new GenericPlatformAdapter(
                platformType,
                config.getBaseUrl(),
                config.getApiKey(),
                config.getModelName(),
                config.getMaxRetries() == null ? 3 : config.getMaxRetries());
    }

    /**
     * 取指定平台默认模型的同步聊天模型。
     *
     * @param platformType 平台代码
     * @return 同步聊天模型；平台未配置凭据或默认模型时抛 IllegalStateException
     */
    public ChatModel getDefaultChatModel(String platformType) {
        return getAdapter(platformType).getChatModel(null);
    }

    /**
     * 取指定平台默认模型的流式聊天模型。
     *
     * @param platformType 平台代码
     * @return 流式聊天模型；平台未配置凭据或默认模型时抛 IllegalStateException
     */
    public StreamingChatModel getDefaultStreamingChatModel(String platformType) {
        return getAdapter(platformType).getStreamingChatModel(null);
    }

    /**
     * 取平台适配器：当前租户非配置租户时按该租户启用平台行现建（已知平台代码先规范化写法，
     * 平台不存在或已停用抛异常）；配置租户走注册表，未初始化时先懒加载，
     * 平台代码大小写不敏感匹配。
     *
     * @param platformType 平台代码
     * @return 平台适配器
     * @throws IllegalArgumentException 适配器不存在或平台在当前租户不可用时抛出
     */
    public ModelAdapter getAdapter(String platformType) {
        TenantId scopedTenant = TenantScope.current().orElse(null);
        if (scopedTenant != null && !scopedTenant.equals(configuredTenant())) {
            // 已知平台代码按规范写法查租户平台行：入体系前 DeepSeek 租户路径恒用
            // 规范代码查询，请求里的小写写法也能命中；统一查找后保持该行为。
            PlatformCode knownCode = PlatformCode.parse(platformType);
            String lookupCode = knownCode == null ? platformType : knownCode.code();
            return TenantScope.withTenant(scopedTenant,
                    () -> createAdapterFromDb(scopedTenant,
                            requireTenantPlatform(scopedTenant, lookupCode)));
        }
        if (!initialized) {
            synchronized (this) {
                if (!initialized) {
                    reloadFromDb();
                }
            }
        }
        ModelAdapter adapter = adapterMap.get(platformType);
        if (adapter == null && platformType != null) {
            // 平台代码大小写不敏感：入体系前 DeepSeek 特判以大小写不敏感方式拦截，
            // 小写写法可执行；统一走适配器查找后以同样的容错命中注册条目。
            for (Map.Entry<String, ModelAdapter> entry : adapterMap.entrySet()) {
                if (entry.getKey().equalsIgnoreCase(platformType)) {
                    adapter = entry.getValue();
                    break;
                }
            }
        }
        if (adapter == null) {
            throw new IllegalArgumentException("未找到平台适配器：" + platformType);
        }
        return adapter;
    }

    /**
     * 仅从已认证的租户读取平台，并拒绝已停用的条目。
     *
     * @param tenantId 已认证的请求租户
     * @param code 模型调用请求的平台代码
     * @return 请求租户所属且已启用的平台
     */
    private AiPlatformBO requireTenantPlatform(TenantId tenantId, String code) {
        AiPlatformBO platform = TenantScope.withTenant(tenantId,
                () -> platformRepository.selectByCode(tenantId, code));
        if (platform == null || !Integer.valueOf(1).equals(platform.getStatus())) {
            throw new IllegalArgumentException("平台在当前租户不可用");
        }
        return platform;
    }

    /**
     * 判断平台在当前租户下是否已注册且具备调用条件（凭据/地址已配置）。
     *
     * @param platformType 平台代码，须与注册键写法一致
     * @return 平台存在且可用时为 true
     */
    public boolean isPlatformAvailable(String platformType) {
        ModelAdapter adapter = getAllAdapters().get(platformType);
        return adapter != null && adapter.isAvailable();
    }

    /**
     * 列出当前租户下具备调用条件的平台代码。
     *
     * @return 可用平台代码列表
     */
    public List<String> getAvailablePlatforms() {
        return getAllAdapters().values().stream()
                .filter(ModelAdapter::isAvailable)
                .map(ModelAdapter::getPlatformType)
                .collect(Collectors.toList());
    }

    /**
     * 列出当前租户各平台的默认模型描述：模型 id 取适配器默认模型名，空白时用平台代码代替。
     *
     * @return 每平台一条的模型描述列表
     */
    @Override
    public List<ModelDescriptor> availableModels() {
        return getAllAdapters().entrySet().stream()
                .map(
                        entry ->
                                new ModelDescriptor(
                                        StringUtils.isBlank(entry.getValue().getDefaultModelName())
                                                ? entry.getKey()
                                                : entry.getValue().getDefaultModelName(),
                                        entry.getKey()))
                .toList();
    }

    /**
     * 派生指定租户可进入模型路由的模型目录。
     *
     * <p>目录来自该租户已启用的平台行与其模型行（模型行与平台
     * {@code availableModels} JSON 清单取并集），新平台或新模型加配置与数据行即可进路由，
     * 不再依赖路由器内的硬编码清单。配置租户在数据库无平台行时回退到硬编码默认适配器
     * 的默认模型，与 {@link #availableModels()} 的口径一致；其他租户无平台行时返回空目录，
     * 不借用配置租户的平台。已启用但没有任何模型名的平台不产生目录条目。
     *
     * @param tenantId 目标租户；为 {@code null} 时取当前租户作用域，再为空取配置租户
     * @return 可路由模型描述列表，平台与模型均按注册顺序去重
     */
    public List<ModelDescriptor> routableModels(TenantId tenantId) {
        TenantId tenant =
                tenantId != null
                        ? tenantId
                        : TenantScope.current().orElseGet(this::configuredTenant);
        List<AiPlatformBO> platforms;
        try {
            platforms =
                    TenantScope.withTenant(
                            tenant, () -> platformRepository.selectAllEnabled(tenant));
        } catch (Exception e) {
            log.warn("查询租户平台失败，路由目录回退: tenantId={}", tenant, e);
            platforms = null;
        }
        if (platforms == null || platforms.isEmpty()) {
            return tenant.equals(configuredTenant())
                    ? TenantScope.withTenant(tenant, this::availableModels)
                    : List.of();
        }
        Map<String, ModelDescriptor> catalog = new LinkedHashMap<>();
        for (AiPlatformBO platform : platforms) {
            if (platform == null || StringUtils.isBlank(platform.getCode())) {
                continue;
            }
            Set<String> modelNames = new LinkedHashSet<>();
            try {
                List<AiModelBO> models =
                        TenantScope.withTenant(
                                tenant,
                                () -> modelRepository.selectByPlatformId(tenant, platform.getId()));
                if (models != null) {
                    models.stream()
                            .map(AiModelBO::getModelName)
                            .filter(StringUtils::isNotBlank)
                            .forEach(modelNames::add);
                }
            } catch (Exception e) {
                log.warn(
                        "查询平台模型失败，跳过模型行: tenantId={}, platformId={}, code={}",
                        tenant,
                        platform.getId(),
                        platform.getCode(),
                        e);
            }
            modelNames.addAll(
                    parseAvailableModelNames(platform.getCode(), platform.getAvailableModels()));
            for (String modelName : modelNames) {
                catalog.putIfAbsent(
                        platform.getCode() + ":" + modelName,
                        new ModelDescriptor(modelName, platform.getCode()));
            }
        }
        return List.copyOf(catalog.values());
    }

    private List<String> parseAvailableModelNames(String platformCode, String availableModelsJson) {
        if (StringUtils.isBlank(availableModelsJson)) {
            return List.of();
        }
        try {
            List<String> names = JSONUtils.parseArray(availableModelsJson, String.class);
            return names == null
                    ? List.of()
                    : names.stream().filter(StringUtils::isNotBlank).toList();
        } catch (Exception e) {
            log.warn("解析平台可用模型清单失败，忽略清单: code={}", platformCode, e);
            return List.of();
        }
    }

    /**
     * 按模型名反查平台：与某平台默认模型名完全相等时返回该平台，否则返回默认平台。
     *
     * @param model 模型名，可为空
     * @return 平台代码
     */
    @Override
    public String resolvePlatform(String model) {
        if (StringUtils.isNotBlank(model)) {
            for (Map.Entry<String, ModelAdapter> entry : getAllAdapters().entrySet()) {
                if (model.equals(entry.getValue().getDefaultModelName())) {
                    return entry.getKey();
                }
            }
        }
        return getDefaultPlatform();
    }

    /**
     * 返回默认平台代码（见 {@link #getDefaultPlatform()}）。
     *
     * @return 默认平台代码
     */
    @Override
    public String defaultPlatform() {
        return getDefaultPlatform();
    }

    /**
     * 取当前租户的全部平台适配器副本：非配置租户按其启用平台行逐个现建，
     * 配置租户返回注册表拷贝，修改返回值不影响注册表。
     *
     * @return 平台代码到适配器的映射
     */
    public Map<String, ModelAdapter> getAllAdapters() {
        TenantId scopedTenant = TenantScope.current().orElse(null);
        if (scopedTenant != null && !scopedTenant.equals(configuredTenant())) {
            return TenantScope.withTenant(scopedTenant, () -> {
                Map<String, ModelAdapter> scopedAdapters = new ConcurrentHashMap<>();
                for (AiPlatformBO platform : platformRepository.selectAllEnabled(scopedTenant)) {
                    if (platform != null && StringUtils.isNotBlank(platform.getCode())) {
                        scopedAdapters.put(platform.getCode(),
                                createAdapterFromDb(scopedTenant, platform));
                    }
                }
                return scopedAdapters;
            });
        }
        return new ConcurrentHashMap<>(adapterMap);
    }

    /**
     * 取平台默认模型名；平台未注册时返回 null（不抛异常）。
     *
     * @param platformType 平台代码，须与注册键写法一致
     * @return 默认模型名，平台不存在或未配置时为 null
     */
    public String getDefaultModelName(String platformType) {
        ModelAdapter adapter = getAllAdapters().get(platformType);
        return adapter != null ? adapter.getDefaultModelName() : null;
    }

    /**
     * 标记注册表为脏（dbLoaded 与 initialized 置 false），下次取适配器时重新从数据库加载；
     * 平台配置变更后调用。
     */
    public void markDirty() {
        this.dbLoaded = false;
        this.initialized = false;
        log.info("平台适配器已标记为脏，将在下次访问时懒加载");
    }

    /**
     * 解析默认平台：优先当前租户数据库默认平台行，其次已注册平台代码排序后的第一个
     * （保证确定性），注册表为空时回退硅基流动平台代码。
     *
     * @return 默认平台代码
     */
    public String getDefaultPlatform() {
        TenantId tenantId = null;
        try {
            tenantId = TenantScope.current().orElseGet(this::configuredTenant);
            TenantId queryTenantId = tenantId;
            AiPlatformBO defaultPlatform = TenantScope.withTenant(queryTenantId,
                    () -> platformRepository.selectDefault(queryTenantId));
            if (defaultPlatform != null && StringUtils.isNotBlank(defaultPlatform.getCode())) {
                return defaultPlatform.getCode();
            }
        } catch (Exception e) {
            log.warn("查询 DB 默认平台失败: tenantId={}", tenantId, e);
        }

        Map<String, ModelAdapter> availableAdapters = getAllAdapters();
        if (!availableAdapters.isEmpty()) {
            // ConcurrentHashMap 的迭代顺序不保证，取首个元素作默认平台在多次调用或重启后可能变化；
            // 按平台标识排序后取第一个，保证默认平台确定。
            return availableAdapters.keySet().stream().sorted().findFirst().orElseThrow();
        }

        return PlatformCode.SILICON_FLOW.code();
    }

    private TenantId configuredTenant() {
        Long value = platformProperties.getTenantId();
        if (value == null || value <= 0) {
            throw new IllegalStateException(
                    "shiyu.ai.tenant-id is required for database-backed model loading");
        }
        return new TenantId(value);
    }

    /**
     * 注册表当前是否来自数据库平台行（而非硬编码默认或待重载状态）。
     *
     * @return 已从数据库加载时为 true
     */
    public boolean isDbLoaded() {
        return dbLoaded;
    }

    /**
     * 清空指定平台适配器的模型实例缓存，使下次取模型按最新配置重建；平台不存在时无操作。
     *
     * @param platformType 平台代码
     */
    public void refreshCache(String platformType) {
        ModelAdapter adapter = adapterMap.get(platformType);
        if (adapter != null) {
            adapter.clearCache();
            log.info("已刷新平台缓存：{}", platformType);
        }
    }

    /**
     * 清空注册表中全部适配器的模型实例缓存。
     */
    public void refreshAllCache() {
        adapterMap.values().forEach(ModelAdapter::clearCache);
        log.info("已刷新所有平台缓存");
    }
}

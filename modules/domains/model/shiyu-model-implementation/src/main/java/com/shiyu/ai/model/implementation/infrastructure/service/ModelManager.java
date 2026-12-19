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
 * 管理 模型 相关的运行时状态、注册信息或临时数据。
 */
@Slf4j
@Service
public class ModelManager implements ApplicationRunner, ModelRoutingPort {

    private final Map<String, ModelAdapter> adapterMap = new ConcurrentHashMap<>();

    /**
     * dbLoaded 属性，保存当前对象中的业务数据或协作依赖。
     */
    private volatile boolean dbLoaded = false;
    /**
     * initialized 属性，保存当前对象中的业务数据或协作依赖。
     */
    private volatile boolean initialized = false;

    /**
     * platformRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final AiPlatformRepository platformRepository;
    /**
     * modelRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final AiModelRepository modelRepository;
    /**
     * platformProperties 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final PlatformProperties platformProperties;
    /**
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param platformRepository 用于完成本次业务处理的 platformRepository 参数。
     * @param modelRepository 用于完成本次业务处理的 modelRepository 参数。
     * @param platformProperties 用于完成本次业务处理的 platformProperties 参数。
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
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param args 用于完成本次业务处理的 args 参数。
     */
    @Override
    public void run(ApplicationArguments args) {
        reloadFromDb();
    }

    /**
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     */
    public synchronized void reloadFromDb() {
        log.info("=== 开始加载平台适配器 ===");
        initialized = false;

        adapterMap.values().forEach(ModelAdapter::clearCache);
        adapterMap.clear();

        try {
            TenantId tenantId = configuredTenant();
            List<AiPlatformBO> platforms = TenantScope.withTenant(tenantId,
                    () -> platformRepository.selectAllEnabled(tenantId));
            if (platforms != null && !platforms.isEmpty()) {
                for (AiPlatformBO platform : platforms) {
                    try {
                        ModelAdapter adapter = TenantScope.withTenant(tenantId,
                                () -> createAdapterFromDb(tenantId, platform));
                        if (adapter != null) {
                            adapterMap.put(platform.getCode(), adapter);
                            log.info("从数据库注册适配器: {} ({})", platform.getCode(), platform.getName());
                        }
                    } catch (IllegalArgumentException e) {
                        log.error(
                                "跳过协议配置无效的平台: codePresent={}, namePresent={}, errorType={},"
                                        + " errorMessageLength={}",
                                platform.getCode() != null,
                                platform.getName() != null,
                                e.getClass().getSimpleName(),
                                e.getMessage() == null ? 0 : e.getMessage().length());
                    }
                }
                dbLoaded = true;
                log.info("数据库加载完成，共注册 {} 个平台适配器", adapterMap.size());
            } else {
                log.warn("数据库中无启用的平台配置，使用硬编码默认值");
                loadHardcodedDefaults();
            }
        } catch (Exception e) {
            log.warn(
                    "从数据库加载平台配置失败，使用硬编码默认值: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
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
            log.debug(
                    "查询平台默认模型失败: codePresent={}, errorType={}, errorMessageLength={}",
                    code != null,
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
        }

        PlatformAdapterType adapterType = PlatformAdapterType.parse(platform.getAdapterType());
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
     * 创建或保存 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param adapter 用于完成本次业务处理的 adapter 参数。
     */
    public void registerAdapter(ModelAdapter adapter) {
        String platformType = adapter.getPlatformType();
        adapterMap.put(platformType, adapter);
        log.info("注册平台适配器：{}", platformType);
    }

    /**
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     */
    public void unregisterAdapter(String platformType) {
        ModelAdapter removed = adapterMap.remove(platformType);
        if (removed != null) {
            removed.clearCache();
            log.info("注销平台适配器：{}", platformType);
        }
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public ChatModel getChatModel(String platformType, String modelName) {
        return getAdapter(platformType).getChatModel(modelName);
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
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
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public ChatModel getChatModel(PlatformConfig config) {
        return getChatModel(config, null);
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public StreamingChatModel getStreamingChatModel(String platformType, String modelName) {
        return getAdapter(platformType).getStreamingChatModel(modelName);
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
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
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public StreamingChatModel getStreamingChatModel(PlatformConfig config) {
        return getStreamingChatModel(config, null);
    }

    private ModelAdapter adapterForConfig(PlatformConfig config) {
        PlatformAdapterType adapterType = PlatformAdapterType.parse(config.getAdapterType());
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
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public ChatModel getDefaultChatModel(String platformType) {
        return getAdapter(platformType).getChatModel(null);
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public StreamingChatModel getDefaultStreamingChatModel(String platformType) {
        return getAdapter(platformType).getStreamingChatModel(null);
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     * @return 返回 模型 相关操作生成的结果数据。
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
     * 校验或判断 模型 相关业务数据，并返回处理结果。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     * @return 返回本次条件判断是否成立。
     */
    public boolean isPlatformAvailable(String platformType) {
        ModelAdapter adapter = getAllAdapters().get(platformType);
        return adapter != null && adapter.isAvailable();
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<String> getAvailablePlatforms() {
        return getAllAdapters().values().stream()
                .filter(ModelAdapter::isAvailable)
                .map(ModelAdapter::getPlatformType)
                .collect(Collectors.toList());
    }

    /**
     * 执行 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
            log.debug(
                    "查询租户平台失败，路由目录回退: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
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
                log.debug(
                        "查询平台模型失败，跳过模型行: errorType={}, errorMessageLength={}",
                        e.getClass().getSimpleName(),
                        e.getMessage() == null ? 0 : e.getMessage().length());
            }
            modelNames.addAll(parseAvailableModelNames(platform.getAvailableModels()));
            for (String modelName : modelNames) {
                catalog.putIfAbsent(
                        platform.getCode() + ":" + modelName,
                        new ModelDescriptor(modelName, platform.getCode()));
            }
        }
        return List.copyOf(catalog.values());
    }

    private List<String> parseAvailableModelNames(String availableModelsJson) {
        if (StringUtils.isBlank(availableModelsJson)) {
            return List.of();
        }
        try {
            List<String> names = JSONUtils.parseArray(availableModelsJson, String.class);
            return names == null
                    ? List.of()
                    : names.stream().filter(StringUtils::isNotBlank).toList();
        } catch (Exception e) {
            log.debug(
                    "解析平台可用模型清单失败，忽略清单: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return List.of();
        }
    }

    /**
     * 解析或路由 模型 相关业务数据，并返回处理结果。
     *
     * @param model 用于完成本次业务处理的 model 参数。
     * @return 返回 模型 相关操作生成的结果数据。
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
     * 执行 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回 模型 相关操作生成的结果数据。
     */
    @Override
    public String defaultPlatform() {
        return getDefaultPlatform();
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回 模型 相关操作生成的结果数据。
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
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public String getDefaultModelName(String platformType) {
        ModelAdapter adapter = getAllAdapters().get(platformType);
        return adapter != null ? adapter.getDefaultModelName() : null;
    }

    /**
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     */
    public void markDirty() {
        this.dbLoaded = false;
        this.initialized = false;
        log.info("平台适配器已标记为脏，将在下次访问时懒加载");
    }

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public String getDefaultPlatform() {
        try {
            TenantId tenantId = TenantScope.current().orElseGet(this::configuredTenant);
            AiPlatformBO defaultPlatform = TenantScope.withTenant(tenantId,
                    () -> platformRepository.selectDefault(tenantId));
            if (defaultPlatform != null && StringUtils.isNotBlank(defaultPlatform.getCode())) {
                return defaultPlatform.getCode();
            }
        } catch (Exception e) {
            log.debug(
                    "查询 DB 默认平台失败: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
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
     * 校验或判断 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回本次条件判断是否成立。
     */
    public boolean isDbLoaded() {
        return dbLoaded;
    }

    /**
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param platformType 用于完成本次业务处理的 platformType 参数。
     */
    public void refreshCache(String platformType) {
        ModelAdapter adapter = adapterMap.get(platformType);
        if (adapter != null) {
            adapter.clearCache();
            log.info("已刷新平台缓存：{}", platformType);
        }
    }

    /**
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     */
    public void refreshAllCache() {
        adapterMap.values().forEach(ModelAdapter::clearCache);
        log.info("已刷新所有平台缓存");
    }
}

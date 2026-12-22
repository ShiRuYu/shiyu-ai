package com.shiyu.ai.model.implementation.infrastructure.config;

import com.shiyu.ai.common.foundation.factory.YmlPropertySourceFactory;
import com.shiyu.ai.model.contract.model.PlatformCode;

import jakarta.annotation.PostConstruct;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 平台外部配置：以平台编码为键的统一 Map，替代原先五个同构嵌套配置类。
 *
 * <p>新平台直接在 {@code shiyu.ai.platforms.<编码>} 下加配置即可进入 Map，无需改代码；
 * 历史写法 {@code shiyu.ai.openai}、{@code shiyu.ai.deepseek} 等五个已知平台的顶层键
 * 仍可绑定（经同名 setter 合并进 Map），现有 application.yml 无需改动。
 * 已知平台预置默认 baseUrl 与默认模型，部分配置时缺失字段由默认值补齐。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "shiyu.ai")
@PropertySource(
        value = "classpath:/config/config.yml",
        factory = YmlPropertySourceFactory.class,
        ignoreResourceNotFound = true)
public class PlatformProperties {

    /** 已知平台的内置默认配置，部分配置时用于补齐缺失字段。 */
    private static final Map<String, PlatformConfig> DEFAULTS = defaultPlatforms();

    /** 租户标识。 */
    private Long tenantId;

    /**
     * 是否放行指向私有地址（回环/RFC1918/CGNAT/ULA）的平台 baseUrl，绑定
     * {@code shiyu.ai.allow-private-base-urls}，默认关闭。仅自托管 OpenAI 兼容端点
     * （vLLM、LM Studio 等）确需内网地址时由运维开启；Ollama 平台不受此开关影响
     * （本地部署默认放行私有地址）。链路本地/云元数据等恒拦截地址开启后仍拒绝。
     */
    private boolean allowPrivateBaseUrls;

    /**
     * 平台编码到外部配置的映射，绑定 {@code shiyu.ai.platforms.<编码>}。
     * 键在 {@link #init()} 中归一为大写平台编码（如 {@code siliconflow} 归一为
     * {@code SILICON_FLOW}）。
     */
    private Map<String, PlatformConfig> platforms = copyDefaults();

    private static Map<String, PlatformConfig> copyDefaults() {
        Map<String, PlatformConfig> copy = new LinkedHashMap<>();
        DEFAULTS.forEach((code, config) -> copy.put(code, copyOf(config)));
        return copy;
    }

    private static Map<String, PlatformConfig> defaultPlatforms() {
        Map<String, PlatformConfig> defaults = new LinkedHashMap<>();
        defaults.put(
                PlatformCode.OLLAMA.code(),
                new PlatformConfig("http://localhost:11434", "", "gemma3:4b"));
        defaults.put(
                PlatformCode.DEEPSEEK.code(),
                new PlatformConfig("https://api.deepseek.com", "", "deepseek-flash"));
        defaults.put(
                PlatformCode.OPENAI.code(),
                new PlatformConfig("https://api.openai.com/v1", "", "gpt-4o-mini"));
        defaults.put(
                PlatformCode.OPENROUTER.code(),
                new PlatformConfig("https://openrouter.ai/api", "", "x-ai/grok-4.1-fast"));
        defaults.put(
                PlatformCode.SILICON_FLOW.code(),
                new PlatformConfig("https://api.siliconflow.cn", "", "THUDM/GLM-Z1-9B-0414"));
        return defaults;
    }

    /**
     * 绑定完成后归一 Map 键并补齐已知平台的缺失字段。
     *
     * <p>无论配置来自 {@code shiyu.ai.platforms.*} 还是历史顶层键，部分配置
     * （例如只给 api-key）都不会丢掉内置的 baseUrl 与默认模型；未知平台原样保留。
     */
    @PostConstruct
    public void init() {
        Map<String, PlatformConfig> normalized = new LinkedHashMap<>();
        DEFAULTS.forEach((code, fallback) -> normalized.put(code, copyOf(fallback)));
        if (platforms != null) {
            platforms.forEach(
                    (code, config) -> {
                        if (code == null || code.isBlank() || config == null) {
                            return;
                        }
                        String canonical = canonicalCode(code);
                        PlatformConfig merged = normalized.get(canonical);
                        if (merged == null) {
                            normalized.put(canonical, config);
                        } else {
                            mergeInto(merged, config);
                        }
                    });
        }
        platforms = normalized;
    }

    /**
     * 按平台编码查询外部配置，编码大小写与下划线写法不敏感。
     *
     * @param platformCode 平台编码，如 {@code DEEPSEEK} 或 {@code siliconflow}
     * @return 对应平台配置；未配置或编码为空时返回 {@code null}
     */
    public PlatformConfig config(String platformCode) {
        if (platformCode == null || platformCode.isBlank() || platforms == null) {
            return null;
        }
        String canonical = canonicalCode(platformCode);
        PlatformConfig direct = platforms.get(canonical);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, PlatformConfig> entry : platforms.entrySet()) {
            if (canonical.equals(canonicalCode(entry.getKey()))) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * 查询平台的外部 API Key。
     *
     * @param platformCode 平台编码
     * @return 配置的 API Key；平台未配置时返回 {@code null}
     */
    public String getApiKey(String platformCode) {
        PlatformConfig config = config(platformCode);
        return config == null ? null : config.getApiKey();
    }

    /**
     * 查询平台的外部默认模型名。
     *
     * @param platformCode 平台编码
     * @return 配置的默认模型名；平台未配置时返回 {@code null}
     */
    public String getDefaultModel(String platformCode) {
        PlatformConfig config = config(platformCode);
        return config == null ? null : config.getModel();
    }

    /** 历史顶层键 {@code shiyu.ai.ollama} 的绑定入口，合并进平台 Map。 */
    public void setOllama(PlatformConfig config) {
        mergeLegacy(PlatformCode.OLLAMA.code(), config);
    }

    /** 历史顶层键 {@code shiyu.ai.deepseek} 的绑定入口，合并进平台 Map。 */
    public void setDeepseek(PlatformConfig config) {
        mergeLegacy(PlatformCode.DEEPSEEK.code(), config);
    }

    /** 历史顶层键 {@code shiyu.ai.openai} 的绑定入口，合并进平台 Map。 */
    public void setOpenai(PlatformConfig config) {
        mergeLegacy(PlatformCode.OPENAI.code(), config);
    }

    /** 历史顶层键 {@code shiyu.ai.openrouter} 的绑定入口，合并进平台 Map。 */
    public void setOpenrouter(PlatformConfig config) {
        mergeLegacy(PlatformCode.OPENROUTER.code(), config);
    }

    /** 历史顶层键 {@code shiyu.ai.siliconflow} 的绑定入口，合并进平台 Map。 */
    public void setSiliconflow(PlatformConfig config) {
        mergeLegacy(PlatformCode.SILICON_FLOW.code(), config);
    }

    /** Ollama 平台配置（Map 中的活条目，修改即生效）。 */
    public PlatformConfig getOllama() {
        return entry(PlatformCode.OLLAMA.code());
    }

    /** DeepSeek 平台配置（Map 中的活条目，修改即生效）。 */
    public PlatformConfig getDeepseek() {
        return entry(PlatformCode.DEEPSEEK.code());
    }

    /** OpenAI 平台配置（Map 中的活条目，修改即生效）。 */
    public PlatformConfig getOpenai() {
        return entry(PlatformCode.OPENAI.code());
    }

    /** OpenRouter 平台配置（Map 中的活条目，修改即生效）。 */
    public PlatformConfig getOpenrouter() {
        return entry(PlatformCode.OPENROUTER.code());
    }

    /** 硅基流动平台配置（Map 中的活条目，修改即生效）。 */
    public PlatformConfig getSiliconflow() {
        return entry(PlatformCode.SILICON_FLOW.code());
    }

    private PlatformConfig entry(String code) {
        PlatformConfig config = config(code);
        if (config == null) {
            config = copyOf(DEFAULTS.get(code));
            platforms.put(code, config);
        }
        return config;
    }

    private void mergeLegacy(String code, PlatformConfig config) {
        if (config != null) {
            mergeInto(entry(code), config);
        }
    }

    private static void mergeInto(PlatformConfig target, PlatformConfig source) {
        if (source.getBaseUrl() != null) {
            target.setBaseUrl(source.getBaseUrl());
        }
        if (source.getApiKey() != null) {
            target.setApiKey(source.getApiKey());
        }
        if (source.getModel() != null) {
            target.setModel(source.getModel());
        }
    }

    private static PlatformConfig copyOf(PlatformConfig source) {
        return source == null
                ? new PlatformConfig()
                : new PlatformConfig(source.getBaseUrl(), source.getApiKey(), source.getModel());
    }

    /**
     * 归一平台编码：已知平台返回规范编码，未知平台返回大写写法。
     * 比较时忽略下划线与连字符，使 {@code siliconflow} 与 {@code SILICON_FLOW} 等价。
     */
    private static String canonicalCode(String code) {
        String compact = code.trim().toUpperCase(Locale.ROOT).replace("_", "").replace("-", "");
        for (PlatformCode known : PlatformCode.values()) {
            if (known.code().replace("_", "").equals(compact)) {
                return known.code();
            }
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    /** 单个平台的外部配置：接口地址、API Key 与默认模型。 */
    @Data
    public static class PlatformConfig {
        /** 平台接口基础地址。 */
        private String baseUrl;
        /** 平台 API Key，未配置时为空字符串或 {@code null}。 */
        @lombok.ToString.Exclude
        private String apiKey;
        /** 平台默认模型名。 */
        private String model;

        /** 创建空配置，供配置绑定逐字段填充。 */
        public PlatformConfig() {}

        /**
         * 创建完整平台配置。
         *
         * @param baseUrl 接口基础地址
         * @param apiKey API Key
         * @param model 默认模型名
         */
        public PlatformConfig(String baseUrl, String apiKey, String model) {
            this.baseUrl = baseUrl;
            this.apiKey = apiKey;
            this.model = model;
        }
    }
}

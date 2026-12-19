package com.shiyu.ai.model.implementation.infrastructure.gateway.service;

import com.shiyu.ai.model.contract.model.PlatformCode;
import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelRoutePolicy;

import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ProviderHealth;

import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelProviderCapabilities;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.model.contract.api.ModelRoutingPort.ModelDescriptor;
import com.shiyu.ai.model.implementation.infrastructure.service.ModelManager;
import com.shiyu.ai.model.implementation.persistence.repository.ModelRoutePolicyStore;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * 模型路由：按租户路由策略在候选模型间选择、熔断与 fallback。
 *
 * <p>候选目录不再硬编码：生产装配时从 {@link ModelManager} 的平台/模型注册表按租户派生
 * （新平台或新模型加配置与数据行即可进路由），{@link #register} 手工注册的条目叠加其上
 * 并覆盖同键派生条目。派生条目的能力画像：已知模型沿用原硬编码画像，未知模型取
 * OpenAI 兼容基线（Ollama 只声明 chat/stream）。
 */
@Slf4j
@SuppressWarnings("this-escape")
@Service
public class ModelRouter {
    private static final int FAILURE_THRESHOLD = 3;
    /** 手工注册的能力条目，叠加在派生目录之上并覆盖同键条目。 */
    private final Map<String, ModelProviderCapabilities> capabilities = new ConcurrentHashMap<>();
    /** 按租户派生目录的数据源；为 {@code null} 时目录仅含手工注册条目。 */
    private Function<TenantId, List<ModelDescriptor>> catalogSource;
    private final Map<String, ModelRoutePolicy> policies = new ConcurrentHashMap<>();
    private final Map<String, ProviderHealth> health = new ConcurrentHashMap<>();
    private final Map<RouteHealthKey, RouteHealth> routeHealth = new ConcurrentHashMap<>();
    private ModelRoutePolicyStore policyStore;

    /**
     * 使用持久仓储与模型注册表装配生产路由器，目录按租户从注册表派生。
     *
     * @param store 路由策略仓储
     * @param modelManager 平台/模型注册表，提供租户可路由模型目录
     */
    @org.springframework.beans.factory.annotation.Autowired
    public ModelRouter(ModelRoutePolicyStore store, ModelManager modelManager) {
        this();
        this.policyStore = store;
        this.catalogSource = modelManager::routableModels;
    }

    /**
     * 使用持久仓储装配路由器，目录仅含手工注册条目。
     *
     * @param store 路由策略仓储
     */
    public ModelRouter(ModelRoutePolicyStore store) {
        this();
        this.policyStore = store;
    }

    /**
     * 使用指定目录数据源装配路由器，供测试注入派生目录。
     *
     * @param catalogSource 按租户返回可路由模型描述的数据源
     */
    public ModelRouter(Function<TenantId, List<ModelDescriptor>> catalogSource) {
        this();
        this.catalogSource = catalogSource;
    }
    private final Clock clock;
    private final Duration healthCooldown;

    /**
     * {@code ModelRouter} 创建并初始化当前类型实例。
     */
    public ModelRouter() {
        this(Clock.systemUTC(), Duration.ofSeconds(30));
    }

    public ModelRouter(Clock clock, Duration healthCooldown) {
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.healthCooldown = java.util.Objects.requireNonNull(healthCooldown, "healthCooldown");
    }

    /**
     * 合并派生目录与手工注册条目，手工条目覆盖同键派生条目。
     *
     * <p>派生数据源异常时降级为仅手工条目并记录告警，不让目录查询打断路由调用方；
     * 此时保存策略会因模型不在目录而被拒绝，属 fail-closed。
     */
    private Map<String, ModelProviderCapabilities> catalog(TenantId tenantId) {
        Map<String, ModelProviderCapabilities> merged = new LinkedHashMap<>();
        if (catalogSource != null) {
            try {
                List<ModelDescriptor> derived = catalogSource.apply(tenantId);
                if (derived != null) {
                    for (ModelDescriptor descriptor : derived) {
                        if (descriptor == null
                                || descriptor.platform() == null
                                || descriptor.platform().isBlank()
                                || descriptor.id() == null
                                || descriptor.id().isBlank()) {
                            continue;
                        }
                        ModelProviderCapabilities entry =
                                derivedCapabilities(descriptor.platform(), descriptor.id());
                        merged.put(key(entry.provider(), entry.model()), entry);
                    }
                }
            } catch (RuntimeException ex) {
                log.warn(
                        "派生路由目录失败，降级为手工注册条目: errorType={}, errorMessageLength={}",
                        ex.getClass().getSimpleName(),
                        ex.getMessage() == null ? 0 : ex.getMessage().length());
            }
        }
        merged.putAll(capabilities);
        return merged;
    }

    /**
     * 为派生目录条目赋能力画像：已知模型沿用原硬编码画像，其余取基线画像。
     *
     * <p>基线按 OpenAI 兼容平台声明 chat/stream/tool_calls/structured；
     * Ollama 本地模型不保证工具调用，只声明 chat/stream，避免工具路由误选。
     */
    private ModelProviderCapabilities derivedCapabilities(String provider, String model) {
        if (PlatformCode.DEEPSEEK.matches(provider)
                && ("deepseek-flash".equals(model) || "deepseek-v4-flash".equals(model))) {
            return new ModelProviderCapabilities(
                    provider,
                    model,
                    Set.of(
                            "chat",
                            "stream",
                            "tool_calls",
                            "parallel_tool_calls",
                            "structured",
                            "multimodal",
                            "reasoning",
                            "json_schema"),
                    128000,
                    true,
                    true,
                    true,
                    true,
                    true,
                    List.of("low", "medium", "high"),
                    8192,
                    true,
                    true,
                    true);
        }
        if (PlatformCode.OPENAI.matches(provider) && "gpt-4o".equals(model)) {
            return new ModelProviderCapabilities(
                    provider,
                    model,
                    Set.of(
                            "chat",
                            "stream",
                            "tool_calls",
                            "parallel_tool_calls",
                            "structured",
                            "multimodal",
                            "json_schema"),
                    128000,
                    true,
                    true,
                    true,
                    true,
                    true,
                    List.of(),
                    16384,
                    true,
                    true,
                    true);
        }
        if (PlatformCode.OLLAMA.matches(provider)) {
            return new ModelProviderCapabilities(
                    provider, model, Set.of("chat", "stream"), 128000);
        }
        return new ModelProviderCapabilities(
                provider,
                model,
                Set.of("chat", "stream", "tool_calls", "structured"),
                128000,
                true,
                true,
                false,
                false,
                true,
                List.of(),
                8192,
                true,
                false,
                true);
    }

    /**
     * 在目录中解析策略里的模型引用。
     *
     * <p>{@code provider:model} 按键精确匹配；裸模型名先按历史写法匹配
     * {@code default:<model>}，再按模型名唯一匹配（同名模型跨平台时不猜测，视为未知）。
     */
    private ModelProviderCapabilities lookup(
            Map<String, ModelProviderCapabilities> catalog, String orderedModel) {
        ModelProviderCapabilities exact = catalog.get(parse(orderedModel));
        if (exact != null || orderedModel.contains(":")) {
            return exact;
        }
        ModelProviderCapabilities matched = null;
        for (ModelProviderCapabilities entry : catalog.values()) {
            if (entry.model().equals(orderedModel)) {
                if (matched != null) {
                    return null;
                }
                matched = entry;
            }
        }
        return matched;
    }

    /**
     * 创建或保存 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param value 用于完成本次业务处理的 value 参数。
     */
    public void register(ModelProviderCapabilities value) {
        capabilities.put(key(value.provider(), value.model()), value);
        Instant now = clock.instant();
        health.put(
                key(value.provider(), value.model()),
                new ProviderHealth(
                        value.provider(), value.model(), true, 0, now, "registered"));
    }

    /**
     * 执行 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<ModelProviderCapabilities> models() {
        return catalog(TenantScope.current().orElse(null)).values().stream().toList();
    }

    /**
     * 创建或保存 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param policy 用于完成本次业务处理的 policy 参数。
     */
    public void savePolicy(ModelRoutePolicy policy) {
        if (policy == null) throw new IllegalArgumentException("route is required");
        Map<String, ModelProviderCapabilities> catalog =
                catalog(new TenantId(policy.tenantId()));
        if (policy.orderedModels().stream()
                .anyMatch(model -> lookup(catalog, model) == null)) {
            throw new IllegalArgumentException("route contains unknown model");
        }
        if (policyStore != null) policyStore.save(policy);
        else policies.put(policy.id(), policy);
    }

    /**
     * 执行 模型 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<ModelRoutePolicy> policies(TenantId tenantId) {
        if (policyStore != null) return tenantId == null ? List.of() : policyStore.list(tenantId.value());
        return policies.values().stream()
                .filter(p -> tenantId != null && p.tenantId() == tenantId.value())
                .toList();
    }

    /**
     * 获取并校验 模型 相关业务数据，并返回处理结果。
     *
     * @param id 用于定位目标业务对象的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public ModelRoutePolicy requirePolicy(String id, TenantId tenantId) {
        return (policyStore == null ? Optional.ofNullable(policies.get(id))
                : tenantId == null ? Optional.<ModelRoutePolicy>empty() : policyStore.find(tenantId.value(), id))
                .filter(p -> tenantId != null && p.tenantId() == tenantId.value())
                .orElseThrow(() -> new IllegalArgumentException("model route not found"));
    }

    /**
     * 解析或路由 模型 相关业务数据，并返回处理结果。
     *
     * @param policyId 用于定位policy的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param requiredFeatures 用于完成本次业务处理的 requiredFeatures 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public ModelProviderCapabilities choose(
            String policyId, TenantId tenantId, java.util.Set<String> requiredFeatures) {
        return candidates(policyId, tenantId, requiredFeatures).stream()
                .findFirst()
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "no healthy model matches required capabilities"));
    }

    /**
     * 校验或判断 模型 相关业务数据，并返回处理结果。
     *
     * @param policyId 用于定位policy的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param requiredFeatures 用于完成本次业务处理的 requiredFeatures 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<ModelProviderCapabilities> candidates(
            String policyId, TenantId tenantId, java.util.Set<String> requiredFeatures) {
        ModelRoutePolicy policy = requirePolicy(policyId, tenantId);
        Map<String, ModelProviderCapabilities> catalog = catalog(tenantId);
        return policy.orderedModels().stream()
                .map(model -> lookup(catalog, model))
                .filter(java.util.Objects::nonNull)
                .filter(c -> requiredFeatures == null || c.features().containsAll(requiredFeatures))
                .filter(c -> routeHealth(c.provider(), c.model(), tenantId, true).healthy())
                .toList();
    }

    /**
     * 调用 模型 相关业务数据，并返回处理结果。
     *
     * @param policyId 用于定位policy的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param requiredFeatures 用于完成本次业务处理的 requiredFeatures 参数。
     * @param call 用于完成本次业务处理的 call 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public <T> T executeWithFallback(
            String policyId,
            TenantId tenantId,
            java.util.Set<String> requiredFeatures,
            Function<ModelProviderCapabilities, T> call) {
        ModelRoutePolicy policy = requirePolicy(policyId, tenantId);
        RuntimeException last = null;
        for (ModelProviderCapabilities candidate :
                candidates(policyId, tenantId, requiredFeatures)) {
            if (!tryAcquire(tenantId, candidate)) continue;
            try {
                T result = invokeWithTimeout(call, candidate, policy.timeoutMs());
                markSuccess(tenantId, candidate);
                if (result != null) return result;
            } catch (RuntimeException ex) {
                last = ex;
                markFailure(
                        tenantId,
                        candidate.provider(),
                        candidate.model(),
                        ex.getClass().getSimpleName());
                if (!policy.fallbackOnError()) throw ex;
            }
        }
        throw last == null
                ? new IllegalStateException("no healthy model matches required capabilities")
                : last;
    }

    private <T> T invokeWithTimeout(
            Function<ModelProviderCapabilities, T> call,
            ModelProviderCapabilities candidate,
            int timeoutMs) {
        FutureTask<T> task = new FutureTask<>(() -> call.apply(candidate));
        Thread.ofVirtual().name("model-route-" + candidate.provider() + "-" + candidate.model()).start(task);
        try {
            return task.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            task.cancel(true);
            throw new IllegalStateException("model route provider attempt timed out", timeout);
        } catch (InterruptedException interrupted) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("model route provider attempt interrupted", interrupted);
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("model route provider attempt failed", cause);
        }
    }

    /**
     * 执行 模型 相关业务数据，并返回处理结果。
     *
     * @param provider 用于完成本次业务处理的 provider 参数。
     * @param model 用于完成本次业务处理的 model 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    public ProviderHealth health(String provider, String model) {
        ProviderHealth known = health.get(key(provider, model));
        if (known != null) {
            return known;
        }
        boolean registered =
                catalog(TenantScope.current().orElse(null)).containsKey(key(provider, model));
        return new ProviderHealth(
                provider, model, registered, 0, clock.instant(),
                registered ? "registered" : "unknown model");
    }

    public ProviderHealth health(String provider, String model, TenantId tenantId) {
        return routeHealth(provider, model, tenantId);
    }

    public boolean tryAcquire(TenantId tenantId, ModelProviderCapabilities candidate) {
        if (tenantId == null || candidate == null) return false;
        RouteHealthKey healthKey = routeKey(tenantId, candidate.provider(), candidate.model());
        Instant now = clock.instant();
        java.util.concurrent.atomic.AtomicBoolean acquired =
                new java.util.concurrent.atomic.AtomicBoolean();
        routeHealth.compute(
                healthKey,
                (ignored, current) -> {
                    if (current == null || current.openUntil() == null) {
                        acquired.set(true);
                        return current;
                    }
                    if (current.openUntil().isAfter(now) || current.probeInFlight()) return current;
                    acquired.set(true);
                    return new RouteHealth(
                            current.consecutiveFailures(),
                            now,
                            current.message(),
                            current.openUntil(),
                            true);
                });
        return acquired.get();
    }

    public void markSuccess(TenantId tenantId, ModelProviderCapabilities candidate) {
        if (tenantId != null && candidate != null) {
            routeHealth.remove(routeKey(tenantId, candidate.provider(), candidate.model()));
        }
    }

    public void markFailure(
            TenantId tenantId, String provider, String model, String message) {
        if (tenantId == null) {
            markFailure(provider, model, message);
            return;
        }
        RouteHealthKey healthKey = routeKey(tenantId, provider, model);
        Instant now = clock.instant();
        routeHealth.compute(
                healthKey,
                (ignored, current) -> {
                    int failures = current == null ? 1 : current.consecutiveFailures() + 1;
                    Instant openUntil =
                            failures >= FAILURE_THRESHOLD ? now.plus(healthCooldown) : null;
                    return new RouteHealth(failures, now, message, openUntil, false);
                });
    }

    /**
     * 执行 模型 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param provider 用于完成本次业务处理的 provider 参数。
     * @param model 用于完成本次业务处理的 model 参数。
     * @param message 本次流程携带的事件或业务数据。
     */
    public void markFailure(String provider, String model, String message) {
        String modelKey = key(provider, model);
        health.compute(
                modelKey,
                (ignored, old) -> {
                    int failures = old == null ? 1 : old.consecutiveFailures() + 1;
                    return new ProviderHealth(
                            provider, model, failures < FAILURE_THRESHOLD, failures, clock.instant(), message);
                });
    }

    private ProviderHealth routeHealth(String provider, String model, TenantId tenantId) {
        boolean registered =
                catalog(tenantId).containsKey(key(provider, model));
        return routeHealth(provider, model, tenantId, registered);
    }

    private ProviderHealth routeHealth(
            String provider, String model, TenantId tenantId, boolean registered) {
        if (tenantId == null) return health(provider, model);
        RouteHealth state = routeHealth.get(routeKey(tenantId, provider, model));
        if (state != null) return state.toProviderHealth(provider, model, clock.instant());
        return new ProviderHealth(
                provider, model, registered, 0, clock.instant(), registered ? "registered" : "unknown model");
    }

    private RouteHealthKey routeKey(TenantId tenantId, String provider, String model) {
        return new RouteHealthKey(tenantId.value(), key(provider, model));
    }

    private String key(String provider, String model) {
        return provider + ":" + model;
    }

    private String parse(String model) {
        return model.contains(":") ? model : key("default", model);
    }
    /** 按租户和模型路由键隔离熔断健康状态。 */

    private record RouteHealthKey(long tenantId, String modelKey) {}
    /** 保存路由连续失败次数、探测时间和熔断窗口，协调恢复探测。 */

    private record RouteHealth(
            int consecutiveFailures,
            Instant checkedAt,
            String message,
            Instant openUntil,
            boolean probeInFlight) {
        private boolean healthy(Instant now) {
            return openUntil == null || (!probeInFlight && !openUntil.isAfter(now));
        }

        private ProviderHealth toProviderHealth(String provider, String model, Instant now) {
            return new ProviderHealth(
                    provider, model, healthy(now), consecutiveFailures, checkedAt, message);
        }
    }
}

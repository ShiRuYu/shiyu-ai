package com.shiyu.ai.model.implementation.infrastructure.gateway.service;

import com.shiyu.ai.model.contract.model.ChatErrorCode;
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
import java.util.ArrayList;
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
     * 以系统时钟与 30 秒熔断冷却创建路由器，目录仅含手工注册条目、策略存内存。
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
                log.warn("派生路由目录失败，降级为手工注册条目: tenantId={}", tenantId, ex);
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
     * 手工注册一个模型能力条目，叠加在派生目录之上并覆盖同 provider:model 的派生条目；
     * 同时把该模型健康状态重置为可用、连续失败清零。
     *
     * @param value 模型能力条目（provider、model、features 等）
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
     * 列出当前租户作用域下可路由的全部模型能力条目（派生目录与手工注册合并后）。
     *
     * @return 模型能力条目列表，无目录时为空
     */
    public List<ModelProviderCapabilities> models() {
        return catalog(TenantScope.current().orElse(null)).values().stream().toList();
    }

    /**
     * 保存租户路由策略：策略中任一模型引用不在该租户目录内时拒绝保存（fail-closed）；
     * 有持久仓储时落库，否则存内存。
     *
     * @param policy 路由策略，含租户、有序模型引用与 fallback/超时设置
     * @throws IllegalArgumentException 策略为 null 或引用了目录外模型时抛出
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
     * 列出租户的全部路由策略；租户为 null 时返回空列表。
     *
     * @param tenantId 目标租户，可为 null
     * @return 该租户的路由策略列表
     */
    public List<ModelRoutePolicy> policies(TenantId tenantId) {
        if (policyStore != null) return tenantId == null ? List.of() : policyStore.list(tenantId.value());
        return policies.values().stream()
                .filter(p -> tenantId != null && p.tenantId() == tenantId.value())
                .toList();
    }

    /**
     * 按 id 取租户自己的路由策略，跨租户或不存在一律视为未找到。
     *
     * @param id 策略 id
     * @param tenantId 策略所属租户
     * @return 路由策略
     * @throws IllegalArgumentException 策略不存在或不属于该租户时抛出
     */
    public ModelRoutePolicy requirePolicy(String id, TenantId tenantId) {
        return (policyStore == null ? Optional.ofNullable(policies.get(id))
                : tenantId == null ? Optional.<ModelRoutePolicy>empty() : policyStore.find(tenantId.value(), id))
                .filter(p -> tenantId != null && p.tenantId() == tenantId.value())
                .orElseThrow(() -> new IllegalArgumentException("model route not found"));
    }

    /**
     * 按策略顺序选第一个满足能力要求且健康的候选模型。
     *
     * @param policyId 路由策略 id
     * @param tenantId 策略所属租户
     * @param requiredFeatures 必须具备的能力集合，如 chat、tool_calls；为 null 时不限制
     * @return 选中的模型能力条目
     * @throws IllegalStateException 无健康候选满足要求时抛出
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
     * 按策略顺序列出可用候选：模型引用能在目录解析、能力覆盖 requiredFeatures、
     * 且该租户下未处于熔断冷却（或冷却已过可探测）。
     *
     * @param policyId 路由策略 id
     * @param tenantId 策略所属租户
     * @param requiredFeatures 必须具备的能力集合；为 null 时不限制
     * @return 有序候选列表，可为空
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
     * 按候选顺序逐个尝试调用：每候选受策略超时约束（虚拟线程执行、超时取消），
     * 成功清零该租户下连续失败并返回非 null 结果（null 结果继续试下一候选）；
     * 失败记一次连续失败（达 3 次熔断冷却），策略允许 fallback 时试下一候选，否则立即抛出。
     * 熔断探测名额被占用（tryAcquire 失败）的候选直接跳过。
     *
     * @param policyId 路由策略 id
     * @param tenantId 策略所属租户
     * @param requiredFeatures 候选必须具备的能力集合；为 null 时不限制
     * @param call 对候选模型的实际调用
     * @return 首个成功候选的非 null 结果
     * @throws IllegalStateException 无健康候选时抛出；全部失败时抛最后一个候选的异常，
     *     前序候选失败以 suppressed 附带
     */
    public <T> T executeWithFallback(
            String policyId,
            TenantId tenantId,
            java.util.Set<String> requiredFeatures,
            Function<ModelProviderCapabilities, T> call) {
        ModelRoutePolicy policy = requirePolicy(policyId, tenantId);
        RuntimeException last = null;
        List<RuntimeException> failures = new ArrayList<>();
        for (ModelProviderCapabilities candidate :
                candidates(policyId, tenantId, requiredFeatures)) {
            if (!tryAcquire(tenantId, candidate)) {
                log.warn(
                        "model route candidate skipped (circuit probe busy) route={}"
                                + " tenantId={} provider={} model={}",
                        policyId,
                        tenantId == null ? null : tenantId.value(),
                        candidate.provider(),
                        candidate.model());
                continue;
            }
            try {
                T result = invokeWithTimeout(call, candidate, policy.timeoutMs());
                markSuccess(tenantId, candidate);
                if (result != null) return result;
                log.warn(
                        "model route candidate returned null route={} tenantId={}"
                                + " provider={} model={}",
                        policyId,
                        tenantId == null ? null : tenantId.value(),
                        candidate.provider(),
                        candidate.model());
            } catch (RuntimeException ex) {
                last = ex;
                failures.add(ex);
                log.warn(
                        "model route candidate failed route={} tenantId={} provider={}"
                                + " model={} errorCode={}",
                        policyId,
                        tenantId == null ? null : tenantId.value(),
                        candidate.provider(),
                        candidate.model(),
                        ChatErrorCode.classify(ex).code(),
                        ex);
                markFailure(
                        tenantId,
                        candidate.provider(),
                        candidate.model(),
                        ChatErrorCode.classify(ex).code());
                if (!policy.fallbackOnError()) throw ex;
            }
        }
        if (last == null) {
            throw new IllegalStateException("no healthy model matches required capabilities");
        }
        // 全部失败时抛最后一个候选异常，前序失败以 suppressed 汇总，不再丢失。
        for (RuntimeException failure : failures) {
            if (failure != last
                    && !java.util.Arrays.asList(last.getSuppressed()).contains(failure)) {
                last.addSuppressed(failure);
            }
        }
        throw last;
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
     * 查模型全局健康状态（不分租户）：有失败记录返回记录，
     * 否则按当前租户目录是否含该模型返回 registered / unknown model。
     *
     * @param provider 平台代码
     * @param model 模型名
     * @return 健康状态，含是否可用、连续失败次数与最近检查时间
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
     * 记一次模型全局失败：连续失败加一，达 3 次起标记为不可用；成功路径不经此方法清零
     * （租户级健康由带 TenantId 的重载维护）。
     *
     * @param provider 平台代码
     * @param model 模型名
     * @param message 失败说明，通常为异常类名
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

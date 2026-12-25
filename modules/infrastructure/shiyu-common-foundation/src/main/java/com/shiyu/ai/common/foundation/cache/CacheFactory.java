package com.shiyu.ai.common.foundation.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.RemovalCause;
import com.github.benmanes.caffeine.cache.stats.CacheStats;

import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Caffeine 缓存的统一工厂：所有自建缓存经此创建，统一开启
 * {@code recordStats} 并按名登记到注册表，指标侧可经
 * {@link #statsSnapshot()} 拉取或经 {@link #setMetricsHook} 钩子推送，
 * 不再各调用点自建 builder、有的记统计有的不记。
 *
 * <p>容量、过期策略、ticker/scheduler、移除/淘汰监听等差异仍由调用方
 * 在 customizer 里声明（工厂不替业务定策略）；工厂预置的默认移除监听
 * 只在 debug 级别记淘汰，customizer 里再设 {@code removalListener}
 * 即覆盖默认（需要同步关闭资源的缓存必须自备监听，见索引句柄缓存）。
 *
 * <p>注册表以缓存名为键强引用持有：同名重复创建（如测试反复构造）
 * 后者覆盖前者，注册表大小以调用点个数为界，不随请求增长。
 * 缓存名应为稳定的点分标识（如 {@code iam.dict}），供指标打标。
 */
@Slf4j
public final class CacheFactory {

    private static final Map<String, Cache<?, ?>> REGISTRY = new ConcurrentHashMap<>();

    /** 指标钩子：publishStats 时逐个缓存回调（名, 统计快照）；null 表示未接指标系统。 */
    private static volatile BiConsumer<String, CacheStats> metricsHook;

    private CacheFactory() {}

    /**
     * 创建并登记一个缓存：统一 {@code recordStats} 与默认淘汰日志，
     * 其余策略由 customizer 声明。
     *
     * @param name 稳定的缓存名（指标打标用），同名后创建者覆盖注册表中的前者
     * @param customizer 容量/过期/监听等策略声明，可为空操作
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 已登记的缓存
     */
    public static <K, V> Cache<K, V> newCache(String name, Consumer<Caffeine<K, V>> customizer) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(customizer, "customizer");
        Caffeine<K, V> builder =
                Caffeine.newBuilder()
                        .recordStats()
                        .removalListener(
                                (K key, V value, RemovalCause cause) -> {
                                    if (cause.wasEvicted() && log.isDebugEnabled()) {
                                        log.debug("缓存淘汰: cache={}, cause={}", name, cause);
                                    }
                                });
        customizer.accept(builder);
        Cache<K, V> cache = builder.build();
        REGISTRY.put(name, cache);
        return cache;
    }

    /**
     * 全部已登记缓存的统计快照（名 → CacheStats），供指标采集拉取；
     * 未开启统计的缓存不会出现——经本工厂创建的缓存恒开启统计。
     *
     * @return 不可变快照，调用时刻的统计值
     */
    public static Map<String, CacheStats> statsSnapshot() {
        Map<String, CacheStats> snapshot = new ConcurrentHashMap<>();
        REGISTRY.forEach((name, cache) -> snapshot.put(name, cache.stats()));
        return Map.copyOf(snapshot);
    }

    /**
     * 接入指标钩子：之后每次 {@link #publishStats()} 逐个缓存回调；
     * 传 null 摘除。钩子异常不影响其他缓存的回调。
     *
     * @param hook 指标回调（缓存名, 统计快照），可为 null
     */
    public static void setMetricsHook(BiConsumer<String, CacheStats> hook) {
        metricsHook = hook;
    }

    /** 把当前全部缓存统计推给指标钩子；未接钩子时为空操作。 */
    public static void publishStats() {
        BiConsumer<String, CacheStats> hook = metricsHook;
        if (hook == null) {
            return;
        }
        statsSnapshot()
                .forEach(
                        (name, stats) -> {
                            try {
                                hook.accept(name, stats);
                            } catch (RuntimeException e) {
                                log.warn("缓存指标钩子回调失败: cache={}", name, e);
                            }
                        });
    }
}

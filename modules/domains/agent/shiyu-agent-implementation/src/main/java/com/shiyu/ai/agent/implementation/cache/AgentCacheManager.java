package com.shiyu.ai.agent.implementation.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 按租户与用户隔离缓存已构建的 {@code AgentDefinition}（Caffeine，上限 1000 条、写入后 30 分钟过期）。
 * 系统级定义单独存放作回退：仅当某租户确无自有定义时才允许命中，判定结果缓存在
 * {@code systemFallbacks} 中以免每次查库。同租户同 Agent 的读写由 64 个分段锁串行化，
 * 防止并发加载与失效互相覆盖。
 */
@Slf4j
@Component
public class AgentCacheManager {

    /**
     * 租户/用户条目与系统级条目共用的主缓存，键分别为 {@code tenant:<租户>:user:<用户>:<agentId>} 与 {@code system:<agentId>}。
     */
    private final Cache<String, AgentDefinition> cache;
    private final Cache<String, Boolean> systemFallbacks;

    /** 查询租户自有 Agent 定义是否存在，用于判定能否回退系统级定义。 */
    private final AgentAdminRepository agentAdminRepository;

    /** 缓存未命中时从数据库加载并构建 Agent 定义。 */
    private final AgentLoader agentLoader;
    private final Object[] tenantAgentLocks = new Object[64];

    /**
     * 创建缓存管理器并初始化主缓存、系统回退判定缓存与分段锁。
     *
     * @param agentAdminRepository 查询租户自有 Agent 定义的仓储
     * @param agentLoader {@link #listAll} 逐个加载启用中定义时使用的加载器
     */
    public AgentCacheManager(AgentAdminRepository agentAdminRepository, AgentLoader agentLoader) {
        this.agentAdminRepository = agentAdminRepository;
        this.agentLoader = agentLoader;
        Arrays.setAll(tenantAgentLocks, ignored -> new Object());
        this.cache =
                CacheFactory.newCache(
                        "agent.definitions",
                        builder ->
                                builder.maximumSize(1000)
                                        .expireAfterWrite(30, TimeUnit.MINUTES));
        this.systemFallbacks =
                CacheFactory.newCache(
                        "agent.system-fallbacks",
                        builder ->
                                builder.maximumSize(1000)
                                        .expireAfterWrite(30, TimeUnit.MINUTES));
    }

    private String key(ActorContext actor, String agentId) {
        Objects.requireNonNull(actor, "actor must not be null");
        return "tenant:"
                + actor.tenantId().value()
                + ":user:"
                + actor.userId().value()
                + ":"
                + agentId;
    }

    private String systemKey(String agentId) {
        return "system:" + agentId;
    }

    private String tenantAgentKey(TenantId tenantId, String agentId) {
        return "tenant:" + tenantId.value() + ":agent:" + agentId;
    }

    private Object lockFor(TenantId tenantId, String agentId) {
        return tenantAgentLocks[Math.floorMod(
                Objects.hash(tenantId.value(), agentId), tenantAgentLocks.length)];
    }

    /**
     * 在全部 64 个分段锁内执行跨租户操作（全租户失效、清空、系统级写入），
     * 与 getOrLoad/put/evictTenant 的单锁互斥，防止并发加载在失效之后
     * 把旧定义重新写入。锁按下标升序获取，单锁操作只取一把，不会死锁。
     */
    private void withAllLocks(Runnable action) {
        withAllLocks(0, action);
    }

    private void withAllLocks(int index, Runnable action) {
        if (index == tenantAgentLocks.length) {
            action.run();
            return;
        }
        synchronized (tenantAgentLocks[index]) {
            withAllLocks(index + 1, action);
        }
    }

    /**
     * 只读缓存查询，不触发数据库加载：先查该租户该用户的条目，未命中再查系统级定义。
     * 注意此处不校验系统回退判定，系统级定义存在即返回；需要严格隔离判定请用 {@link #getOrLoad}。
     *
     * @param actor 操作者上下文，提供租户与用户标识以拼缓存键
     * @param agentId Agent 标识
     * @return 命中的 Agent 定义；租户条目与系统级条目均未命中时返回 {@code null}
     */
    public AgentDefinition get(ActorContext actor, String agentId) {
        AgentDefinition scoped = cache.getIfPresent(key(actor, agentId));
        if (scoped != null) {
            return scoped;
        }
        return cache.getIfPresent(systemKey(agentId));
    }

    /**
     * 写入该租户该用户的 Agent 定义，并清除该租户的系统回退判定（已有自有定义后不再回退）。
     *
     * @param actor 操作者上下文，提供租户与用户标识
     * @param agentId Agent 标识
     * @param agent 已构建完成的 Agent 定义
     */
    public void put(ActorContext actor, String agentId, AgentDefinition agent) {
        synchronized (lockFor(actor.tenantId(), agentId)) {
            cache.put(key(actor, agentId), agent);
            systemFallbacks.invalidate(tenantAgentKey(actor.tenantId(), agentId));
        }
        log.debug(
                "租户 Agent 缓存已写入: tenantSelected={}, userPresent={}, agentIdPresent={}",
                actor.tenantId() != null,
                actor.userId() != null,
                agentId != null);
    }

    /**
     * 以 {@code agent.getAgentId()} 为键写入系统级定义，供无自有定义的租户回退使用；
     * 不清除已有回退判定，判定过期或被失效后才重新评估。
     *
     * @param agent 系统级 Agent 定义
     */
    public void putSystem(AgentDefinition agent) {
        // 系统条目被所有租户的 getOrLoad 在各自的分段锁内读取，
        // 写入须与全部锁互斥，避免回退判定与系统条目不一致的中间态被读到。
        withAllLocks(() -> cache.put(systemKey(agent.getAgentId()), agent));
        log.debug("系统 Agent 缓存已写入: agentIdPresent={}", agent.getAgentId() != null);
    }

    /**
     * 取 Agent 定义，缓存未命中时加载：先查租户条目；系统级定义存在且回退判定已缓存时
     * 直接按判定返回系统级定义或 {@code null}；否则经 {@code loader} 查库，加载成功入缓存并清除判定，
     * 加载不到且有系统级定义时再查库确认该租户是否确无自有定义，缓存判定后决定回退或返回 {@code null}。
     * 整个过程在该租户该 Agent 的分段锁内执行，避免并发重复加载。
     *
     * @param actor 操作者上下文，提供租户与用户标识
     * @param agentId Agent 标识
     * @param loader 缓存未命中时从数据库加载定义的加载器
     * @return 租户自有定义、允许回退时的系统级定义；均不可得时返回 {@code null}
     */
    public AgentDefinition getOrLoad(ActorContext actor, String agentId, AgentLoader loader) {
        synchronized (lockFor(actor.tenantId(), agentId)) {
            String k = key(actor, agentId);
            AgentDefinition cached = cache.getIfPresent(k);
            if (cached != null) {
                log.debug(
                        "缓存命中: tenantSelected={}, userPresent={}, agentIdPresent={}",
                        actor.tenantId() != null,
                        actor.userId() != null,
                        agentId != null);
                return cached;
            }
            AgentDefinition system = cache.getIfPresent(systemKey(agentId));
            String fallbackKey = tenantAgentKey(actor.tenantId(), agentId);
            Boolean fallbackAllowed = systemFallbacks.getIfPresent(fallbackKey);
            if (system != null && fallbackAllowed != null) {
                return fallbackAllowed ? system : null;
            }
            AgentDefinition loaded = loader.loadFromDb(actor, agentId);
            if (loaded != null) {
                cache.put(k, loaded);
                systemFallbacks.invalidate(fallbackKey);
                log.info(
                        "缓存加载: tenantSelected={}, userPresent={}, agentIdPresent={}",
                        actor.tenantId() != null,
                        actor.userId() != null,
                        agentId != null);
                return loaded;
            }
            if (system != null) {
                boolean noTenantDefinition =
                        agentAdminRepository.selectByAgentId(actor.tenantId(), agentId) == null;
                systemFallbacks.put(fallbackKey, noTenantDefinition);
                return noTenantDefinition ? system : null;
            }
            return null;
        }
    }

    /**
     * 按 {@code :<agentId>} 后缀删除所有租户、所有用户及系统级的该 Agent 条目与回退判定，
     * 即全租户失效，适用于 Agent 下线或系统级定义变更。
     *
     * @param agentId Agent 标识
     */
    public void evict(String agentId) {
        // 跨全部租户失效：须等所有进行中的 getOrLoad 完成后再删除，
        // 否则加载线程会在失效后把旧定义写回，失效被抵消。
        withAllLocks(
                () -> {
                    cache.asMap().keySet().removeIf(k -> k.endsWith(":" + agentId));
                    systemFallbacks.asMap().keySet().removeIf(k -> k.endsWith(":" + agentId));
                });
        log.info("缓存已清除: agentIdPresent={}", agentId != null);
    }

    /** 清除本租户所有用户的指定 Agent 缓存，保留其他租户和系统定义。 */
    public void evictTenant(TenantId tenantId, String agentId) {
        synchronized (lockFor(tenantId, agentId)) {
            String tenantPrefix = "tenant:" + tenantId.value() + ":user:";
            String agentSuffix = ":" + agentId;
            cache.asMap().keySet().removeIf(
                    key -> key.startsWith(tenantPrefix) && key.endsWith(agentSuffix));
            systemFallbacks.invalidate(tenantAgentKey(tenantId, agentId));
        }
    }

    /**
     * 只删除该租户该用户的条目，并清除该租户的系统回退判定，下次 {@link #getOrLoad} 重新加载与判定；
     * 其他用户与系统级定义不受影响。
     *
     * @param actor 操作者上下文，提供租户与用户标识
     * @param agentId Agent 标识
     */
    public void evict(ActorContext actor, String agentId) {
        synchronized (lockFor(actor.tenantId(), agentId)) {
            cache.invalidate(key(actor, agentId));
            systemFallbacks.invalidate(tenantAgentKey(actor.tenantId(), agentId));
        }
        log.debug(
                "缓存已清除: tenantSelected={}, userPresent={}, agentIdPresent={}",
                actor.tenantId() != null,
                actor.userId() != null,
                agentId != null);
    }

    /** 清空全部租户条目、系统级条目与回退判定。 */
    public void evictAll() {
        withAllLocks(
                () -> {
                    cache.invalidateAll();
                    systemFallbacks.invalidateAll();
                });
        log.info("全部缓存已清除");
    }

    /**
     * 判断该租户该用户的条目是否在缓存中，不含系统级回退条目。
     *
     * @param actor 操作者上下文，提供租户与用户标识
     * @param agentId Agent 标识
     * @return 租户条目存在时返回 {@code true}
     */
    public boolean containsKey(ActorContext actor, String agentId) {
        return cache.getIfPresent(key(actor, agentId)) != null;
    }

    /**
     * 列出该租户全部启用中 Agent 的定义：先查库得到启用清单，再逐个 {@link #getOrLoad}
     * （命中缓存、查库加载或系统回退），加载不到的过滤掉。
     *
     * @param actor 操作者上下文，提供租户与用户标识
     * @return 启用中且可加载的 Agent 定义列表
     */
    public List<AgentDefinition> listAll(ActorContext actor) {
        List<AgentDefBO> activeDefs = agentAdminRepository.selectAllActive(actor.tenantId());
        return activeDefs.stream()
                .map(
                        def -> {
                            String agentId = def.getAgentId();
                            return getOrLoad(actor, agentId, agentLoader);
                        })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * 清理已过期条目后返回主缓存的估算条目数（含系统级条目）。
     *
     * @return 估算条目数
     */
    public long estimatedSize() {
        cache.cleanUp();
        return cache.estimatedSize();
    }
}

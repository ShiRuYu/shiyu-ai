package com.shiyu.ai.agent.implementation.runtime.model;

import com.github.benmanes.caffeine.cache.Cache;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 单次执行的短期记忆：按租户与执行标识在 Caffeine 缓存中保存消息流水与变量表，
 * 供短期记忆节点读写；2 小时未访问即过期、最多保留 10000 个执行，数据不落盘。
 *
 * <p>每条消息记录追加时刻，回读时可按调用方给定的最大存活时长过滤并顺带清理
 * 已过期消息（短期记忆节点的 messageExpiryTime 即经此生效）；不给时长则不过滤。
 */
public class AgentExecutionContext {
    private final Cache<String, State> states =
            CacheFactory.newCache(
                    "agent.execution-context",
                    builder ->
                            builder.expireAfterAccess(Duration.ofHours(2)).maximumSize(10_000));

    /** 消息追加时刻的时钟，生产用系统时钟，测试可注入可控时钟。 */
    private final Clock clock;

    /** 以系统时钟创建执行上下文。 */
    public AgentExecutionContext() {
        this(Clock.systemUTC());
    }

    /**
     * 以指定时钟创建执行上下文，供测试控制消息过期判定。
     *
     * @param clock 消息追加与过期判定共用的时钟
     */
    public AgentExecutionContext(Clock clock) {
        this.clock = java.util.Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * 向该执行的消息流水尾部追加一条 {@code role: content}；正文为空白时直接忽略，
     * 该执行尚无状态时新建。
     *
     * @param tenantId 执行所属租户，与执行标识共同定位状态
     * @param executionId 执行标识
     * @param role 消息角色标识，原样拼在正文之前
     * @param content 消息正文，为空或纯空白时不追加
     */
    public void append(TenantId tenantId, String executionId, String role, String content) {
        if (content == null || content.isBlank()) return;
        State state = states.get(key(tenantId, executionId), k -> new State());
        synchronized (state.messages) {
            state.messages.add(new Message(clock.millis(), role + ": " + content));
        }
    }

    /**
     * 取该执行最近的消息，按追加顺序返回，不做过期过滤；不新建状态。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @param limit 最多取多少条，小于 1 时按 1 条计
     * @return 最近消息的快照副本；该执行无状态时为空列表
     */
    public List<String> messages(TenantId tenantId, String executionId, int limit) {
        return messages(tenantId, executionId, limit, 0L);
    }

    /**
     * 取该执行最近且未过期的消息，按追加顺序返回；不新建状态。
     *
     * <p>先按最大存活时长剔除已过期消息并从存储中一并清理（后续回读不再出现），
     * 再取最近 {@code limit} 条。{@code maxAgeMillis} 小于等于 0 表示不启用过期过滤。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @param limit 最多取多少条，小于 1 时按 1 条计
     * @param maxAgeMillis 消息最大存活时长（毫秒），追加时刻距今超过此时长即过期；
     *                     小于等于 0 时不过滤
     * @return 最近未过期消息的快照副本；该执行无状态时为空列表
     */
    public List<String> messages(
            TenantId tenantId, String executionId, int limit, long maxAgeMillis) {
        State state = states.getIfPresent(key(tenantId, executionId));
        if (state == null) return List.of();
        synchronized (state.messages) {
            if (maxAgeMillis > 0) {
                long cutoff = clock.millis() - maxAgeMillis;
                state.messages.removeIf(message -> message.appendedAtMillis() < cutoff);
            }
            int from = Math.max(0, state.messages.size() - Math.max(1, limit));
            return state.messages.subList(from, state.messages.size()).stream()
                    .map(Message::text)
                    .toList();
        }
    }

    /**
     * 取得该执行的变量表本身，调用方直接读写其中的键值；该执行尚无状态时新建空状态。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 可变的并发变量表，与后续调用返回的是同一张表
     */
    public Map<String, Object> variables(TenantId tenantId, String executionId) {
        return states.get(key(tenantId, executionId), k -> new State()).variables;
    }

    /**
     * 丢弃该执行的全部消息与变量；该执行无状态时无副作用。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     */
    public void clear(TenantId tenantId, String executionId) {
        states.invalidate(key(tenantId, executionId));
    }

    private static String key(TenantId tenantId, String executionId) {
        return java.util.Objects.requireNonNull(tenantId, "tenantId must not be null").value()
                + ":"
                + java.util.Objects.requireNonNull(executionId, "executionId must not be null");
    }

    /** 单个执行的短期记忆容器：带追加时刻的消息流水与变量表。 */
    private static final class State {
        private final List<Message> messages = new ArrayList<>();
        private final Map<String, Object> variables = new ConcurrentHashMap<>();
    }

    /** 一条短期消息：追加时刻（epoch 毫秒）与 {@code role: content} 文本。 */
    private record Message(long appendedAtMillis, String text) {}
}

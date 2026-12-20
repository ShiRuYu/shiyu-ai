package com.shiyu.ai.tooling.implementation.plugin.market.adapter;
import com.shiyu.ai.tooling.implementation.plugin.market.model.PluginMarketEntry;
import com.shiyu.ai.tooling.implementation.plugin.market.port.PluginMarketStore;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link PluginMarketStore} 的内存实现：无持久化存储 Bean 时作为兜底，
 * 条目以 id + version 为键存在 {@link ConcurrentHashMap} 中，进程重启即丢失。
 */
@Component
@ConditionalOnMissingBean(PluginMarketStore.class)
public class InMemoryPluginMarketStore implements PluginMarketStore {
    private final ConcurrentHashMap<String, PluginMarketEntry> entries = new ConcurrentHashMap<>();

    /**
     * 以 id + version 为键保存条目；同版本已存在时抛
     * {@link IllegalStateException}，不覆盖旧条目。
     *
     * @param entry 待保存条目
     * @return 已保存的条目本身
     */
    @Override
    public PluginMarketEntry save(PluginMarketEntry entry) {
        String key = key(entry.id(), entry.version());
        if (entries.putIfAbsent(key, entry) != null)
            throw new IllegalStateException("plugin version already exists");
        return entry;
    }

    /**
     * 返回全部条目（含已禁用），按 id 升序；同 id 多版本之间的顺序不保证。
     *
     * @return 全部市场条目，无数据时为空列表
     */
    @Override
    public List<PluginMarketEntry> list() {
        return entries.values().stream()
                .sorted(java.util.Comparator.comparing(PluginMarketEntry::id))
                .toList();
    }

    /**
     * 在该 id 的所有版本中取 {@code publishedAt} 最大的一版，不区分是否已禁用。
     *
     * @param id 插件 id
     * @return 最新发布版条目；该 id 无任何版本时为空
     */
    @Override
    public Optional<PluginMarketEntry> find(String id) {
        return entries.values().stream()
                .filter(entry -> entry.id().equals(id))
                .max(java.util.Comparator.comparing(PluginMarketEntry::publishedAt));
    }

    /**
     * 把该 id 的全部版本替换为 {@code enabled=false} 的副本，其余字段不变；
     * id 不存在时无操作。
     *
     * @param id 插件 id
     */
    @Override
    public void disable(String id) {
        entries.replaceAll(
                (key, value) ->
                        value.id().equals(id)
                                ? new PluginMarketEntry(
                                        value.id(),
                                        value.version(),
                                        value.source(),
                                        value.manifest(),
                                        value.signature(),
                                        value.publisherKey(),
                                        value.permissions(),
                                        value.checksum(),
                                        value.updatePolicy(),
                                        value.publishedAt(),
                                        false)
                                : value);
    }

    private static String key(String id, String version) {
        return id + "\u0000" + version;
    }
}

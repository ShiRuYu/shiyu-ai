package com.shiyu.ai.tooling.implementation.plugin.market.port;
import com.shiyu.ai.tooling.implementation.plugin.market.model.PluginMarketEntry;

import java.util.List;
import java.util.Optional;

/**
 * 插件市场条目的存储端口。条目按插件 id + version 保存为不可变版本，
 * 按 id 查询取最新发布的一版，禁用是软下线（{@code enabled=false}）而非删除。
 * 实现有 JDBC 持久化与内存兜底两种。
 */
public interface PluginMarketStore {
    /**
     * 保存一个插件版本；同 id + version 已存在时拒绝覆盖（内存实现抛
     * {@link IllegalStateException}，JDBC 实现靠表约束报错）。
     *
     * @param entry 待保存条目，调用方已完成签名与校验和校验
     * @return 已保存的条目
     */
    PluginMarketEntry save(PluginMarketEntry entry);

    /**
     * 列出全部条目，含已禁用与同 id 的多个版本；排序由实现决定。
     *
     * @return 全部市场条目，无数据时为空列表
     */
    List<PluginMarketEntry> list();

    /**
     * 按插件 id 取 {@code publishedAt} 最新的一版，不区分是否已禁用。
     *
     * @param id 插件 id
     * @return 最新发布版条目；该 id 无任何版本时为空
     */
    Optional<PluginMarketEntry> find(String id);

    /**
     * 把该 id 的全部版本置为 {@code enabled=false} 软下线，不删除记录；
     * id 不存在时无操作。
     *
     * @param id 插件 id
     */
    void disable(String id);
}

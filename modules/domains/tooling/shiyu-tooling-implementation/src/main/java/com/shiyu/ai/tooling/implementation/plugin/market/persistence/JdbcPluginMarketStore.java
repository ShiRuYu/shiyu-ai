package com.shiyu.ai.tooling.implementation.plugin.market.persistence;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.tooling.implementation.plugin.market.model.PluginMarketEntry;
import com.shiyu.ai.tooling.implementation.plugin.market.port.PluginMarketStore;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

/**
 * {@link PluginMarketStore} 的 JDBC 实现：条目落 {@code PLUGIN_MARKET_ENTRY} 表，
 * {@code permissions} 以 JSON 数组存入 {@code PERMISSIONS_JSON} 列，
 * 数据源固定为 {@code agentDataSource}。
 */
@Component
public class JdbcPluginMarketStore implements PluginMarketStore {
    /** 基于 {@code agentDataSource} 构造的 JdbcTemplate。 */
    private final JdbcTemplate jdbc;

    /**
     * 注入插件市场表所在数据源并据此构造 JdbcTemplate。
     *
     * @param dataSource {@code agentDataSource} 数据源，插件市场表所在库
     */
    public JdbcPluginMarketStore(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /**
     * 向 {@code PLUGIN_MARKET_ENTRY} INSERT 一行新版本，不做 upsert；
     * 同 id + version 重复插入由表约束报错。{@code permissions} 序列化为 JSON 存储。
     *
     * @param entry 待保存条目
     * @return 已保存的条目本身
     */
    @Override
    public PluginMarketEntry save(PluginMarketEntry entry) {
        jdbc.update(
                "INSERT INTO PLUGIN_MARKET_ENTRY"
                    + " (ID,VERSION,SOURCE,MANIFEST,SIGNATURE,PUBLISHER_KEY,PERMISSIONS_JSON,CHECKSUM,UPDATE_POLICY,PUBLISHED_AT,ENABLED)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                entry.id(),
                entry.version(),
                entry.source(),
                entry.manifest(),
                entry.signature(),
                entry.publisherKey(),
                JSONUtils.toJsonString(entry.permissions()),
                entry.checksum(),
                entry.updatePolicy(),
                Timestamp.from(entry.publishedAt()),
                entry.enabled());
        return entry;
    }

    /**
     * 查询全部条目（含已禁用），按 ID 升序、同 id 内按 PUBLISHED_AT 降序。
     *
     * @return 全部市场条目，无数据时为空列表
     */
    @Override
    public List<PluginMarketEntry> list() {
        return jdbc.query(
                "SELECT * FROM PLUGIN_MARKET_ENTRY ORDER BY ID, PUBLISHED_AT DESC",
                (r, n) -> map(r));
    }

    /**
     * 按 ID 查询并按 PUBLISHED_AT 降序取首行，即最新发布版；不区分是否已禁用。
     *
     * @param id 插件 id
     * @return 最新发布版条目；该 id 无任何版本时为空
     */
    @Override
    public Optional<PluginMarketEntry> find(String id) {
        return jdbc
                .query(
                        "SELECT * FROM PLUGIN_MARKET_ENTRY WHERE ID=? ORDER BY PUBLISHED_AT DESC",
                        (r, n) -> map(r),
                        id)
                .stream()
                .findFirst();
    }

    /**
     * 把该 ID 全部版本的 ENABLED 置为 FALSE 软下线；id 不存在时更新 0 行、无操作。
     *
     * @param id 插件 id
     */
    @Override
    public void disable(String id) {
        jdbc.update("UPDATE PLUGIN_MARKET_ENTRY SET ENABLED=FALSE WHERE ID=?", id);
    }

    @SuppressWarnings("unchecked")
    private PluginMarketEntry map(java.sql.ResultSet r) throws java.sql.SQLException {
        List<String> permissions =
                JSONUtils.parseObject(r.getString("PERMISSIONS_JSON"), List.class);
        Timestamp published = r.getTimestamp("PUBLISHED_AT");
        return new PluginMarketEntry(
                r.getString("ID"),
                r.getString("VERSION"),
                r.getString("SOURCE"),
                r.getString("MANIFEST"),
                r.getString("SIGNATURE"),
                r.getString("PUBLISHER_KEY"),
                permissions == null ? List.of() : permissions,
                r.getString("CHECKSUM"),
                r.getString("UPDATE_POLICY"),
                published == null ? Instant.EPOCH : published.toInstant(),
                r.getBoolean("ENABLED"));
    }
}

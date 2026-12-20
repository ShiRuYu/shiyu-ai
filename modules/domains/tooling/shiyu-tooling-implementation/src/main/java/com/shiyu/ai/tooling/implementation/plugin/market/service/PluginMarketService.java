package com.shiyu.ai.tooling.implementation.plugin.market.service;
import com.shiyu.ai.tooling.implementation.plugin.market.adapter.InMemoryPluginMarketStore;
import com.shiyu.ai.tooling.implementation.plugin.market.model.PluginMarketEntry;
import com.shiyu.ai.tooling.implementation.plugin.market.port.PluginMarketStore;

import com.shiyu.ai.tooling.implementation.plugin.security.PluginSignatureVerifier;
import com.shiyu.ai.tooling.implementation.plugin.security.TrustedPublisherRegistry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * 插件市场发布服务：发布前校验 manifest 签名、发布者信任与校验和，
 * 通过后以当前时间、{@code enabled=true} 落库；列表/查询/禁用直接委托存储端口。
 */
@Service
public class PluginMarketService {
    /** 市场条目存储端口，缺省为内存实现。 */
    private final PluginMarketStore store;
    /** 可信发布者公钥注册表，签名发布时据此放行。 */
    private final TrustedPublisherRegistry publishers;
    /** 配置开关 {@code shiyu.plugins.development-mode}，与发布入参同为 true 才允许未签名发布。 */
    private final boolean developmentMode;

    /**
     * 容器中已有 {@link PluginMarketStore} Bean（如 JDBC 实现）时使用它，
     * 否则新建 {@link InMemoryPluginMarketStore} 兜底。
     *
     * @param stores 存储端口的延迟提供者
     * @param developmentMode 配置 {@code shiyu.plugins.development-mode}，默认 false；
     *                        与 {@link #publish} 入参同为 true 才允许未签名发布
     */
    public PluginMarketService(
            ObjectProvider<PluginMarketStore> stores,
            @Value("${shiyu.plugins.development-mode:false}") boolean developmentMode) {
        this.store = stores.getIfAvailable(InMemoryPluginMarketStore::new);
        this.publishers = new TrustedPublisherRegistry();
        this.developmentMode = developmentMode;
    }

    /**
     * 校验后发布一个插件版本。放行规则：未签名或签名无效时，仅当配置与入参的
     * 开发模式同为 true 才允许；已签名且非开发放行时，发布者公钥必须在可信注册表中；
     * 入参校验和非空时必须与 manifest 的 SHA-256 一致（忽略大小写）。
     * 落库条目的校验和以服务端计算值为准，{@code publishedAt} 取当前时间、
     * {@code enabled} 置 true，其余字段沿用入参；同 id + version 重复发布由存储拒绝。
     *
     * @param entry 待发布条目，含 manifest、签名与发布者公钥
     * @param developmentMode 本次发布是否请求开发模式放行，需与配置开关同为 true 才生效
     * @return 已落库的条目
     * @throws SecurityException 签名无效、发布者不受信或校验和不一致时抛出
     */
    public PluginMarketEntry publish(PluginMarketEntry entry, boolean developmentMode) {
        boolean allowUnsigned = this.developmentMode && developmentMode;
        boolean signed =
                PluginSignatureVerifier.verify(
                        entry.manifest(), entry.signature(), entry.publisherKey());
        if (!signed && !allowUnsigned)
            throw new SecurityException("unsigned or invalid plugin manifest");
        if (signed && !allowUnsigned && !publishers.isTrusted(entry.publisherKey())) {
            throw new SecurityException("plugin publisher is not trusted");
        }
        String checksum = PluginSignatureVerifier.sha256(entry.manifest());
        if (entry.checksum() != null
                && !entry.checksum().isBlank()
                && !checksum.equalsIgnoreCase(entry.checksum())) {
            throw new SecurityException("plugin manifest checksum mismatch");
        }
        PluginMarketEntry stored =
                new PluginMarketEntry(
                        entry.id(),
                        entry.version(),
                        entry.source(),
                        entry.manifest(),
                        entry.signature(),
                        entry.publisherKey(),
                        entry.permissions(),
                        checksum,
                        entry.updatePolicy(),
                        Instant.now(),
                        true);
        return store.save(stored);
    }

    /**
     * 列出市场全部条目，含已禁用与同 id 的多个版本。
     *
     * @return 全部市场条目，无数据时为空列表
     */
    public List<PluginMarketEntry> list() {
        return store.list();
    }

    /**
     * 取该 id 最新发布的一版，不区分是否已禁用。
     *
     * @param id 插件 id
     * @return 最新发布版条目；该 id 无任何版本时返回 {@code null}
     */
    public PluginMarketEntry find(String id) {
        return store.find(id).orElse(null);
    }

    /**
     * 软下线该 id 的全部版本（{@code enabled=false}），不删除记录。
     *
     * @param id 插件 id
     */
    public void disable(String id) {
        store.disable(id);
    }
}

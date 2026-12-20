package com.shiyu.ai.tooling.implementation.plugin.market.model;

import java.time.Instant;
import java.util.List;

/**
 * 插件市场条目：一个可安装插件版本的发布信息，安装前据签名与校验和验真。
 * id、version、manifest 必填非空；updatePolicy 为空默认 MANUAL。
 *
 * @param id 插件标识
 * @param version 插件版本号
 * @param source 发布来源
 * @param manifest 插件清单原文（JSON）
 * @param signature 发布签名，供安装时验签
 * @param publisherKey 发布者公钥标识
 * @param permissions 插件声明需要的权限列表，为空时归一化为空列表
 * @param checksum 包校验和，可空（旧条目无此字段）
 * @param updatePolicy 更新策略，如 MANUAL 手动更新
 * @param publishedAt 发布时间
 * @param enabled 是否上架可用
 */
public record PluginMarketEntry(
        String id,
        String version,
        String source,
        String manifest,
        String signature,
        String publisherKey,
        List<String> permissions,
        String checksum,
        String updatePolicy,
        Instant publishedAt,
        boolean enabled) {
    public PluginMarketEntry(
            String id,
            String version,
            String source,
            String manifest,
            String signature,
            String publisherKey,
            List<String> permissions,
            Instant publishedAt,
            boolean enabled) {
        this(
                id,
                version,
                source,
                manifest,
                signature,
                publisherKey,
                permissions,
                null,
                "MANUAL",
                publishedAt,
                enabled);
    }

    public PluginMarketEntry {
        if (id == null || id.isBlank() || version == null || version.isBlank())
            throw new IllegalArgumentException("plugin id/version required");
        if (manifest == null || manifest.isBlank())
            throw new IllegalArgumentException("plugin manifest is required");
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
        updatePolicy = updatePolicy == null || updatePolicy.isBlank() ? "MANUAL" : updatePolicy;
    }
}

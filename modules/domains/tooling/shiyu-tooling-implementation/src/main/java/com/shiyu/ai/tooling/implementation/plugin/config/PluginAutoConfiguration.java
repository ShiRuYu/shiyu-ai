package com.shiyu.ai.tooling.implementation.plugin.config;

import com.shiyu.ai.tooling.implementation.plugin.registry.PluginRegistry;
import com.shiyu.ai.tooling.implementation.plugin.sandbox.PluginSandbox;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 插件子系统装配：shiyu.plugin.enabled 未设置或为 true 时生效（设为 false 整体
 * 关闭），提供沙箱与注册表 Bean，两者均可被自定义 Bean 覆盖。
 */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "shiyu.plugin.enabled", havingValue = "true", matchIfMissing = true)
public class PluginAutoConfiguration {

    /**
     * 默认超时的插件沙箱 Bean。
     *
     * @return PluginSandbox 实例
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    public PluginSandbox pluginSandbox() {
        return new PluginSandbox();
    }

    /**
     * 插件注册表 Bean：插件目录取系统属性 shiyu.plugins.dir（默认 plugins）。
     * in-process 加载仍默认关闭，需另设 shiyu.plugins.in-process=true 才扫描加载插件。
     *
     * @return PluginRegistry 实例
     */
    @Bean
    @ConditionalOnMissingBean
    public PluginRegistry pluginRegistry() {
        String pluginsDir = System.getProperty("shiyu.plugins.dir", "plugins");
        log.info("初始化插件系统, 目录: {}", pluginsDir);
        return new PluginRegistry(pluginsDir);
    }
}

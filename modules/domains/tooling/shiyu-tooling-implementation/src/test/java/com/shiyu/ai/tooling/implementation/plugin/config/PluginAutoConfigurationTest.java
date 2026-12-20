package com.shiyu.ai.tooling.implementation.plugin.config;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

/**
 * 验证插件自动装配暴露沙箱与注册表 Bean。
 */
class PluginAutoConfigurationTest {
    @Test
    void exposesSandboxAndRegistryBeans() {
        PluginAutoConfiguration configuration = new PluginAutoConfiguration();
        assertNotNull(configuration.pluginSandbox());
        assertNotNull(configuration.pluginRegistry());
    }
}

package com.shiyu.ai.tooling.contract.plugin.spi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 校验从 implementation 上移到 contract 的插件 SPI 在新包下行为不变。
 *
 * <p>插件是独立部署单元（JAR 动态加载），其 SPI 属于对外协作面，应由 contract 模块拥有，
 * 而不是 implementation 模块。
 */
class PluginSpiTest {

    @Test
    void pluginLifecycleDefaultsAreNoOps() {
        Plugin plugin =
                new Plugin() {
                    @Override
                    public String getId() {
                        return "demo";
                    }

                    @Override
                    public String getName() {
                        return "demo";
                    }

                    @Override
                    public String getVersion() {
                        return "1.0";
                    }
                };
        // 生命周期默认方法不抛错、不做事。
        plugin.init(new PluginContext("demo", "/tmp/demo", Map.of()));
        plugin.start();
        plugin.stop();
        plugin.destroy();

    }

    @Test
    void pluginDescriptorCarriesIdentityAndVerifiedPublisherKey() {
        PluginDescriptor descriptor =
                new PluginDescriptor(
                        "demo",
                        "Demo",
                        "1.0",
                        "desc",
                        "author",
                        "com.example.DemoPlugin",
                        Map.of("k", "v"),
                        "base64-publisher-key");
        assertEquals("demo", descriptor.getId());
        assertEquals("Demo", descriptor.getName());
        assertEquals("1.0", descriptor.getVersion());
        assertEquals("com.example.DemoPlugin", descriptor.getEntryClass());
        assertEquals("base64-publisher-key", descriptor.getPublisherKey());
        assertEquals(PluginDescriptor.PluginState.INSTALLED, descriptor.getState());
        // ACTIVE 只能经 STARTING 到达：直接迁移被守卫拒绝且状态不变。
        assertFalse(
                PluginDescriptor.PluginState.INSTALLED.canTransitionTo(
                        PluginDescriptor.PluginState.ACTIVE));
        assertThrows(
                IllegalStateException.class,
                () -> descriptor.setState(PluginDescriptor.PluginState.ACTIVE));
        assertEquals(PluginDescriptor.PluginState.INSTALLED, descriptor.getState());
        descriptor.setState(PluginDescriptor.PluginState.RESOLVED);
        descriptor.setState(PluginDescriptor.PluginState.INSTALLED);
        descriptor.setState(PluginDescriptor.PluginState.STARTING);
        descriptor.setState(PluginDescriptor.PluginState.ACTIVE);
        assertEquals(PluginDescriptor.PluginState.ACTIVE, descriptor.getState());
        descriptor.setState(PluginDescriptor.PluginState.STOPPING);
        descriptor.setState(PluginDescriptor.PluginState.STOPPED);
        assertEquals(PluginDescriptor.PluginState.STOPPED, descriptor.getState());
    }

    @Test
    void pluginDescriptorWithoutPublisherKeyMeansUnverified() {
        PluginDescriptor descriptor =
                new PluginDescriptor(
                        "demo", "Demo", "1.0", "desc", "author", "com.example.DemoPlugin", Map.of());
        assertNull(descriptor.getPublisherKey());
    }

    @Test
    void pluginContextExposesIdentityDirectoryAndConfig() {
        PluginContext context = new PluginContext("demo", "/tmp/demo", Map.of("k", "v"));
        assertEquals("demo", context.getPluginId());
        assertEquals("/tmp/demo", context.getPluginDir());
        assertEquals("v", context.getConfig().get("k"));
    }
}

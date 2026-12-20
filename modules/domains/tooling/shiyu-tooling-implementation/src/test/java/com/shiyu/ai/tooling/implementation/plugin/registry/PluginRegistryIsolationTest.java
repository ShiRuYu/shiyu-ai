package com.shiyu.ai.tooling.implementation.plugin.registry;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 验证生产模式插件注册表拒绝 in-process 安装。
 */
class PluginRegistryIsolationTest {
    @Test
    void productionRegistryRejectsInProcessInstall() throws Exception {
        Path directory = Files.createTempDirectory("shiyu-plugin");
        PluginRegistry registry = new PluginRegistry(directory.toString(), false);
        PluginDescriptor descriptor =
                new PluginDescriptor("demo", "Demo", "1.0.0", "", "", "", java.util.Map.of());
        assertThrows(
                SecurityException.class,
                () ->
                        registry.install(
                                descriptor,
                                new Plugin() {
                                    public String getId() {
                                        return "demo";
                                    }

                                    public String getName() {
                                        return "Demo";
                                    }

                                    public String getVersion() {
                                        return "1.0.0";
                                    }
                                }));
    }
}

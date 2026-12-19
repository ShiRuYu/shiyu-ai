package com.shiyu.ai.tooling.implementation.plugin.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor;
import com.shiyu.ai.tooling.implementation.plugin.registry.PluginRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/**
 * 验证插件资源生命周期：卸载销毁实例、加载失败不误关旧插件、同 ID 重载关闭旧 ClassLoader。
 */
class PluginResourceLifecycleTest {

    private static final String MARKER = "shiyu-plugin-marker.txt";

    @TempDir Path tempDir;

    @BeforeEach
    void resetDestroyCounter() {
        CountingPlugin.DESTROYED.set(0);
    }

    @Test
    void reloadDestroysOldPluginAndClosesOldClassLoader() throws Exception {
        PluginLoader loader = new PluginLoader();
        Path jar = writePluginJar("demo-v1.jar");
        loader.loadFromJar(jar, descriptor("jar-demo"));
        URLClassLoader firstLoader = loader.classLoaderOf("jar-demo");
        assertNotNull(firstLoader);
        assertNotNull(firstLoader.getResource(MARKER));

        loader.loadFromJar(writePluginJar("demo-v2.jar"), descriptor("jar-demo"));

        assertEquals(1, CountingPlugin.DESTROYED.get(), "被替换的旧实例应被销毁一次");
        assertNull(firstLoader.getResource(MARKER), "旧 ClassLoader 应已关闭");
        URLClassLoader secondLoader = loader.classLoaderOf("jar-demo");
        assertNotSame(firstLoader, secondLoader);
        assertNotNull(secondLoader.getResource(MARKER), "新 ClassLoader 应保持可用");
        loader.closeAll();
    }

    @Test
    void failedReloadKeepsOldPluginAndClassLoader() throws Exception {
        PluginLoader loader = new PluginLoader();
        loader.loadFromJar(writePluginJar("demo.jar"), descriptor("jar-demo"));
        URLClassLoader firstLoader = loader.classLoaderOf("jar-demo");
        assertNotNull(firstLoader);

        // 同 ID 的空 JAR 加载失败：只关本次新建的加载器，旧插件与旧加载器不受影响。
        Path emptyJar = tempDir.resolve("empty.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(emptyJar))) {
            output.flush();
        }
        PluginDescriptor failedAttempt = descriptor("jar-demo");
        assertThrows(RuntimeException.class, () -> loader.loadFromJar(emptyJar, failedAttempt));
        assertEquals(PluginDescriptor.PluginState.FAILED, failedAttempt.getState());

        // JAR 不存在同样不影响旧插件。
        assertThrows(
                RuntimeException.class,
                () -> loader.loadFromJar(tempDir.resolve("missing.jar"), descriptor("jar-demo")));

        assertEquals(0, CountingPlugin.DESTROYED.get(), "加载失败不应销毁旧实例");
        assertSame(firstLoader, loader.classLoaderOf("jar-demo"));
        assertNotNull(firstLoader.getResource(MARKER), "旧 ClassLoader 不应被误关");
        loader.closeAll();
    }

    @Test
    void closeClassLoaderClosesAndIsIdempotent() throws Exception {
        PluginLoader loader = new PluginLoader();
        loader.loadFromJar(writePluginJar("demo.jar"), descriptor("jar-demo"));
        URLClassLoader classLoader = loader.classLoaderOf("jar-demo");
        assertNotNull(classLoader);
        assertNotNull(classLoader.getResource(MARKER));

        loader.closeClassLoader("jar-demo");
        loader.closeClassLoader("jar-demo");
        loader.closeClassLoader("missing");

        assertNull(classLoader.getResource(MARKER), "ClassLoader 应已关闭");
        assertNull(loader.classLoaderOf("jar-demo"));
    }

    @Test
    void managerUninstallDestroysOnceAndDestroyFailureDoesNotBlock() {
        PluginManager manager = new PluginManager("plugins");
        Plugin plugin = mock(Plugin.class);
        manager.install(descriptor("demo"), plugin);

        manager.uninstall("demo");
        manager.uninstall("demo");

        verify(plugin, times(1)).destroy();
        assertNull(manager.getDescriptor("demo"));
        assertNull(manager.getPlugin("demo"));

        Plugin broken = mock(Plugin.class);
        doThrow(new IllegalStateException("destroy boom")).when(broken).destroy();
        manager.install(descriptor("broken"), broken);
        manager.uninstall("broken");
        verify(broken, times(1)).destroy();
        assertNull(manager.getDescriptor("broken"), "destroy 异常不应阻断卸载");
    }

    @Test
    void registryUninstallAndShutdownDestroyEachPluginOnce() throws Exception {
        PluginRegistry registry =
                new PluginRegistry(Files.createTempDirectory("shiyu-plugin").toString(), true);
        Plugin first = mock(Plugin.class);
        Plugin second = mock(Plugin.class);
        when(first.getId()).thenReturn("first");
        when(second.getId()).thenReturn("second");
        registry.install(descriptor("first"), first);
        registry.install(descriptor("second"), second);

        registry.uninstall("first");
        verify(first, times(1)).destroy();
        assertNull(registry.getDescriptor("first"));

        registry.shutdown();
        registry.shutdown();
        verify(first, times(1)).destroy();
        verify(second, times(1)).destroy();
        assertEquals(0, registry.listPlugins().size());
    }

    private Path writePluginJar(String fileName) throws Exception {
        Path jar = tempDir.resolve(fileName);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(
                    new JarEntry(
                            "META-INF/services/com.shiyu.ai.tooling.contract.plugin.spi.Plugin"));
            output.write((CountingPlugin.class.getName() + "\n").getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
            output.putNextEntry(new JarEntry(MARKER));
            output.write("marker".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return jar;
    }

    private static PluginDescriptor descriptor(String id) {
        return new PluginDescriptor(id, id, "1.0.0", "", "test", null, Map.of());
    }

    /** 经 ServiceLoader 从测试 JAR 加载的插件，静态计数供断言 destroy 调用。 */
    public static final class CountingPlugin implements Plugin {
        static final AtomicInteger DESTROYED = new AtomicInteger();

        public CountingPlugin() {}

        @Override
        public String getId() {
            return "jar-demo";
        }

        @Override
        public String getName() {
            return "Jar Demo";
        }

        @Override
        public String getVersion() {
            return "1.0.0";
        }

        @Override
        public void destroy() {
            DESTROYED.incrementAndGet();
        }
    }
}

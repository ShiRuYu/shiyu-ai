package com.shiyu.ai.tooling.implementation.plugin.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.tooling.implementation.plugin.security.TrustedPublisherRegistry;
import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.util.Map;

/**
 * 验证插件目录加载的签名校验：未签名、签名无效、发布者不受信、清单缺字段的 JAR
 * 都必须被拒绝且不安装；只有签名有效且发布者受信的 JAR 才能加载。
 */
class PluginLoaderVerificationTest {

    @Test
    void signedAndTrustedPluginLoadsFromDirectory() throws Exception {
        KeyPair pair = TestPluginJars.newKeyPair();
        Path dir = Files.createTempDirectory("signed-plugins");
        TestPluginJars.writeSignedJar(
                dir,
                "demo.jar",
                Map.of(
                        "id",
                        "demo",
                        "name",
                        "Demo",
                        "version",
                        "2.0.0",
                        "author",
                        "tester"),
                pair,
                DemoPlugin.class.getName());
        // 信任列表用指纹而非原始公钥，覆盖指纹匹配分支。
        PluginLoader loader =
                new PluginLoader(new TrustedPublisherRegistry(TestPluginJars.fingerprint(pair)));
        PluginManager manager = new PluginManager(dir.toString());

        loader.loadFromDirectory(dir, manager);

        assertEquals(1, manager.listPlugins().size());
        PluginDescriptor descriptor = manager.getDescriptor("demo");
        assertEquals("Demo", descriptor.getName());
        assertEquals("2.0.0", descriptor.getVersion());
        assertEquals("tester", descriptor.getAuthor());
        assertEquals(TestPluginJars.publicKeyBase64(pair), descriptor.getPublisherKey());
        manager.start("demo");
        assertEquals(PluginDescriptor.PluginState.ACTIVE, descriptor.getState());
    }

    @Test
    void unsignedJarIsRejectedFromDirectory() throws Exception {
        KeyPair pair = TestPluginJars.newKeyPair();
        Path dir = Files.createTempDirectory("unsigned-plugins");
        TestPluginJars.writeUnsignedJar(dir, "demo.jar", DemoPlugin.class.getName());
        PluginManager manager = new PluginManager(dir.toString());

        TestPluginJars.trustedLoader(pair).loadFromDirectory(dir, manager);

        assertEquals(0, manager.listPlugins().size());
        assertNull(manager.getDescriptor("demo"));
    }

    @Test
    void signedButUntrustedPublisherIsRejected() throws Exception {
        KeyPair pair = TestPluginJars.newKeyPair();
        Path dir = Files.createTempDirectory("untrusted-plugins");
        TestPluginJars.writeSignedJar(
                dir,
                "demo.jar",
                Map.of("id", "demo", "name", "Demo", "version", "1.0.0", "author", "tester"),
                pair,
                DemoPlugin.class.getName());
        PluginManager manager = new PluginManager(dir.toString());

        TestPluginJars.untrustedLoader().loadFromDirectory(dir, manager);

        assertEquals(0, manager.listPlugins().size());
    }

    @Test
    void tamperedManifestIsRejected() throws Exception {
        KeyPair pair = TestPluginJars.newKeyPair();
        Path dir = Files.createTempDirectory("tampered-plugins");
        // 签名是对 version=1.0.0 算的，JAR 里实际写的是 9.9.9：描述字段被调换后签名失效。
        TestPluginJars.writeTamperedJar(
                dir,
                "demo.jar",
                Map.of("id", "demo", "name", "Demo", "version", "9.9.9", "author", "tester"),
                Map.of("id", "demo", "name", "Demo", "version", "1.0.0", "author", "tester"),
                pair,
                DemoPlugin.class.getName());
        PluginManager manager = new PluginManager(dir.toString());

        TestPluginJars.trustedLoader(pair).loadFromDirectory(dir, manager);

        assertEquals(0, manager.listPlugins().size());
    }

    @Test
    void manifestWithoutIdIsRejected() throws Exception {
        KeyPair pair = TestPluginJars.newKeyPair();
        Path dir = Files.createTempDirectory("no-id-plugins");
        TestPluginJars.writeSignedJar(
                dir,
                "demo.jar",
                Map.of("name", "Demo", "version", "1.0.0", "author", "tester"),
                pair,
                DemoPlugin.class.getName());
        PluginManager manager = new PluginManager(dir.toString());

        TestPluginJars.trustedLoader(pair).loadFromDirectory(dir, manager);

        assertEquals(0, manager.listPlugins().size());
    }

    @Test
    void canonicalManifestIsOrderIndependent() {
        String first =
                PluginLoader.canonicalManifest(
                        Map.of("id", "demo", "version", "1.0.0", "author", "tester"));
        String second =
                PluginLoader.canonicalManifest(
                        Map.of("author", "tester", "version", "1.0.0", "id", "demo"));
        assertEquals(first, second);
        assertTrue(first.contains("id=demo"));
        assertTrue(first.contains("version=1.0.0"));
    }

    /** 目录加载测试用的插件实现：id 与签名清单中的 id 一致。 */
    public static final class DemoPlugin implements Plugin {
        public DemoPlugin() {}

        @Override
        public String getId() {
            return "demo";
        }

        @Override
        public String getName() {
            return "Demo";
        }

        @Override
        public String getVersion() {
            return "2.0.0";
        }
    }
}

package com.shiyu.ai.tooling.implementation.plugin.lifecycle;

import com.shiyu.ai.tooling.implementation.plugin.security.PluginSignatureVerifier;
import com.shiyu.ai.tooling.implementation.plugin.security.TrustedPublisherRegistry;
import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor.PluginState;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * 实现 插件 Loader 相关的业务处理、协作逻辑或基础设施能力。
 *
 * <p>目录加载是 fail-closed 的：JAR 必须携带签名清单（见 {@link #readDescriptorFromJar}），
 * 清单缺失、签名无效或发布者不在信任列表中时拒绝加载并记录原因。签名算法复用市场路径的
 * Ed25519 校验（{@link PluginSignatureVerifier}），不另造签名方案；信任列表由系统属性
 * {@code shiyu.plugin.trusted-publishers} 配置（公钥 Base64 或其 SHA-256 指纹，逗号分隔）。
 */
@Slf4j
public class PluginLoader {

    /** JAR 清单中承载签名清单的属性名前缀：各字段为 {@code Plugin-<Field>}。 */
    public static final String MANIFEST_ATTRIBUTE_PREFIX = "Plugin-";

    /** JAR 清单中承载签名的属性名：Ed25519 签名，Base64。 */
    public static final String SIGNATURE_ATTRIBUTE = "Plugin-Signature";

    /** JAR 清单中承载发布者公钥的属性名：Ed25519 公钥，Base64。 */
    public static final String PUBLISHER_KEY_ATTRIBUTE = "Plugin-Publisher-Key";

    /** 插件 ID → ClassLoader 映射，用于后续关闭 */
    private final Map<String, URLClassLoader> classLoaders = new ConcurrentHashMap<>();

    /** 受信任的插件发布者，未配置时不信任任何人。 */
    private final TrustedPublisherRegistry publishers;

    /**
     * 从系统属性读取信任列表创建加载器。
     */
    public PluginLoader() {
        this(new TrustedPublisherRegistry());
    }

    /**
     * 创建 插件 Loader 相关实例，并注入信任列表（便于测试）。
     *
     * @param publishers 受信任的插件发布者注册表。
     */
    PluginLoader(TrustedPublisherRegistry publishers) {
        this.publishers = publishers;
    }

    /**
     * 从 JAR 文件加载插件
     *
     * @param jarPath JAR 文件路径
     * @param descriptor 插件描述符
     * @return 插件实例
     */
    public Plugin loadFromJar(Path jarPath, PluginDescriptor descriptor) {
        URLClassLoader classLoader = null;
        try {
            File jarFile = jarPath.toFile();
            if (!jarFile.exists()) {
                throw new IllegalArgumentException("JAR 文件不存在: " + jarPath);
            }

            classLoader =
                    new URLClassLoader(
                            new URL[] {jarFile.toURI().toURL()}, getClass().getClassLoader());

            // 通过 ServiceLoader 加载 Plugin 实现
            ServiceLoader<Plugin> serviceLoader = ServiceLoader.load(Plugin.class, classLoader);
            for (Plugin plugin : serviceLoader) {
                if (plugin.getId().equals(descriptor.getId())) {
                    descriptor.setState(PluginState.RESOLVED);
                    classLoaders.put(descriptor.getId(), classLoader);
                    log.info("插件已从 JAR 加载: {} v{}", plugin.getName(), plugin.getVersion());
                    return plugin;
                }
            }

            // 如果 ServiceLoader 没找到，尝试反射加载 entryClass
            if (descriptor.getEntryClass() != null) {
                Class<?> clazz = classLoader.loadClass(descriptor.getEntryClass());
                Plugin plugin = (Plugin) clazz.getDeclaredConstructor().newInstance();
                descriptor.setState(PluginState.RESOLVED);
                classLoaders.put(descriptor.getId(), classLoader);
                log.info("插件已通过反射加载: {} v{}", plugin.getName(), plugin.getVersion());
                return plugin;
            }

            throw new IllegalStateException("JAR 中未找到 Plugin 实现: " + jarPath);
        } catch (Exception e) {
            closeClassLoader(descriptor.getId());
            log.error(
                    "插件加载失败: jarPathLength={}, errorType={}, errorMessageLength={}",
                    valueLength(jarPath),
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
            descriptor.setState(PluginState.FAILED);
            throw new RuntimeException("插件加载失败: " + jarPath, e);
        }
    }

    /** 从插件目录加载所有插件；未通过签名校验的 JAR 会被拒绝并记录原因。 */
    public void loadFromDirectory(Path dir, PluginManager manager) {
        File[] jars = dir.toFile().listFiles((d, name) -> name.endsWith(".jar"));
        if (jars == null) return;

        for (File jar : jars) {
            try {
                PluginDescriptor descriptor = readDescriptorFromJar(jar.toPath());
                if (descriptor != null) {
                    Plugin plugin = loadFromJar(jar.toPath(), descriptor);
                    manager.install(descriptor, plugin);
                }
            } catch (SecurityException e) {
                // 验签拒绝：原因是不含插件内容固定文案，直接记录，不静默跳过。
                log.warn(
                        "拒绝加载未通过校验的插件 JAR: nameLength={}, reason={}",
                        valueLength(jar.getName()),
                        e.getMessage());
            } catch (Exception e) {
                log.warn(
                        "跳过加载插件 JAR: nameLength={}, errorType={}, errorMessageLength={}",
                        valueLength(jar.getName()),
                        e.getClass().getSimpleName(),
                        valueLength(e.getMessage()));
            }
        }
    }

    /** 关闭指定插件的 ClassLoader */
    public void closeClassLoader(String pluginId) {
        URLClassLoader cl = classLoaders.remove(pluginId);
        if (cl != null) {
            try {
                cl.close();
                log.debug("插件 ClassLoader 已关闭: {}", pluginId);
            } catch (Exception e) {
                log.warn(
                        "关闭插件 ClassLoader 失败: pluginIdLength={}, errorType={},"
                                + " errorMessageLength={}",
                        valueLength(pluginId),
                        e.getClass().getSimpleName(),
                        valueLength(e.getMessage()));
            }
        }
    }

    /** 关闭所有 ClassLoader */
    public void closeAll() {
        for (String pluginId : classLoaders.keySet()) {
            closeClassLoader(pluginId);
        }
    }

    /**
     * 从 JAR 清单读取插件描述符并做签名校验。
     *
     * <p>清单格式（{@code META-INF/MANIFEST.MF} 主属性）：
     *
     * <ul>
     *   <li>{@code Plugin-Id}（必填）、{@code Plugin-Name}、{@code Plugin-Version}、
     *       {@code Plugin-Author}、{@code Plugin-Description}、{@code Plugin-Entry-Class}：
     *       描述字段；签名即对这些字段拼出的规范文本（见 {@link #canonicalManifest}）的
     *       Ed25519 签名，描述字段与签名绑定，事后无法调换。
     *   <li>{@code Plugin-Signature}：Ed25519 签名，Base64。
     *   <li>{@code Plugin-Publisher-Key}：发布者 Ed25519 公钥，Base64。
     * </ul>
     *
     * <p>签名或发布者缺失、签名无效或发布者不在信任列表中时抛 {@link SecurityException} 拒绝加载。
     * 直接调用 {@link #loadFromJar(Path, PluginDescriptor)} 时描述符由调用方显式提供，
     * 视为调用方已为其背书，不在此重复校验。
     */
    private PluginDescriptor readDescriptorFromJar(Path jarPath) {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Manifest manifest = jar.getManifest();
            if (manifest == null) {
                throw new SecurityException("插件 JAR 缺少签名清单：未找到 MANIFEST.MF");
            }
            Attributes attributes = manifest.getMainAttributes();
            String signature = attributes.getValue(SIGNATURE_ATTRIBUTE);
            String publisherKey = attributes.getValue(PUBLISHER_KEY_ATTRIBUTE);
            if (signature == null
                    || signature.isBlank()
                    || publisherKey == null
                    || publisherKey.isBlank()) {
                throw new SecurityException(
                        "插件 JAR 缺少签名清单：需要 Plugin-Signature/Plugin-Publisher-Key");
            }
            Map<String, String> fields = readManifestFields(attributes);
            String canonicalManifest = canonicalManifest(fields);
            if (canonicalManifest.isBlank()) {
                throw new SecurityException("插件 JAR 缺少签名清单：未找到描述字段");
            }
            if (!PluginSignatureVerifier.verify(canonicalManifest, signature, publisherKey)) {
                throw new SecurityException("插件签名校验失败");
            }
            if (!publishers.isTrusted(publisherKey)) {
                throw new SecurityException("插件发布者不在信任列表中");
            }
            String id = fields.get("id");
            if (id == null || id.isBlank()) {
                throw new SecurityException("插件清单缺少 id");
            }
            return new PluginDescriptor(
                    id,
                    fields.getOrDefault("name", id),
                    fields.getOrDefault("version", "1.0.0"),
                    fields.getOrDefault("description", "Signed plugin: " + id),
                    fields.getOrDefault("author", "unknown"),
                    fields.get("entry-class"),
                    Map.of(),
                    publisherKey);
        } catch (SecurityException e) {
            throw e;
        } catch (IOException e) {
            throw new IllegalStateException("无法读取插件 JAR 清单: " + jarPath, e);
        }
    }

    /** 从清单主属性读取描述字段：属性名 {@code Plugin-<Field>} 去前缀、转小写。 */
    private static Map<String, String> readManifestFields(Attributes attributes) {
        Map<String, String> fields = new HashMap<>();
        for (Map.Entry<Object, Object> entry : attributes.entrySet()) {
            String name = String.valueOf(entry.getKey());
            if (!name.startsWith(MANIFEST_ATTRIBUTE_PREFIX)) continue;
            String key = name.substring(MANIFEST_ATTRIBUTE_PREFIX.length()).toLowerCase();
            if (key.equals("signature") || key.equals("publisher-key")) continue;
            String value = String.valueOf(entry.getValue());
            if (!key.isBlank() && !value.isBlank()) {
                fields.put(key, value.trim());
            }
        }
        return fields;
    }

    /**
     * 构建规范清单文本：键按字母序排列，每行 {@code key=value}。打包方与加载方用同一格式，
     * 签名即对此文本的签名。
     */
    public static String canonicalManifest(Map<String, String> fields) {
        StringBuilder manifest = new StringBuilder();
        fields.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(
                        entry -> {
                            if (entry.getKey() == null || entry.getValue() == null) return;
                            String key = entry.getKey().trim();
                            String value = entry.getValue().trim();
                            if (key.isEmpty() || value.contains("\n") || value.contains("\r")) {
                                return;
                            }
                            manifest.append(key).append('=').append(value).append('\n');
                        });
        return manifest.toString();
    }

    private int valueLength(Object value) {
        return value == null ? 0 : value.toString().length();
    }
}

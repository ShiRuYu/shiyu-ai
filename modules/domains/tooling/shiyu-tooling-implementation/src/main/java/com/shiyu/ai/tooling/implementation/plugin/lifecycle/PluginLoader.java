package com.shiyu.ai.tooling.implementation.plugin.lifecycle;

import com.shiyu.ai.tooling.implementation.plugin.sandbox.PluginSandbox;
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

    /** 插件 ID → 已加载实例映射；同 ID 重载覆盖时用于销毁被替换的旧实例。 */
    private final Map<String, Plugin> loadedPlugins = new ConcurrentHashMap<>();

    /** 重载销毁旧实例时的超时与异常隔离，与 PluginManager 的生命周期调用一致。 */
    private final PluginSandbox sandbox = new PluginSandbox();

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
                    log.info("插件已从 JAR 加载: {} v{}", plugin.getName(), plugin.getVersion());
                    return registerLoaded(descriptor, plugin, classLoader);
                }
            }

            // 如果 ServiceLoader 没找到，尝试反射加载 entryClass
            if (descriptor.getEntryClass() != null) {
                Class<?> clazz = classLoader.loadClass(descriptor.getEntryClass());
                Plugin plugin = (Plugin) clazz.getDeclaredConstructor().newInstance();
                log.info("插件已通过反射加载: {} v{}", plugin.getName(), plugin.getVersion());
                return registerLoaded(descriptor, plugin, classLoader);
            }

            throw new IllegalStateException("JAR 中未找到 Plugin 实现: " + jarPath);
        } catch (Exception e) {
            // 只关闭本次新建的加载器。同 ID 旧插件的加载器仍在注册表中，
            // 本次加载失败不影响旧插件继续运行，也不误关其加载器。
            String pluginId = descriptor == null ? null : descriptor.getId();
            if (classLoader != null) {
                if (pluginId != null && classLoaders.remove(pluginId, classLoader)) {
                    loadedPlugins.remove(pluginId);
                }
                closeQuietly(pluginId, classLoader);
            }
            log.error(
                    "插件加载失败: jarPathLength={}, errorType={}, errorMessageLength={}",
                    valueLength(jarPath),
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
            if (descriptor != null) {
                descriptor.setState(PluginState.FAILED);
            }
            throw new RuntimeException("插件加载失败: " + jarPath, e);
        }
    }

    /**
     * 登记一次成功加载。同 ID 已有旧实例时（重载），新实例先登记，再销毁旧实例并关闭旧
     * ClassLoader，避免旧加载器的文件句柄与元空间泄漏；新加载失败时走不到这里，旧插件原样保留。
     */
    private Plugin registerLoaded(
            PluginDescriptor descriptor, Plugin plugin, URLClassLoader classLoader) {
        descriptor.setState(PluginState.RESOLVED);
        Plugin previousPlugin = loadedPlugins.put(descriptor.getId(), plugin);
        URLClassLoader previousLoader = classLoaders.put(descriptor.getId(), classLoader);
        if (previousPlugin != null && previousPlugin != plugin) {
            destroyQuietly(descriptor.getId(), previousPlugin);
        }
        if (previousLoader != null && previousLoader != classLoader) {
            closeQuietly(descriptor.getId(), previousLoader);
        }
        return plugin;
    }

    /** 从插件目录加载所有插件；未通过签名校验的 JAR 会被拒绝并记录原因。 */
    public void loadFromDirectory(Path dir, PluginManager manager) {
        File[] jars = dir.toFile().listFiles((d, name) -> name.endsWith(".jar"));
        if (jars == null) return;

        for (File jar : jars) {
            try {
                PluginDescriptor descriptor = readDescriptorFromJar(jar.toPath());
                if (descriptor != null) {
                    if (manager.getDescriptor(descriptor.getId()) != null) {
                        // 已安装的插件不重复加载：避免重扫时销毁运行中的旧实例，
                        // 更新插件应先卸载再重新扫描。
                        log.warn(
                                "插件已安装，跳过重复加载: pluginIdLength={}",
                                valueLength(descriptor.getId()));
                        continue;
                    }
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

    /**
     * 关闭指定插件的 ClassLoader 并忘记其加载记录。幂等：重复调用或插件不存在时无操作。
     *
     * <p>实例的 {@code destroy()} 由 {@code PluginManager.uninstall} 负责（与 stop 同属生命周期），
     * 此处只释放加载器资源，避免同一实例被销毁两次。
     */
    public void closeClassLoader(String pluginId) {
        loadedPlugins.remove(pluginId);
        URLClassLoader cl = classLoaders.remove(pluginId);
        if (cl != null) {
            closeQuietly(pluginId, cl);
        }
    }

    /** 关闭所有 ClassLoader（关机时兜底清理未安装插件的加载器）。 */
    public void closeAll() {
        for (String pluginId : classLoaders.keySet()) {
            closeClassLoader(pluginId);
        }
    }

    /** 当前登记的 ClassLoader，供测试断言关闭状态；未登记时返回 null。 */
    URLClassLoader classLoaderOf(String pluginId) {
        return classLoaders.get(pluginId);
    }

    /** 关闭加载器，失败只记录不抛出；URLClassLoader.close 本身幂等。 */
    private void closeQuietly(String pluginId, URLClassLoader classLoader) {
        try {
            classLoader.close();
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

    /** 销毁被重载替换的旧实例，异常或超时只记录，不阻断新插件登记。 */
    private void destroyQuietly(String pluginId, Plugin plugin) {
        try {
            sandbox.executeInSandbox(
                    pluginId,
                    () -> {
                        plugin.destroy();
                        return null;
                    });
        } catch (Exception e) {
            log.warn(
                    "插件销毁失败（不阻断重载）: pluginIdLength={}, errorType={},"
                            + " errorMessageLength={}",
                    valueLength(pluginId),
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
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

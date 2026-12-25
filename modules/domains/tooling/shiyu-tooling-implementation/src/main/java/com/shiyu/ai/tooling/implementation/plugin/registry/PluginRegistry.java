package com.shiyu.ai.tooling.implementation.plugin.registry;

import com.shiyu.ai.tooling.implementation.plugin.lifecycle.PluginLoader;
import com.shiyu.ai.tooling.implementation.plugin.lifecycle.PluginManager;
import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;
import java.util.List;

/**
 * 插件子系统对外门面：组合 PluginLoader（目录扫描与类加载）与 PluginManager
 * （生命周期），并以 in-process 开关作安全门——未启用时扫描跳过，安装、启停、
 * 卸载与取实例抛 {@link SecurityException}，仅描述符查询可用。
 */
@Slf4j
public class PluginRegistry {

    /**
     * 插件生命周期管理器，负责安装/启停/卸载的内部执行。
     */
    private final PluginManager pluginManager;
    /**
     * 插件加载器，从目录/jar 读清单并建类加载器。
     */
    private final PluginLoader pluginLoader;
    /**
     * 插件根目录，子目录/jar 按插件组织。
     */
    private final String pluginsDir;
    /**
     * 是否允许同进程加载与运行插件；关闭时安装/启动一律拒绝。
     */
    private final boolean inProcessEnabled;

    /**
     * 构造注册表；in-process 开关读系统属性 shiyu.plugins.in-process（默认 false，
     * 即默认不加载同进程插件）。
     *
     * @param pluginsDir 插件目录路径
     */
    public PluginRegistry(String pluginsDir) {
        this(
                pluginsDir,
                Boolean.parseBoolean(System.getProperty("shiyu.plugins.in-process", "false")));
    }

    /**
     * 显式指定 in-process 开关构造注册表；只建管理器与加载器，不扫描目录，
     * 扫描发生在 {@link #init()}。
     *
     * @param pluginsDir 插件目录路径
     * @param inProcessEnabled 是否允许同进程加载与运行插件
     */
    public PluginRegistry(String pluginsDir, boolean inProcessEnabled) {
        this.pluginsDir = pluginsDir;
        this.inProcessEnabled = inProcessEnabled;
        this.pluginManager = new PluginManager(pluginsDir);
        this.pluginLoader = new PluginLoader();
    }

    /**
     * Bean 初始化后扫描插件目录并自动启动发现的插件；in-process 未启用时跳过扫描。
     */
    @PostConstruct
    public void init() {
        log.info(
                "插件注册表初始化, pluginDirectoryConfigured={}",
                pluginsDir != null && !pluginsDir.isBlank());
        scanAndLoadPlugins();
    }

    /** 扫描并加载插件目录 */
    public void scanAndLoadPlugins() {
        if (!inProcessEnabled) {
            log.info("插件目录扫描已跳过：in-process 插件未启用（shiyu.plugins.in-process=false）");
            return;
        }
        Path dir = Path.of(pluginsDir);
        if (!dir.toFile().exists()) {
            boolean created = dir.toFile().mkdirs();
            log.info("插件目录不存在，已创建: created={}", created);
            return;
        }
        pluginLoader.loadFromDirectory(dir, pluginManager);
        log.info("插件扫描完成，已发现 {} 个插件", pluginManager.listPlugins().size());

        for (PluginDescriptor desc : pluginManager.listPlugins()) {
            try {
                pluginManager.start(desc.getId());
            } catch (Exception e) {
                log.warn("插件自动启动失败: pluginId={}", desc.getId(), e);
            }
        }
    }

    /**
     * Bean 销毁时卸载全部插件、关闭残留 ClassLoader 与沙箱线程池；
     * in-process 未启用时只关线程池。重复调用不重复销毁，关闭后不可再用。
     */
    @PreDestroy
    public void shutdown() {
        try {
            if (!inProcessEnabled) return;
            log.info("停止所有插件...");
            // 与 uninstall 共用同一关闭逻辑（stop → destroy → 关闭 ClassLoader），
            // 再兜底关闭未安装插件遗留的加载器；重复 shutdown 时注册表已空，无重复销毁/关闭。
            for (PluginDescriptor desc : pluginManager.listPlugins()) {
                uninstall(desc.getId());
            }
            pluginLoader.closeAll();
        } finally {
            // 沙箱池与 in-process 开关无关（内置插件也经它执行），一律关闭。
            pluginManager.close();
            pluginLoader.close();
        }
    }

    /**
     * 安装已加载的插件实例（不启动）。in-process 未启用抛 {@link SecurityException}，
     * id 与已安装插件重复时由管理器抛 IllegalStateException。
     *
     * @param descriptor 插件描述符
     * @param plugin 插件实例
     */
    public void install(PluginDescriptor descriptor, Plugin plugin) {
        if (!inProcessEnabled)
            throw new SecurityException("in-process plugins are disabled");
        pluginManager.install(descriptor, plugin);
    }

    /** 安装随应用分发的内置插件（已在 classpath 内受信代码，不受 in-process 开关限制）并启动。 */
    public void installBuiltin(PluginDescriptor descriptor, Plugin plugin) {
        if (pluginManager.getDescriptor(descriptor.getId()) == null) {
            pluginManager.install(descriptor, plugin);
        }
        pluginManager.start(descriptor.getId());
    }

    /**
     * 启动插件（init 后 start，成功后状态 ACTIVE）。in-process 未启用抛
     * {@link SecurityException}；启动失败状态置 FAILED 并抛 RuntimeException。
     *
     * @param pluginId 要启动的插件 id
     */
    public void start(String pluginId) {
        requireInProcess();
        pluginManager.start(pluginId);
    }

    /**
     * 停止插件（成功后状态 STOPPED）；未安装时静默无操作，in-process 未启用抛
     * {@link SecurityException}。
     *
     * @param pluginId 要停止的插件 id
     */
    public void stop(String pluginId) {
        requireInProcess();
        pluginManager.stop(pluginId);
    }

    /**
     * 卸载插件：停止并销毁实例、移除注册信息，再关闭其 ClassLoader 释放 JAR 文件句柄与元空间。
     *
     * @param pluginId 要卸载的插件 id，未安装时静默无操作
     */
    public void uninstall(String pluginId) {
        requireInProcess();
        pluginManager.uninstall(pluginId);
        pluginLoader.closeClassLoader(pluginId);
    }

    /**
     * 按 id 查插件描述符；in-process 未启用时也可查。
     *
     * @param pluginId 插件 id
     * @return 描述符，未安装时为 null
     */
    public PluginDescriptor getDescriptor(String pluginId) {
        return pluginManager.getDescriptor(pluginId);
    }

    /**
     * 按 id 取插件实例；in-process 未启用抛 {@link SecurityException}。
     *
     * @param pluginId 插件 id
     * @return 插件实例，未安装时为 null
     */
    public Plugin getPlugin(String pluginId) {
        requireInProcess();
        return pluginManager.getPlugin(pluginId);
    }

    /**
     * 列出全部已安装插件的描述符；in-process 未启用时也可查。
     *
     * @return 描述符列表快照，无插件时为空列表
     */
    public List<PluginDescriptor> listPlugins() {
        return pluginManager.listPlugins();
    }

    private void requireInProcess() {
        if (!inProcessEnabled)
            throw new SecurityException("in-process plugins are disabled");
    }

}

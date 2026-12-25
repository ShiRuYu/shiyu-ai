package com.shiyu.ai.tooling.implementation.plugin.lifecycle;

import com.shiyu.ai.tooling.implementation.plugin.sandbox.PluginSandbox;
import com.shiyu.ai.tooling.contract.plugin.spi.Plugin;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginContext;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor;
import com.shiyu.ai.tooling.contract.plugin.spi.PluginDescriptor.PluginState;

import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理 插件 相关的运行时状态、注册信息或临时数据。
 *
 * <p>插件生命周期调用（init/start/stop/destroy）经 {@link PluginSandbox} 执行：超时未返回会
 * 中断并失败，插件异常不会直接拖垮调用线程。沙箱不做代码级隔离：同进程插件必须
 * 事先通过签名校验（见 {@code PluginLoader}）且显式启用 in-process 模式才会被加载。
 */
@Slf4j
public class PluginManager implements AutoCloseable {

    private final Map<String, PluginDescriptor> descriptors = new ConcurrentHashMap<>();
    private final Map<String, Plugin> instances = new ConcurrentHashMap<>();
    /**
     * 插件根目录，子目录/jar 按插件组织。
     */
    private final String pluginsDir;
    /** 插件生命周期调用的超时与异常隔离。 */
    private final PluginSandbox sandbox;

    /**
     * 以默认沙箱构造管理器。
     *
     * @param pluginsDir 插件根目录；启动时拼 pluginsDir/pluginId 作为插件上下文目录
     */
    public PluginManager(String pluginsDir) {
        this(pluginsDir, new PluginSandbox());
    }

    /**
     * 以指定沙箱构造管理器；sandbox 为 null 时新建默认沙箱。
     *
     * @param pluginsDir 插件根目录；启动时拼 pluginsDir/pluginId 作为插件上下文目录
     * @param sandbox 插件生命周期调用的超时与异常隔离；所有权移交本管理器，
     *     {@link #close()} 时一并关闭，调用方不要再单独使用或关闭
     */
    public PluginManager(String pluginsDir, PluginSandbox sandbox) {
        this.pluginsDir = pluginsDir;
        this.sandbox = sandbox == null ? new PluginSandbox() : sandbox;
    }

    /** 安装插件 */
    public void install(PluginDescriptor descriptor, Plugin plugin) {
        if (descriptors.containsKey(descriptor.getId())) {
            throw new IllegalStateException("插件已存在: " + descriptor.getId());
        }
        descriptors.put(descriptor.getId(), descriptor);
        instances.put(descriptor.getId(), plugin);
        descriptor.setState(PluginState.INSTALLED);
        log.info("插件已安装: {} v{}", descriptor.getName(), descriptor.getVersion());
    }

    /** 启动插件 */
    public void start(String pluginId) {
        if (pluginId == null || pluginId.isBlank()) {
            throw new IllegalArgumentException("插件 ID 不能为空");
        }
        PluginDescriptor desc = descriptors.get(pluginId);
        Plugin plugin = instances.get(pluginId);
        if (desc == null || plugin == null) {
            throw new IllegalArgumentException("插件不存在: " + pluginId);
        }

        try {
            desc.setState(PluginState.STARTING);
            PluginContext context =
                    new PluginContext(pluginId, pluginsDir + "/" + pluginId, desc.getConfig());
            sandbox.executeInSandbox(
                    pluginId,
                    () -> {
                        plugin.init(context);
                        plugin.start();
                        return null;
                    });
            desc.setState(PluginState.ACTIVE);
            log.info("插件已启动: {} v{}", desc.getName(), desc.getVersion());
        } catch (Exception e) {
            desc.setState(PluginState.FAILED);
            log.error("插件启动失败: pluginId={}", pluginId, e);
            throw new RuntimeException("插件启动失败: " + pluginId, e);
        }
    }

    /**
     * 停止插件：成功后状态 STOPPED；插件 stop 抛错或超时时状态置 FAILED 并向上抛
     * （与 {@link #start} 失败语义一致，调用方不再误以为已停止）；未安装时静默无操作。
     *
     * @param pluginId 要停止的插件 id
     */
    public void stop(String pluginId) {
        PluginDescriptor desc = descriptors.get(pluginId);
        Plugin plugin = instances.get(pluginId);
        if (desc == null || plugin == null) return;

        try {
            desc.setState(PluginState.STOPPING);
            sandbox.executeInSandbox(
                    pluginId,
                    () -> {
                        plugin.stop();
                        return null;
                    });
            desc.setState(PluginState.STOPPED);
            log.info("插件已停止: {}", pluginId);
        } catch (Exception e) {
            desc.setState(PluginState.FAILED);
            log.error("插件停止失败: pluginId={}", pluginId, e);
            throw new RuntimeException("插件停止失败: " + pluginId, e);
        }
    }

    /**
     * 卸载插件：先停止，再销毁实例，最后移除注册信息。destroy 异常或超时只记录日志，
     * 不阻断卸载；重复卸载时实例已移除，不会重复销毁。ClassLoader 的关闭由
     * {@code PluginRegistry.uninstall} 在此之后调用 {@code PluginLoader} 完成。
     */
    public void uninstall(String pluginId) {
        Plugin plugin = instances.get(pluginId);
        try {
            stop(pluginId);
        } catch (RuntimeException stopFailure) {
            // 停止失败已置 FAILED 并记日志；卸载仍继续销毁与移除，避免坏插件无法卸载。
            log.warn("插件停止失败，继续卸载: pluginId={}", pluginId, stopFailure);
        }
        if (plugin != null) {
            destroyQuietly(pluginId, plugin);
        }
        descriptors.remove(pluginId);
        instances.remove(pluginId);
        log.info("插件已卸载: {}", pluginId);
    }

    /** 销毁插件实例，异常或超时只记录不抛出。 */
    private void destroyQuietly(String pluginId, Plugin plugin) {
        try {
            sandbox.executeInSandbox(
                    pluginId,
                    () -> {
                        plugin.destroy();
                        return null;
                    });
        } catch (Exception e) {
            log.warn("插件销毁失败（不阻断卸载）: pluginId={}", pluginId, e);
        }
    }

    /** 获取插件描述 */
    public PluginDescriptor getDescriptor(String pluginId) {
        return descriptors.get(pluginId);
    }

    /** 获取插件实例 */
    public Plugin getPlugin(String pluginId) {
        return instances.get(pluginId);
    }

    /** 列出所有已安装插件 */
    public List<PluginDescriptor> listPlugins() {
        return new ArrayList<>(descriptors.values());
    }

    /** 列出指定状态的插件 */
    public List<PluginDescriptor> listPluginsByState(PluginState state) {
        return descriptors.values().stream().filter(d -> d.getState() == state).toList();
    }

    /** 关闭沙箱线程池；幂等，关闭后不可再启停插件。 */
    @Override
    public void close() {
        sandbox.close();
    }
}

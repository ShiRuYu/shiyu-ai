package com.shiyu.ai.tooling.contract.plugin.spi;

import java.util.Map;

/**
 * 插件启动时宿主注入的运行上下文：插件 id、其专属目录与描述符中的配置，
 * 经 {@link Plugin#init(PluginContext)} 传入。
 */
public class PluginContext {

    /**
     * 插件唯一标识，与插件清单 id 一致。
     */
    private final String pluginId;
    /**
     * 插件安装目录的路径字符串。
     */
    private final String pluginDir;
    /**
     * 插件配置键值，来自清单/安装参数，插件自行解释。
     */
    private final Map<String, Object> config;

    /**
     * 构造上下文；不做校验与拷贝，config 引用直接持有。
     *
     * @param pluginId 插件唯一标识
     * @param pluginDir 插件专属目录路径
     * @param config 描述符中声明的插件配置
     */
    public PluginContext(String pluginId, String pluginDir, Map<String, Object> config) {
        this.pluginId = pluginId;
        this.pluginDir = pluginDir;
        this.config = config;
    }

    /**
     * 插件唯一标识。
     *
     * @return 插件 id
     */
    public String getPluginId() {
        return pluginId;
    }

    /**
     * 插件专属目录路径。
     *
     * @return 插件目录
     */
    public String getPluginDir() {
        return pluginDir;
    }

    /**
     * 描述符中声明的插件配置（构造时传入的引用，未做拷贝）。
     *
     * @return 插件配置
     */
    public Map<String, Object> getConfig() {
        return config;
    }
}

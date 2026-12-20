package com.shiyu.ai.tooling.contract.plugin.spi;

import java.util.Map;

/**
 * 插件清单的运行时描述：id、名称、版本、描述、作者、入口类与配置来自清单，
 * publisherKey 为签名校验通过的发布者公钥。loadedAt 为构造时刻，state 初始为
 * INSTALLED 且只能按 {@link PluginState} 的迁移表变更。
 */
public class PluginDescriptor {

    /**
     * 插件唯一标识，取自插件清单。
     */
    private final String id;
    /**
     * 插件名称，取自插件清单。
     */
    private final String name;
    /**
     * 插件版本号，取自插件清单。
     */
    private final String version;
    /**
     * 插件描述，取自插件清单，可空。
     */
    private final String description;
    /**
     * 插件作者，取自插件清单，可空。
     */
    private final String author;
    /**
     * 插件入口类全限定名，加载时反射实例化。
     */
    private final String entryClass;
    /**
     * 插件配置键值，来自清单/安装参数，插件自行解释。
     */
    private final Map<String, Object> config;
    /**
     * 已验证的发布者公钥（Base64），仅目录加载经签名校验后设置；为空表示未验证来源。
     */
    private final String publisherKey;
    /**
     * 描述符构造（插件加载）时刻，epoch 毫秒。
     */
    private final long loadedAt;
    /**
     * 插件当前生命周期状态，启停迁移经守卫校验。
     */
    private volatile PluginState state;

    /**
     * 插件生命周期状态。合法迁移由 {@link #canTransitionTo(PluginState)} 定义，
     * {@link PluginDescriptor#setState(PluginState)} 对非法迁移抛错，避免展示状态与
     * 真实生命周期脱节（例如未启动直接 ACTIVE、未停止直接 STOPPED）。
     */
    public enum PluginState {
        INSTALLED,
        RESOLVED,
        STARTING,
        ACTIVE,
        STOPPING,
        STOPPED,
        FAILED;

        /**
         * 判断从当前状态迁移到目标状态是否合法。迁移表按现有生命周期调用点反推：
         * 加载成功 INSTALLED→RESOLVED、安装 RESOLVED→INSTALLED、启动
         * （任意非终态）→STARTING→ACTIVE/FAILED、停止（任意状态）→STOPPING→STOPPED、
         * 加载或启动失败 →FAILED、失败后可重新加载/安装/启动。ACTIVE 只能经 STARTING
         * 到达，STOPPED 只能经 STOPPING 到达。
         *
         * @param target 目标状态
         * @return 合法迁移返回 true，目标为 null 或非法迁移返回 false
         */
        public boolean canTransitionTo(PluginState target) {
            if (target == null) {
                return false;
            }
            return switch (this) {
                case INSTALLED, RESOLVED, STOPPED, FAILED ->
                        target == INSTALLED
                                || target == RESOLVED
                                || target == STARTING
                                || target == STOPPING
                                || target == FAILED;
                case STARTING -> target == STARTING || target == ACTIVE
                        || target == STOPPING || target == FAILED;
                case ACTIVE -> target == STARTING || target == STOPPING || target == FAILED;
                case STOPPING -> target == STOPPING || target == STOPPED
                        || target == STARTING || target == FAILED;
            };
        }
    }

    /**
     * 以清单字段构造未验证来源的描述符（publisherKey 为 null）；loadedAt 取当前时间，
     * 初始状态为 INSTALLED。
     *
     * @param id 插件唯一标识，注册表以此为键
     * @param name 插件展示名称
     * @param version 插件版本号
     * @param description 插件描述
     * @param author 插件作者
     * @param entryClass 清单 entry-class 指定的入口类全限定名
     * @param config 插件配置，启动时经 PluginContext 传给插件
     */
    public PluginDescriptor(
            String id,
            String name,
            String version,
            String description,
            String author,
            String entryClass,
            Map<String, Object> config) {
        this(id, name, version, description, author, entryClass, config, null);
    }

    /**
     * 以清单字段与已验证的发布者公钥构造描述符；loadedAt 取当前时间，
     * 初始状态为 INSTALLED。
     *
     * @param id 插件唯一标识，注册表以此为键
     * @param name 插件展示名称
     * @param version 插件版本号
     * @param description 插件描述
     * @param author 插件作者
     * @param entryClass 清单 entry-class 指定的入口类全限定名
     * @param config 插件配置，启动时经 PluginContext 传给插件
     * @param publisherKey 已验证的发布者公钥（Base64），为空表示未验证来源
     */
    public PluginDescriptor(
            String id,
            String name,
            String version,
            String description,
            String author,
            String entryClass,
            Map<String, Object> config,
            String publisherKey) {
        this.id = id;
        this.name = name;
        this.version = version;
        this.description = description;
        this.author = author;
        this.entryClass = entryClass;
        this.config = config;
        this.publisherKey = publisherKey;
        this.loadedAt = System.currentTimeMillis();
        this.state = PluginState.INSTALLED;
    }

    // Getters
    /**
     * 插件唯一标识。
     *
     * @return 插件 id
     */
    public String getId() {
        return id;
    }

    /**
     * 插件展示名称。
     *
     * @return 插件名称
     */
    public String getName() {
        return name;
    }

    /**
     * 插件版本号。
     *
     * @return 版本号
     */
    public String getVersion() {
        return version;
    }

    /**
     * 插件描述。
     *
     * @return 描述文本
     */
    public String getDescription() {
        return description;
    }

    /**
     * 插件作者。
     *
     * @return 作者
     */
    public String getAuthor() {
        return author;
    }

    /**
     * 清单 entry-class 指定的入口类全限定名。
     *
     * @return 入口类名
     */
    public String getEntryClass() {
        return entryClass;
    }

    /**
     * 插件配置，启动时经 PluginContext 传给插件。
     *
     * @return 配置映射
     */
    public Map<String, Object> getConfig() {
        return config;
    }

    /**
     * 描述符构造时刻。
     *
     * @return epoch 毫秒时间戳
     */
    public long getLoadedAt() {
        return loadedAt;
    }

    /**
     * 查询已验证的发布者公钥（Base64）。
     *
     * @return 发布者公钥；为空表示该描述符未经过签名校验。
     */
    public String getPublisherKey() {
        return publisherKey;
    }

    /**
     * 当前生命周期状态。
     *
     * @return 插件状态
     */
    public PluginState getState() {
        return state;
    }

    /**
     * 迁移插件状态。非法迁移抛 {@link IllegalStateException} 且不改变当前状态；
     * 同步执行保证并发迁移的检查与写入原子。
     *
     * @param state 目标状态
     * @throws IllegalStateException 目标状态为 null 或迁移不合法时
     */
    public synchronized void setState(PluginState state) {
        if (!this.state.canTransitionTo(state)) {
            throw new IllegalStateException(
                    "非法插件状态转换: " + this.state + " → " + state + " (plugin=" + id + ")");
        }
        this.state = state;
    }
}

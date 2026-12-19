package com.shiyu.ai.tooling.contract.plugin.spi;

import java.util.Map;

/**
 * 实现 插件 Descriptor 相关的业务处理、协作逻辑或基础设施能力。
 */
public class PluginDescriptor {

    /**
     * 标识，表示当前对象中的对应属性。
     */
    private final String id;
    /**
     * 名称，表示当前对象中的对应属性。
     */
    private final String name;
    /**
     * 版本，表示当前对象中的对应属性。
     */
    private final String version;
    /**
     * 描述，表示当前对象中的对应属性。
     */
    private final String description;
    /**
     * author 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final String author;
    /**
     * entryClass 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final String entryClass;
    /**
     * 配置，表示当前对象中的对应属性。
     */
    private final Map<String, Object> config;
    /**
     * 已验证的发布者公钥（Base64），仅目录加载经签名校验后设置；为空表示未验证来源。
     */
    private final String publisherKey;
    /**
     * loadedAt 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final long loadedAt;
    /**
     * 状态，表示当前对象中的对应属性。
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
     * 执行 插件 Descriptor 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param id 用于定位目标业务对象的标识。
     * @param name 用于定位或筛选目标业务对象的业务值。
     * @param version 用于完成本次业务处理的 version 参数。
     * @param description 用于完成本次业务处理的 description 参数。
     * @param author 用于完成本次业务处理的 author 参数。
     * @param entryClass 用于完成本次业务处理的 entryClass 参数。
     * @param config 用于完成本次业务处理的 config 参数。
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
     * 执行 插件 Descriptor 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param id 用于定位目标业务对象的标识。
     * @param name 用于定位或筛选目标业务对象的业务值。
     * @param version 用于完成本次业务处理的 version 参数。
     * @param description 用于完成本次业务处理的 description 参数。
     * @param author 用于完成本次业务处理的 author 参数。
     * @param entryClass 用于完成本次业务处理的 entryClass 参数。
     * @param config 用于完成本次业务处理的 config 参数。
     * @param publisherKey 已验证的发布者公钥（Base64），为空表示未验证来源。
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
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
     */
    public String getId() {
        return id;
    }

    /**
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
     */
    public String getName() {
        return name;
    }

    /**
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
     */
    public String getVersion() {
        return version;
    }

    /**
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
     */
    public String getDescription() {
        return description;
    }

    /**
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
     */
    public String getAuthor() {
        return author;
    }

    /**
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
     */
    public String getEntryClass() {
        return entryClass;
    }

    /**
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
     */
    public Map<String, Object> getConfig() {
        return config;
    }

    /**
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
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
     * 查询 插件 Descriptor 相关业务数据，并返回处理结果。
     *
     * @return 返回 插件 Descriptor 相关操作生成的结果数据。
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

package com.shiyu.ai.tooling.contract.plugin.spi;

/**
 * 同进程插件的 SPI 契约：插件声明 id、名称与版本，并可覆写 init/start/stop/destroy
 * 生命周期回调（默认空实现），回调时机由宿主驱动，init 时收到 {@link PluginContext}。
 */
public interface Plugin {

    /** 插件唯一标识 */
    String getId();

    /** 插件名称 */
    String getName();

    /** 插件版本 */
    String getVersion();

    /** 插件初始化 */
    default void init(PluginContext context) {}

    /** 插件启动 */
    default void start() {}

    /** 插件停止 */
    default void stop() {}

    /** 插件销毁 */
    default void destroy() {}
}

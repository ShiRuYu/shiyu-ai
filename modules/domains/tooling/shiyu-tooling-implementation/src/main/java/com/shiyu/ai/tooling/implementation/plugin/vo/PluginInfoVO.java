package com.shiyu.ai.tooling.implementation.plugin.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 插件列表接口的返回视图：由 PluginDescriptor 投影 id、名称、版本与描述，
 * state 为生命周期状态枚举名，loadedAt 为加载时刻 epoch 毫秒的字符串形式。
 */
@Data
public class PluginInfoVO implements Serializable {
    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 插件唯一标识。
     */
    private String id;
    /**
     * 插件名称。
     */
    private String name;
    /**
     * 插件版本号，取自插件清单。
     */
    private String version;
    /**
     * 插件描述，取自插件清单，可空。
     */
    private String description;
    /**
     * 插件当前生命周期状态名称。
     */
    private String state;
    /**
     * 插件加载时刻的格式化时间字符串。
     */
    private String loadedAt;
}

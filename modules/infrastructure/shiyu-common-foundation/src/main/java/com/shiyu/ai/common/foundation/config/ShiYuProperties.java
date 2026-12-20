package com.shiyu.ai.common.foundation.config;

import com.shiyu.ai.common.foundation.factory.YmlPropertySourceFactory;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.PropertySource;
import org.springframework.stereotype.Component;

/**
 * {@code shiyu.*} 配置属性（名称、版本、版权年份及演示/地址开关），默认值来自
 * classpath 下的 {@code shiyu-common.yml}。
 */
@Data
@Component
@ConfigurationProperties(prefix = "shiyu")
@PropertySource(value = "classpath:shiyu-common.yml", factory = YmlPropertySourceFactory.class)
public class ShiYuProperties {

    /** 项目名称 */
    private String name;

    /** 版本 */
    private String version;

    /** 版权年份 */
    private String copyrightYear;

    /** 实例演示开关 */
    private boolean demoEnabled;

    /** 获取地址开关 */
    private boolean addressEnabled;
}

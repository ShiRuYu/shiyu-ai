package com.shiyu.ai.common.foundation.factory;

import cn.hutool.core.util.StrUtil;

import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.support.DefaultPropertySourceFactory;
import org.springframework.core.io.support.EncodedResource;

import java.io.IOException;

/**
 * 让 {@code @PropertySource} 能加载 YAML：.yml/.yaml 资源解析为扁平 Properties 属性源，
 * 其余资源走 Spring 默认工厂。
 */
public class YmlPropertySourceFactory extends DefaultPropertySourceFactory {

    /**
     * 按资源文件名后缀分流：YAML 解析为以文件名为名的 Properties 属性源，否则委托父类。
     *
     * @param name 属性源名称（非 YAML 时使用）
     * @param resource 待加载的配置文件资源
     * @return 创建的属性源
     * @throws IOException 资源读取失败时抛出
     */
    @Override
    public PropertySource<?> createPropertySource(String name, EncodedResource resource)
            throws IOException {
        String sourceName = resource.getResource().getFilename();
        if (StrUtil.isNotBlank(sourceName)
                && (sourceName.endsWith(".yml") || sourceName.endsWith(".yaml"))) {
            YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
            factory.setResources(resource.getResource());
            factory.afterPropertiesSet();
            return new PropertiesPropertySource(sourceName, factory.getObject());
        }
        return super.createPropertySource(name, resource);
    }
}

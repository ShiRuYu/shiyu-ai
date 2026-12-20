package com.shiyu.ai.education.implementation.web.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 教育域 Web 路径配置：为本模块控制器统一加 {@code /api/education} 前缀，
 * 控制器自身只声明资源段（如 {@code /course}）。
 */
@Configuration
public class EducationWebMvcConfig implements WebMvcConfigurer {

    /**
     * 给 {@code web.controller} 包下的控制器注册 {@code /api/education} 路径前缀，
     * 包外控制器不受影响。
     *
     * @param configurer Spring MVC 路径匹配配置器
     */
    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(
                "/api/education",
                clazz -> clazz.getPackageName().startsWith("com.shiyu.ai.education.implementation.web.controller"));
    }
}

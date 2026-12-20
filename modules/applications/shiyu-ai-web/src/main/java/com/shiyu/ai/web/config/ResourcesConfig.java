package com.shiyu.ai.web.config;

import com.shiyu.ai.common.foundation.factory.YmlPropertySourceFactory;
import com.shiyu.ai.common.web.interceptor.WebInvokeInterceptor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.PropertySource;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 基础配置：加载 shiyu-web.yml，注册全局调用性能拦截器、favicon 静态资源映射与 CORS
 * 过滤器；上传文件不走静态映射，只能经校验租户与对象权限的业务接口读取。
 */
@AutoConfiguration
@PropertySource(value = "classpath:shiyu-web.yml", factory = YmlPropertySourceFactory.class)
public class ResourcesConfig implements WebMvcConfigurer {

    @Value(
            "${shiyu.web.cors.allowed-origin-patterns:http://localhost:5888,http://127.0.0.1:5888,http://localhost:5173,http://127.0.0.1:5173}")
    private String allowedOriginPatterns;

    /**
     * 注册 WebInvokeInterceptor 做全局访问性能统计，不限制路径。
     *
     * @param registry Spring MVC 拦截器注册表。
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 全局访问性能拦截
        registry.addInterceptor(new WebInvokeInterceptor());
    }

    /**
     * 仅把 /favicon.ico 映射到 classpath 的 static/public 目录，不暴露上传目录。
     *
     * @param registry Spring MVC 静态资源注册表。
     */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 处理 favicon.ico 请求
        registry.addResourceHandler("/favicon.ico")
                .addResourceLocations("classpath:/static/", "classpath:/public/");

        // 上传文件只允许通过校验租户和对象权限的业务接口读取。
    }

    /** 跨域配置 */
    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        // 设置访问源地址
        for (String originPattern : allowedOriginPatterns.split(",")) {
            String trimmedPattern = originPattern.trim();
            if (!trimmedPattern.isEmpty()) {
                config.addAllowedOriginPattern(trimmedPattern);
            }
        }
        // 设置访问源请求头
        config.addAllowedHeader("*");
        // 设置访问源请求方法
        config.addAllowedMethod("*");
        // 有效期 1800秒
        config.setMaxAge(1800L);
        // 添加映射路径，拦截一切请求
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        // 返回新的CorsFilter
        return new CorsFilter(source);
    }
}

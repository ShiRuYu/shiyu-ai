package com.shiyu.ai.common.web.config;

import com.shiyu.ai.common.web.filter.XssFilter;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * XSS 过滤的默认装配。
 *
 * <p>XSS 过滤默认开启：未配置 {@code xss.enabled} 时自动注册 {@link XssFilter}；
 * 显式配置 {@code xss.enabled=false} 可关闭；{@code xss.url-patterns}（默认
 * {@code /*}）与 {@code xss.excludes}（默认空）控制过滤范围；
 * {@code xss.max-body-bytes}（默认 10485760，即 10 MiB）控制 JSON 请求体上限，
 * 超限以 413 拒绝。
 *
 * <p>注册覆盖 REQUEST 与 ERROR 两种 dispatch：错误派发拿到的是未包装的容器
 * 原始请求，需同样净化（见 {@link XssFilter} 的 dispatch 语义）；ASYNC dispatch
 * 沿用初次包装、不重复过滤，故不注册。
 *
 * <p>这是应用中唯一的 XSS 过滤注册；{@code @ConditionalOnMissingBean} 仅允许
 * 使用方以同名 Bean 显式覆盖默认注册。
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "xss", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnMissingBean(name = "xssFilterRegistration")
public class XssFilterAutoConfiguration {

    /**
     * 注册 XSS 过滤器，默认开启。
     *
     * @param urlPatterns 过滤的 URL 模式，多个用逗号分隔，默认 {@code /*}。
     * @param excludes 排除的 URL 模式，多个用逗号分隔，默认空。
     * @param maxBodyBytes JSON 请求体字节上限，默认 10 MiB，必须为正（非法值启动期 fail-fast）。
     * @return XSS 过滤器的注册 Bean。
     */
    @Bean
    public FilterRegistrationBean<XssFilter> xssFilterRegistration(
            @Value("${xss.url-patterns:/*}") String urlPatterns,
            @Value("${xss.excludes:}") String excludes,
            @Value("${xss.max-body-bytes:10485760}") long maxBodyBytes) {
        FilterRegistrationBean<XssFilter> registration = new FilterRegistrationBean<>();
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ERROR);
        registration.setFilter(new XssFilter(maxBodyBytes));
        String[] patterns = StringUtils.commaDelimitedListToStringArray(urlPatterns);
        registration.addUrlPatterns(patterns.length == 0 ? new String[] {"/*"} : patterns);
        registration.setName("xssFilter");
        registration.setOrder(FilterRegistrationBean.HIGHEST_PRECEDENCE);
        Map<String, String> initParameters = new HashMap<>();
        initParameters.put("excludes", excludes);
        registration.setInitParameters(initParameters);
        return registration;
    }
}

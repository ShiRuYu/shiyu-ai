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
 * {@code /*}）与 {@code xss.excludes}（默认空）控制过滤范围。
 *
 * <p>shiyu-ai-web 的 {@code FilterConfig} 仍保留一份注册（仅当
 * {@code xss.enabled=true} 时生效）；本配置通过 {@code @ConditionalOnMissingBean}
 * 让位于它，保证应用里同一时刻只有一个 XSS 过滤注册。自动配置在普通配置类之后处理，
 * 因此该条件能看到 {@code FilterConfig} 已注册的同名 Bean。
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
     * @return XSS 过滤器的注册 Bean。
     */
    @Bean
    public FilterRegistrationBean<XssFilter> xssFilterRegistration(
            @Value("${xss.url-patterns:/*}") String urlPatterns,
            @Value("${xss.excludes:}") String excludes) {
        FilterRegistrationBean<XssFilter> registration = new FilterRegistrationBean<>();
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        registration.setFilter(new XssFilter());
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

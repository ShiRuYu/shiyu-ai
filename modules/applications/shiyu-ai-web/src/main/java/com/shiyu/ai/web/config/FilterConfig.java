package com.shiyu.ai.web.config;

import com.shiyu.ai.common.web.filter.RepeatableFilter;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;

/**
 * 注册应用 Web 层需要的 Servlet 过滤器。
 *
 * <p>XSS 过滤由 shiyu-common-web 的 {@code XssFilterAutoConfiguration} 统一注册，
 * 本配置只保留可重复读取请求体的过滤器。
 */
@AutoConfiguration
public class FilterConfig {

    /**
     * 注册可重复读取请求体的过滤器，覆盖全部路径并置于过滤器链末端。
     *
     * @return 可重复读取请求体过滤器的注册 Bean。
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    @Bean
    public FilterRegistrationBean someFilterRegistration() {
        FilterRegistrationBean registration = new FilterRegistrationBean();
        registration.setFilter(new RepeatableFilter());
        registration.addUrlPatterns("/*");
        registration.setName("repeatableFilter");
        registration.setOrder(FilterRegistrationBean.LOWEST_PRECEDENCE);
        return registration;
    }

    /**
     * 注册方法覆盖过滤器并置于过滤器链最前：网关拦截 DELETE 时前端以
     * POST + X-HTTP-Method-Override 发送，须在鉴权与控制器映射前还原方法。
     *
     * @return 方法覆盖过滤器的注册 Bean。
     */
    @Bean
    public FilterRegistrationBean<MethodOverrideFilter> methodOverrideFilterRegistration() {
        FilterRegistrationBean<MethodOverrideFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new MethodOverrideFilter());
        registration.addUrlPatterns("/*");
        registration.setName("methodOverrideFilter");
        registration.setOrder(FilterRegistrationBean.HIGHEST_PRECEDENCE);
        return registration;
    }
}

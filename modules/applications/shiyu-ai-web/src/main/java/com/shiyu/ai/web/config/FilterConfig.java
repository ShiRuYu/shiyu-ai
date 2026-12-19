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
}

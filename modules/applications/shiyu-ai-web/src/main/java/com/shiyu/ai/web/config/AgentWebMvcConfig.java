package com.shiyu.ai.web.config;

import com.shiyu.ai.agent.implementation.service.AuditService;
import com.shiyu.ai.common.web.auth.ClientIpResolver;
import com.shiyu.ai.web.interceptor.AuditInterceptor;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 把 AuditInterceptor 注册到 /api/**，使全部 API 请求在完成后写审计记录；非 API 路径不审计。
 */
@AutoConfiguration
public class AgentWebMvcConfig implements WebMvcConfigurer {

    /**
     * 审计记录写入服务，注册拦截器时传入。
     */
    private final AuditService auditService;
    /**
     * 客户端 IP 解析器，审计记录中的来源 IP 由其提供。
     */
    private final ClientIpResolver clientIpResolver;

    /**
     * 注入审计写入与客户端 IP 解析依赖，注册拦截器时组装。
     *
     * @param auditService 审计记录写入服务。
     * @param clientIpResolver 客户端 IP 解析器。
     */
    public AgentWebMvcConfig(AuditService auditService, ClientIpResolver clientIpResolver) {
        this.auditService = auditService;
        this.clientIpResolver = clientIpResolver;
    }

    /**
     * 注册审计拦截器并限定 /api/** 路径。
     *
     * @param registry Spring MVC 拦截器注册表。
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AuditInterceptor(auditService, clientIpResolver))
                .addPathPatterns("/api/**");
    }
}

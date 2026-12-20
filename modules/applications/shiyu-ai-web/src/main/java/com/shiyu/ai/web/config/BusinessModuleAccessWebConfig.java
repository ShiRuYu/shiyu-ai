package com.shiyu.ai.web.config;

import com.shiyu.ai.common.foundation.module.BusinessModuleDescriptor;
import com.shiyu.ai.iam.contract.module.TenantModuleAccessPort;
import com.shiyu.ai.web.interceptor.BusinessModuleAccessInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * 装配 BusinessModuleAccessInterceptor Bean：把进程内已装配的业务模块描述与 IAM 租户授权
 * 契约注入拦截器；拦截器的注册路径与顺序由 SaInterceptorConfig 统一处理。
 */
@AutoConfiguration
public class BusinessModuleAccessWebConfig {

    /**
     * 创建模块授权拦截器 Bean。
     *
     * @param modules 进程中已启用的业务模块。
     * @param access IAM 租户模块授权契约。
     * @return 模块授权拦截器。
     */
    @Bean
    public BusinessModuleAccessInterceptor businessModuleAccessInterceptor(
            List<BusinessModuleDescriptor> modules, TenantModuleAccessPort access) {
        return new BusinessModuleAccessInterceptor(modules, access);
    }
}

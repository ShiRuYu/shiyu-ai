package com.shiyu.ai.common.mybatis.config;

import com.shiyu.ai.common.mybatis.tenant.ContextTenantFactory;

import com.mybatisflex.core.tenant.TenantManager;

import jakarta.annotation.PostConstruct;

import org.springframework.context.annotation.Configuration;

/**
 * 把 ContextTenantFactory 注册为 MyBatis-Flex 全局 TenantManager 的租户工厂，
 * 使带 tenantId 列的查询自动按当前租户作用域过滤。
 */
@Configuration
public class TenantFlexConfig {

    /**
     * 从当前租户作用域取租户的工厂，待 init 注册到 TenantManager。
     */
    private final ContextTenantFactory tenantFactory;

    /**
     * 保存租户工厂，待 {@link #init()} 注册。
     *
     * @param tenantFactory 从当前租户作用域取租户的工厂
     */
    public TenantFlexConfig(ContextTenantFactory tenantFactory) {
        this.tenantFactory = tenantFactory;
    }

    /**
     * 启动时把租户工厂装入 TenantManager 静态入口；此后租户过滤在无当前作用域时
     * 直接失败，不会放行全表查询。
     */
    @PostConstruct
    public void init() {
        TenantManager.setTenantFactory(tenantFactory);
    }
}

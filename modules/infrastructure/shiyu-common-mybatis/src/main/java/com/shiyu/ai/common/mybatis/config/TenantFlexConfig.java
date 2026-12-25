package com.shiyu.ai.common.mybatis.config;

import com.mybatisflex.core.tenant.TenantFactory;
import com.mybatisflex.core.tenant.TenantManager;
import com.shiyu.ai.common.mybatis.tenant.ContextTenantFactory;

import jakarta.annotation.PostConstruct;

import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 租户过滤自动装配：把租户工厂注册为 MyBatis-Flex 全局 TenantManager 的租户工厂，
 * 使带 tenantId 列的查询自动按当前租户作用域过滤。
 *
 * <p>本类登记于本模块的 {@code AutoConfiguration.imports}，单独引入
 * shiyu-common-mybatis 即生效，不再依赖组合根 {@code @Import}——漏装时 Flex
 * 无租户工厂、租户条件不拼装，等于全表放行（fail-open）。
 *
 * <p>条件装配，避免双注册：容器已有 {@link TenantFactory}（应用自备，或
 * {@link ContextTenantFactory} 已被组件扫描 / {@code @Import} 注册）时默认工厂
 * 退让，只把已有工厂装入 TenantManager。本类同时被扫描 / {@code @Import} 与
 * 自动配置两路到达时，ConfigurationClassParser 以配置类为键去重，
 * {@code @Bean} 方法只注册一次（配置类本身可能以扫描名与全限定名两个 Bean 名
 * 各存一份，两份 init 都把同一工厂装入 TenantManager，幂等无影响）。
 * 排在 Flex 自动配置之前，使其取租户工厂时本装配已就绪。
 */
@AutoConfiguration
@AutoConfigureBefore(name = "com.mybatisflex.spring.boot.v4.MybatisFlexAutoConfiguration")
public class TenantFlexConfig {

    /**
     * 待 init 注册到 TenantManager 的租户工厂：默认 {@link ContextTenantFactory}，
     * 容器已有其它 {@link TenantFactory} 时为该已有工厂。
     */
    private final TenantFactory tenantFactory;

    /**
     * 保存租户工厂，待 {@link #init()} 注册。
     *
     * @param tenantFactory 容器中的租户工厂（默认从当前租户作用域取租户）
     */
    public TenantFlexConfig(TenantFactory tenantFactory) {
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

    /**
     * 默认租户工厂装配：独立成嵌套配置类，避免外层构造注入与同类 {@code @Bean}
     * 方法互相等待的循环依赖；容器已有 {@link TenantFactory} 时退让。
     */
    @Configuration(proxyBeanMethods = false)
    static class ContextTenantFactoryConfiguration {

        /**
         * 创建默认租户工厂：从当前线程的租户作用域取租户，无作用域直接抛错。
         *
         * @return 上下文租户工厂
         */
        @Bean
        @ConditionalOnMissingBean(TenantFactory.class)
        ContextTenantFactory contextTenantFactory() {
            return new ContextTenantFactory();
        }
    }
}

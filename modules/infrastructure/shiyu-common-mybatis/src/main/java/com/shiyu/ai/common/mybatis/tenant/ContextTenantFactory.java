package com.shiyu.ai.common.mybatis.tenant;

import com.mybatisflex.core.tenant.TenantFactory;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.stereotype.Component;

/**
 * MyBatis-Flex 租户工厂：从当前线程的 TenantScope 取租户，供 Flex 拼租户条件；
 * 无作用域直接抛错，绝不返回 null 放行全表。确需跨租户时显式走 TenantQueryExecutor。
 *
 * <p>Bean 默认由 TenantFlexConfig 自动装配提供（容器无其它 TenantFactory 时）；
 * {@code @Component} 保留供全包扫描的应用直接注册，此时默认 Bean 退让，不双注册。
 */
@Component
@SuppressWarnings("deprecation")
public class ContextTenantFactory implements TenantFactory {

    /**
     * 返回当前作用域租户，供 Flex 拼租户过滤条件。
     *
     * @return 只含当前 tenantId 的单元素数组；未绑定作用域抛 IllegalStateException
     */
    @Override
    public Object[] getTenantIds() {
        return new Object[] {TenantScope.require().value()};
    }

    /**
     * 与无参版相同，不按表区分：所有租户表共用当前作用域租户。
     *
     * @param tableName Flex 传入的表名，本实现忽略
     * @return 只含当前 tenantId 的单元素数组；未绑定作用域抛 IllegalStateException
     */
    @Override
    public Object[] getTenantIds(String tableName) {
        // 所有带租户归属的数据访问都必须拥有有效上下文。
        // 需要跨租户执行的认证管理查询必须显式使用 TenantQueryExecutor，
        // 不能通过返回 null 绕过租户过滤器。
        return getTenantIds();
    }
}

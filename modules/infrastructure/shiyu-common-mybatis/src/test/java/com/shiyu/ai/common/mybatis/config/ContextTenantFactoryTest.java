package com.shiyu.ai.common.mybatis.config;

import com.shiyu.ai.common.mybatis.tenant.ContextTenantFactory;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 验证上下文租户工厂：无租户上下文时租户表查询被拒、只提供当前租户、认证基础设施表同样要求上下文。
 */
class ContextTenantFactoryTest {

    private final ContextTenantFactory factory = new ContextTenantFactory();

    @AfterEach
    void clearContext() {
        TenantScope.clear();
    }

    @Test
    void rejectsTenantOwnedQueriesWithoutTenantContext() {
        assertThrows(IllegalStateException.class, factory::getTenantIds);

        assertThrows(IllegalStateException.class, factory::getTenantIds);
    }

    @Test
    void suppliesExactlyTheCurrentTenant() {
        TenantScope.set(new TenantId(9L));

        assertArrayEquals(new Object[] {9L}, factory.getTenantIds());
    }

    @Test
    void authInfrastructureTablesStillRequireContext() {
        assertThrows(IllegalStateException.class, () -> factory.getTenantIds("auth_user"));

        TenantScope.set(new TenantId(9L));

        assertArrayEquals(new Object[] {9L}, factory.getTenantIds("auth_user"));
    }
}

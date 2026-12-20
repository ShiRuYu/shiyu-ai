package com.shiyu.ai.iam.implementation.persistence.repository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.TenantDO;
import com.shiyu.ai.iam.implementation.persistence.mapper.RoleMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.TenantMapper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 验证在父租户已绑定时仍可显式读取子租户角色，缺参数或缺租户超管角色时拒绝，并覆盖租户角色查询映射。
 */
class TenantRoleRepositoryImplTest {

    @Test
    void readsAnExplicitChildTenantWhileParentTenantIsBound() {
        TenantDO childRow = new TenantDO();
        childRow.setId(7L);
        TenantBO child = new TenantBO();
        child.setId(7L);
        RoleDO superRow = new RoleDO();
        superRow.setId(9L);
        RoleBO superRole = new RoleBO();
        superRole.setId(9L);
        when(tenants.selectOneById(7L)).thenReturn(childRow);
        when(roles.selectOneByQuery(any())).thenReturn(superRow);
        TenantScope.set(new TenantId(1L));
        try (MockedStatic<MapstructUtils> mapped = mockStatic(MapstructUtils.class)) {
            mapped.when(() -> MapstructUtils.convert(childRow, TenantBO.class)).thenReturn(child);
            mapped.when(() -> MapstructUtils.convert(superRow, RoleBO.class)).thenReturn(superRole);
            assertSame(child, repository.selectTenantById(new TenantId(7L)));
            assertSame(superRole, repository.selectTenantSuperRole(new TenantId(7L)));
        } finally {
            TenantScope.clear();
        }
    }

    private TenantMapper tenants;
    private RoleMapper roles;
    private TenantRoleRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        tenants = mock(TenantMapper.class);
        roles = mock(RoleMapper.class);
        repository = new TenantRoleRepositoryImpl();
        ReflectionTestUtils.setField(repository, "tenantMapper", tenants);
        ReflectionTestUtils.setField(repository, "roleMapper", roles);
    }

    @Test
    void rejectsMissingRoleArgumentsAndMissingTenantSuperRole() {
        assertThrows(
                IllegalArgumentException.class,
                () -> repository.selectEnabledRoleByCode(null, "editor"));
        assertNull(repository.selectEnabledRoleByCode(new TenantId(7L), null));
        assertNull(repository.selectEnabledRoleByCode(new TenantId(7L), " "));
        assertThrows(IllegalArgumentException.class, () -> repository.selectTenantSuperRole(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> repository.selectTenantSuperRole(new TenantId(0L)));
        assertEquals("Unknown", repository.selectTenantNameById(new TenantId(7L)));
        verifyNoInteractions(roles);
    }

    @Test
    void mapsTenantAndRoleQueriesAndUnknownTenantName() {
        TenantDO tenantRow = new TenantDO();
        tenantRow.setId(7L);
        tenantRow.setName("ShiYu");
        RoleDO roleRow = new RoleDO();
        roleRow.setId(3L);
        roleRow.setCode("editor");
        TenantBO tenant = new TenantBO();
        tenant.setId(7L);
        RoleBO role = new RoleBO();
        role.setId(3L);
        when(tenants.selectOneById(7L)).thenReturn(tenantRow);
        when(roles.selectOneById(3L)).thenReturn(roleRow);
        when(roles.selectOneByQuery(any())).thenReturn(roleRow);
        try (MockedStatic<MapstructUtils> mapped = mockStatic(MapstructUtils.class)) {
            mapped.when(() -> MapstructUtils.convert(tenantRow, TenantBO.class)).thenReturn(tenant);
            mapped.when(() -> MapstructUtils.convert(roleRow, RoleBO.class)).thenReturn(role);
            assertSame(tenant, repository.selectTenantById(new TenantId(7L)));
            assertSame(role, repository.selectRoleById(3L));
            assertSame(role, repository.selectEnabledRoleByCode(new TenantId(7L), "editor"));
            assertSame(role, repository.selectTenantSuperRole(new TenantId(7L)));
        }
        assertEquals("ShiYu", repository.selectTenantNameById(new TenantId(7L)));
        verify(roles, times(2)).selectOneByQuery(any());
    }
}

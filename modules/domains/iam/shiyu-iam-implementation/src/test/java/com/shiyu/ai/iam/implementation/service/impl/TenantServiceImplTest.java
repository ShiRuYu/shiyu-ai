package com.shiyu.ai.iam.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.request.TenantRequest;
import com.shiyu.ai.iam.implementation.vo.TenantVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

/**
 * 验证租户创建的事务代理边界、列表与详情按操作者租户收窄、创建更新删除规则，以及非法目标租户在查仓储前被拒绝。
 */
@SuppressWarnings("unchecked")
class TenantServiceImplTest {
    @Test
    void tenantCreationExposesATransactionalProxyBoundary() throws Exception {
        var method = TenantServiceImpl.class.getMethod("createTenant", ActorContext.class, TenantRequest.class);
        var attributes = new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource();
        assertNotNull(attributes.getTransactionAttribute(method, TenantServiceImpl.class));
    }
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(10), new UserId(4), false);
    private final TenantRepository repository = mock(TenantRepository.class);
    private final TenantServiceImpl service = new TenantServiceImpl(repository);

    @Test
    void scopesViewsAndPageToActorTenant() {
        TenantBO tenant = new TenantBO();
        tenant.setId(11L);
        tenant.setParentId(10L);
        tenant.setName("child");
        TenantVO view = mock(TenantVO.class);
        when(repository.selectAll()).thenReturn(List.of(tenant));
        when(repository.selectDescendantIds(new TenantId(10L))).thenReturn(List.of(11L));
        when(repository.selectPage(ACTOR.tenantId(), 1, 10, "", "", 1))
                .thenReturn(new PageData<>(List.of(tenant), 1L));
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(TenantVO.class)))
                    .thenReturn(List.of(view));
            assertEquals(1, service.allTenantsView(ACTOR).size());
            assertEquals(1, service.getTenantPage(ACTOR, 1, 10, "", "", 1).getItems().size());
        }
        verify(repository).selectPage(ACTOR.tenantId(), 1, 10, "", "", 1);
    }

    @Test
    void enforcesTenantCreationUpdateAndDeletionRules() {
        TenantRequest request = new TenantRequest();
        request.setCode("child");
        request.setName("Child");
        TenantBO converted = new TenantBO();
        converted.setCode("child");
        converted.setId(11L);
        converted.setName("Child");
        when(repository.existsByCode("child", null)).thenReturn(false);
        when(repository.selectDescendantIds(new TenantId(10L))).thenReturn(List.of(10L, 11L));
        when(repository.insert(any(TenantBO.class), eq(ACTOR.tenantId()))).thenReturn(converted);
        doAnswer(invocation -> {
            assertEquals(new TenantId(11L), com.shiyu.ai.kernel.context.TenantScope.require());
            return null;
        }).when(repository).initializeTenantSecurity(converted, ACTOR.tenantId());
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(request, TenantBO.class))
                    .thenReturn(converted);
            com.shiyu.ai.kernel.context.TenantScope.withTenant(ACTOR.tenantId(), () -> {
                assertTrue(service.createTenant(ACTOR, request));
                assertEquals(ACTOR.tenantId(), com.shiyu.ai.kernel.context.TenantScope.require());
                return null;
            });
        }
        when(repository.selectById(11L)).thenReturn(converted);
        when(repository.update(any(TenantBO.class))).thenReturn(true);
        assertFalse(service.deleteTenant(ACTOR, 10L));
        assertTrue(service.deleteTenant(ACTOR, 11L));
        verify(repository).cascadeDelete(new TenantId(11L));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.getTenantPage(null, 1, 10, "", "", 1));
    }

    @Test
    void superAdminDeletesOtherTenantButOrdinaryAdminAndDefaultTenantAreRefused() {
        ActorContext superAdmin = new ActorContext(new TenantId(1), new UserId(1), true);
        // 目标租户 2 不在普通管理员后代范围内（未 stub selectDescendantIds 时返回 null 不应被调用）
        assertTrue(service.deleteTenant(superAdmin, 2L));
        verify(repository).cascadeDelete(new TenantId(2L));
        // 默认租户与当前租户不可删，即使超管
        assertFalse(service.deleteTenant(superAdmin, 1L));
        // 普通管理员删范围外租户被拒
        when(repository.selectDescendantIds(new TenantId(10L))).thenReturn(List.of(10L, 11L));
        assertFalse(service.deleteTenant(ACTOR, 2L));
        verify(repository, times(1)).cascadeDelete(new TenantId(2L));
    }

    @Test
    void rejectsInvalidTargetTenantBeforeRepositoryAccess() {
        assertNull(service.detailView(ACTOR, 0L));
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(any(TenantRequest.class), eq(TenantBO.class)))
                    .thenReturn(new TenantBO());
            assertFalse(service.updateTenant(ACTOR, 0L, new TenantRequest()));
        }
        assertFalse(service.deleteTenant(ACTOR, 0L));

        TenantRequest childRequest = new TenantRequest();
        childRequest.setCode("child");
        TenantBO child = new TenantBO();
        child.setCode("child");
        child.setParentId(0L);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(childRequest, TenantBO.class))
                    .thenReturn(child);
            when(repository.existsByCode("child", null)).thenReturn(false);
            assertFalse(service.createTenant(ACTOR, childRequest));
        }

        verify(repository, never()).selectById(0L);
        verify(repository, never()).update(any(TenantBO.class));
        verify(repository, never()).cascadeDelete(any(TenantId.class));
        verify(repository, never()).selectDescendantIds(argThat(id -> id.value() == 0L));
    }
}

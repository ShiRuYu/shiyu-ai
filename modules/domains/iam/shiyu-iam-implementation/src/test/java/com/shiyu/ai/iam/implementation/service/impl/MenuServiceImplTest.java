package com.shiyu.ai.iam.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.MenuBO;
import com.shiyu.ai.iam.implementation.port.repository.MenuRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.request.MenuRequest;
import com.shiyu.ai.iam.implementation.vo.MenuVO;
import com.shiyu.ai.iam.implementation.vo.RouteMenuVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.RoleId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

/**
 * 覆盖菜单路由树构建与租户作用域缓存、委托与普通权限模式缓存隔离、父菜单缺失或跨租户拒绝，以及自引用和后代作父的环校验。
 */
class MenuServiceImplTest {
    private final MenuRepository menus = mock(MenuRepository.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private MenuServiceImpl service;
    private ActorContext actor;

    @BeforeEach
    void setUp() {
        service = new MenuServiceImpl(menus, tenants);
        actor = new ActorContext(new TenantId(7), new UserId(8), false);
    }

    @Test
    void routeCacheSeparatesDelegatedAndNormalPermissionModes() {
        RoleId roleId = new RoleId(30L);
        ActorContext delegated = new ActorContext(
                new TenantId(7L), new UserId(8L), roleId, "tenant_super",
                new TenantId(1L), "PARENT_SUPER_ADMIN", true);
        ActorContext normal = new ActorContext(
                new TenantId(7L), new UserId(8L), roleId, "tenant_super",
                new TenantId(1L), "NORMAL", true);
        MenuBO delegatedMenu = menu(1L, null, "MENU", 7L);
        delegatedMenu.setCode("delegated-route");
        MenuBO normalMenu = menu(2L, null, "MENU", 7L);
        normalMenu.setCode("normal-route");
        when(menus.selectMenusByUserId(new TenantId(7L), 8L, "tenant_super", true, null))
                .thenReturn(List.of(delegatedMenu));
        when(menus.selectMenusByUserId(new TenantId(7L), 8L, "tenant_super", false, null))
                .thenReturn(List.of(normalMenu));

        assertEquals("delegated-route", service.routeMenusView(delegated).getFirst().getName());
        assertEquals("normal-route", service.routeMenusView(normal).getFirst().getName());
        verify(menus).selectMenusByUserId(new TenantId(7L), 8L, "tenant_super", true, null);
        verify(menus).selectMenusByUserId(new TenantId(7L), 8L, "tenant_super", false, null);
    }

    @Test
    void buildsRouteTreesAndUsesTenantScopedCache() {
        MenuBO root = menu(1L, null, "CATALOG", 7L);
        root.setName("Root");
        root.setCode("root");
        root.setShow(true);
        MenuBO child = menu(2L, 1L, "MENU", 7L);
        child.setName("Child");
        child.setCode("child");
        child.setShow(false);
        child.setLayout("none");
        when(menus.selectMenusByUserId(new TenantId(7), 8L, null, false, null))
                .thenReturn(List.of(root, child));

        List<RouteMenuVO> first = service.routeMenusView(actor);
        List<RouteMenuVO> cached = service.routeMenusView(actor);
        assertEquals(1, first.size());
        assertEquals(1, first.getFirst().getChildren().size());
        assertEquals("catalog", first.getFirst().getType());
        assertEquals("menu", first.getFirst().getChildren().getFirst().getType());
        assertEquals(first, cached);
        verify(menus, times(1)).selectMenusByUserId(new TenantId(7), 8L, null, false, null);
        service.evictRouteMenuCache(8L);
        service.evictAllRouteMenuCache();
    }

    @Test
    void exposesQueriesCreatesUpdatesDeletesAndPage() {
        MenuBO root = menu(1L, null, "MENU", 7L);
        MenuBO child = menu(2L, 1L, "LINK", 7L);
        when(menus.selectAll(new TenantId(7))).thenReturn(List.of(root, child));
        when(menus.selectAllByType(new TenantId(7), "MENU")).thenReturn(List.of(root));
        when(menus.selectByParentId(new TenantId(7), 1L)).thenReturn(List.of(child));
        when(menus.selectMenusByUserId(new TenantId(7), 8L, null, false, null))
                .thenReturn(List.of(root));
        when(menus.existsByName(new TenantId(7), "root", null)).thenReturn(true);
        when(menus.existsByPath(new TenantId(7), "/root", null)).thenReturn(true);
        when(menus.selectById(new TenantId(7), 1L)).thenReturn(root);
        when(menus.deleteById(new TenantId(7), 1L)).thenReturn(true);
        when(menus.update(any(MenuBO.class))).thenReturn(true);
        when(menus.insert(any(MenuBO.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals(1, service.treeView(actor).getFirst().getChildren().size());
        assertEquals(1, service.menuRootsView(actor).size());
        assertEquals(1, service.childrenView(actor, 1L).size());
        assertEquals(1, service.permissionsView(actor).size());
        assertTrue(service.isMenuNameExists(actor, "root", null));
        assertTrue(service.isMenuPathExists(actor, "/root", null));
        assertTrue(service.deleteMenu(actor, 1L));

        MenuRequest request = new MenuRequest();
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct
                    .when(() -> MapstructUtils.convert(any(MenuRequest.class), eq(MenuBO.class)))
                    .thenReturn(menu(3L, null, "menu", 0L));
            assertTrue(service.createMenu(actor, request));
            assertTrue(service.updateMenu(actor, 1L, request));
        }

        PageData<MenuBO> page = new PageData<>(List.of(root), 1L);
        when(menus.selectPage(new TenantId(7), 1, 10, null, null, null, null)).thenReturn(page);
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct
                    .when(() -> MapstructUtils.convert(anyList(), eq(MenuVO.class)))
                    .thenReturn(List.of(new MenuVO()));
            assertEquals(1L, service.getMenuPage(actor, 1, 10, null, null, null, null).getTotal());
        }
    }

    @Test
    void rejectsMissingActorAndUnsupportedMenuType() {
        assertThrows(IllegalArgumentException.class, () -> service.treeView(null));
        MenuRequest request = new MenuRequest();
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct
                    .when(() -> MapstructUtils.convert(any(MenuRequest.class), eq(MenuBO.class)))
                    .thenReturn(menu(3L, null, "BUTTON", 7L));
            assertFalse(service.createMenu(actor, request));
        }
    }

    @Test
    void rejectsMenusWhoseParentIsMissingOrOwnedByAnotherTenant() {
        MenuRequest request = new MenuRequest();
        MenuBO child = menu(3L, 99L, "MENU", 7L);
        when(menus.selectById(new TenantId(7), 99L)).thenReturn(null);
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct
                    .when(() -> MapstructUtils.convert(any(MenuRequest.class), eq(MenuBO.class)))
                    .thenReturn(child);
            assertFalse(service.createMenu(actor, request));
            assertFalse(service.updateMenu(actor, 3L, request));
        }

        MenuBO foreignParent = menu(100L, null, "MENU", 8L);
        child.setParentId(100L);
        when(menus.selectById(new TenantId(7), 100L)).thenReturn(foreignParent);
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct
                    .when(() -> MapstructUtils.convert(any(MenuRequest.class), eq(MenuBO.class)))
                    .thenReturn(child);
            assertFalse(service.createMenu(actor, request));
        }
    }

    @Test
    void emptyRouteResultsAreNotCachedAndMissingMenusCannotBeDeleted() {
        when(menus.selectMenusByUserId(new TenantId(7), 8L, null, false, null))
                .thenReturn(List.of());
        assertTrue(service.routeMenusView(actor).isEmpty());
        assertTrue(service.routeMenusView(actor).isEmpty());
        verify(menus, times(2)).selectMenusByUserId(new TenantId(7), 8L, null, false, null);
        assertFalse(service.deleteMenu(actor, 99L));
        verify(menus, never()).deleteById(new TenantId(7), 99L);
        service.evictRouteMenuCache(null);
    }

    @Test
    void rejectedMenuMutationsLeaveOtherTenantAndCacheUntouched() {
        MenuBO existing = menu(3L, null, "MENU", 7L);
        when(menus.selectById(new TenantId(7), 3L)).thenReturn(existing);
        when(menus.deleteById(new TenantId(7), 3L)).thenReturn(false);
        assertFalse(service.deleteMenu(actor, 3L));

        MenuRequest request = new MenuRequest();
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct.when(() -> MapstructUtils.convert(any(MenuRequest.class), eq(MenuBO.class)))
                    .thenReturn(null, menu(3L, null, "UNKNOWN", 7L),
                            menu(3L, null, "MENU", 7L),
                            menu(3L, 5L, "LINK", 7L),
                            menu(3L, null, "EMBEDDED", 7L));
            assertFalse(service.createMenu(actor, request));
            assertFalse(service.updateMenu(actor, 3L, request));
            assertFalse(service.updateMenu(actor, 404L, request));
            assertFalse(service.updateMenu(actor, 3L, request));
            when(menus.update(any(MenuBO.class))).thenReturn(false);
            assertFalse(service.updateMenu(actor, 3L, request));
        }
        verify(menus, never()).insert(any(MenuBO.class));
    }

    @Test
    void routeProjectionHandlesOptionalFieldsAndSortedRootMenus() {
        MenuBO withoutType = menu(2L, null, null, 7L);
        withoutType.setOrder(null);
        withoutType.setShow(false);
        withoutType.setLayout("NONE");
        MenuBO first = menu(1L, null, "MENU", 7L);
        first.setOrder(1);
        MenuBO child = menu(3L, 1L, "LINK", 7L);
        when(menus.selectAll(new TenantId(7))).thenReturn(List.of(withoutType, child, first));
        when(menus.selectMenusByUserId(new TenantId(7), 8L, null, false, null))
                .thenReturn(List.of(withoutType));
        assertEquals(List.of(1L, 2L), service.menuRootsView(actor).stream()
                .map(RouteMenuVO::getId).toList());
        RouteMenuVO route = service.routeMenusView(actor).getFirst();
        assertEquals("menu", route.getType());
        assertTrue(route.getMeta().getHideInMenu());
        assertTrue(route.getMeta().getNoBasicLayout());
    }

    @Test
    void updateRejectsSelfAndDescendantAsParentBeforeWriting() {
        MenuBO root = menu(1L, null, "MENU", 7L);
        MenuBO child = menu(2L, 1L, "MENU", 7L);
        when(menus.selectById(new TenantId(7), 1L)).thenReturn(root);
        when(menus.selectById(new TenantId(7), 2L)).thenReturn(child);
        MenuRequest request = new MenuRequest();
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct.when(() -> MapstructUtils.convert(any(MenuRequest.class), eq(MenuBO.class)))
                    .thenReturn(menu(1L, 1L, "MENU", 7L),
                            menu(1L, 2L, "MENU", 7L));
            assertFalse(service.updateMenu(actor, 1L, request));
            assertFalse(service.updateMenu(actor, 1L, request));
        }
        verify(menus, never()).update(any(MenuBO.class));
    }

    @Test
    void createRejectsParentChainsWithHistoricalCyclesOrForeignAncestors() {
        MenuBO firstParent = menu(2L, 3L, "MENU", 7L);
        MenuBO secondParent = menu(3L, 2L, "MENU", 7L);
        when(menus.selectById(new TenantId(7), 2L)).thenReturn(firstParent);
        when(menus.selectById(new TenantId(7), 3L)).thenReturn(secondParent);
        MenuRequest request = new MenuRequest();
        try (MockedStatic<MapstructUtils> mapstruct = mockStatic(MapstructUtils.class)) {
            mapstruct.when(() -> MapstructUtils.convert(any(MenuRequest.class), eq(MenuBO.class)))
                    .thenReturn(menu(4L, 2L, "MENU", 7L));
            assertFalse(service.createMenu(actor, request));
            secondParent.setParentId(null);
            secondParent.setTenantId(8L);
            assertFalse(service.createMenu(actor, request));
        }
        verify(menus, never()).insert(any(MenuBO.class));
    }

    private static MenuBO menu(Long id, Long parentId, String type, Long tenantId) {
        MenuBO menu = new MenuBO();
        menu.setId(id);
        menu.setParentId(parentId);
        menu.setType(type);
        menu.setTenantId(tenantId);
        menu.setStatus(1);
        menu.setOrder(id == null ? 0 : id.intValue());
        return menu;
    }

    @Test
    void permissionsViewFiltersByCurrentRoleAuthorization() {
        MenuBO granted = menu(1L, null, "MENU", 7L);
        when(menus.selectMenusByUserId(new TenantId(7), 8L, null, false, null))
                .thenReturn(List.of(granted));
        List<RouteMenuVO> view = service.permissionsView(actor);
        assertEquals(1, view.size());
        verify(menus).selectMenusByUserId(new TenantId(7), 8L, null, false, null);
        verify(menus, never()).selectAll(any());
    }
}

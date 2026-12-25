package com.shiyu.ai.iam.implementation.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.MenuBO;
import com.shiyu.ai.iam.implementation.port.repository.MenuRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.request.MenuRequest;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.vo.MenuVO;
import com.shiyu.ai.iam.implementation.vo.RouteMenuVO;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 菜单树与路由菜单：按租户维护目录、菜单、外链与内嵌四类菜单，父级链校验防环、防跨租户；
 * 用户路由菜单按用户、租户与当前角色本地缓存 5 分钟，菜单增删改后清空全部路由菜单缓存。
 */
@Slf4j
@Service
public class MenuServiceImpl implements MenuService {

    /**
     * 查询当前用户在当前租户与当前角色下可见的路由菜单树，优先命中本地缓存；
     * 转换为前端路由结构（标题、图标、排序、隐藏与布局等 meta 信息）。
     *
     * @param actor 当前操作主体，提供用户、租户与当前角色
     * @return 可见路由菜单树，无分配菜单时为空集合
     */
    @Override
    public List<RouteMenuVO> routeMenusView(ActorContext actor) {
        actor = requireActor(actor);
        return toRouteMenus(getRouteMenusByUserId(actor, actor.userId().value()));
    }

    /**
     * 查询当前租户全部菜单组成的树（管理端视图，不按用户角色过滤）。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @return 全部菜单树
     */
    @Override
    public List<MenuVO> allTreeView(ActorContext actor) {
        return MapstructUtils.convert(getAllTree(requireActor(actor)), MenuVO.class);
    }

    /**
     * 查询当前租户的根菜单（无父级），按排序值、标识升序排列。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @return 根菜单列表（路由结构）
     */
    @Override
    public List<RouteMenuVO> menuRootsView(ActorContext actor) {
        return toRouteMenus(getMenuRoots(requireActor(actor)));
    }

    /**
     * 查询指定父菜单的直接子菜单。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @param parentId 父菜单标识
     * @return 直接子菜单列表（路由结构）
     */
    @Override
    public List<RouteMenuVO> childrenView(ActorContext actor, Long parentId) {
        return toRouteMenus(getChildrenByParentId(requireActor(actor), parentId));
    }

    /**
     * 权限树视图：按当前用户在当前租户与当前角色下的菜单授权过滤，
     * 与路由菜单同一口径（父级超管委派态按委派角色授权），不返回未授权菜单。
     *
     * @param actor 当前操作主体，提供用户、租户与当前角色
     * @return 当前角色可见的菜单树（路由结构），无授权时为空集合
     */
    @Override
    public List<RouteMenuVO> permissionsView(ActorContext actor) {
        actor = requireActor(actor);
        return toRouteMenus(getMenuPermissionsTree(actor));
    }

    /**
     * 查询当前租户全部菜单树并转换为前端路由结构。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @return 全部菜单树（路由结构）
     */
    @Override
    public List<RouteMenuVO> treeView(ActorContext actor) {
        return toRouteMenus(getAllTree(requireActor(actor)));
    }

    /**
     * 新建菜单：类型须为 CATALOG、MENU、LINK 或 EMBEDDED 并规范为大写，
     * 父级链须全部属于当前租户且无环，归属租户以操作主体为准；落库后清空路由菜单缓存。
     *
     * @param actor 当前操作主体，决定新建菜单的归属租户
     * @param request 菜单名称、编码、路径、类型、父级与排序等字段
     * @return 创建成功为 true；类型不支持或父级链无效为 false
     */
    @Override
    public boolean createMenu(ActorContext actor, MenuRequest request) {
        return createMenu(requireActor(actor), MapstructUtils.convert(request, MenuBO.class));
    }

    /**
     * 更新菜单：类型校验与父级链校验同新建，父级链不得包含自身形成环；
     * 归属租户强制为当前租户，更新成功后清空路由菜单缓存。
     *
     * @param actor 当前操作主体，决定可更新的租户范围
     * @param id 待更新菜单标识
     * @param request 更新后的菜单字段
     * @return 更新成功为 true；菜单不存在、类型不支持或父级链无效为 false
     */
    @Override
    public boolean updateMenu(ActorContext actor, Long id, MenuRequest request) {
        return updateMenu(requireActor(actor), id, MapstructUtils.convert(request, MenuBO.class));
    }

    private List<RouteMenuVO> toRouteMenus(List<MenuBO> menus) {
        if (menus == null) return List.of();
        List<RouteMenuVO> result = new ArrayList<>();
        for (MenuBO menu : menus) {
            RouteMenuVO vo = new RouteMenuVO();
            vo.setId(menu.getId());
            vo.setPid(menu.getParentId());
            vo.setName(menu.getCode());
            vo.setPath(menu.getPath());
            vo.setComponent(menu.getComponent());
            vo.setRedirect(menu.getRedirect());
            vo.setStatus(menu.getStatus());
            vo.setIcon(menu.getIcon());
            String type = menu.getType();
            vo.setType(type == null ? "menu" : type.toLowerCase(Locale.ROOT));
            RouteMenuVO.MetaVO meta = new RouteMenuVO.MetaVO();
            meta.setTitle(menu.getName());
            meta.setIcon(menu.getIcon());
            meta.setOrder(menu.getOrder());
            meta.setKeepAlive(menu.getKeepAlive());
            // 显式下发 false：前端 mixed 模式合并静态 workflow 路由时，
            // 后端 meta 缺该键会保留静态路由的 hideInMenu=true（如教育中心目录被隐藏）。
            meta.setHideInMenu(Boolean.FALSE.equals(menu.getShow()));
            if ("none".equalsIgnoreCase(menu.getLayout())) meta.setNoBasicLayout(true);
            vo.setMeta(meta);
            vo.setChildren(toRouteMenus(menu.getChildren()));
            result.add(vo);
        }
        return result;
    }

    private static final Set<String> SUPPORTED_MENU_TYPES =
            Set.of("CATALOG", "MENU", "LINK", "EMBEDDED");

    /**
     * 菜单仓储，维护菜单树与角色/租户菜单授权。
     */
    private final MenuRepository menuRepository;
    /**
     * 租户仓储，查租户及其菜单/权限码授权。
     */
    private final TenantRepository tenantRepository;

    /** 路由菜单缓存：userId:currentTenantId:currentRoleId → 菜单树 菜单数据由管理员维护，变更频率极低，适合 5 分钟本地缓存 */
    private final Cache<String, List<MenuBO>> routeMenuCache;

    /**
     * 注入菜单与租户仓储，并构建用户路由菜单本地缓存。
     *
     * @param menuRepository 菜单仓储
     * @param tenantRepository 租户仓储
     */
    public MenuServiceImpl(MenuRepository menuRepository, TenantRepository tenantRepository) {
        this.menuRepository = menuRepository;
        this.tenantRepository = tenantRepository;
        this.routeMenuCache =
                CacheFactory.newCache(
                        "iam.route-menu",
                        builder ->
                                builder.maximumSize(1000)
                                        .expireAfterWrite(5, TimeUnit.MINUTES));
    }

    private List<MenuBO> getMenuPermissionsTree(ActorContext actor) {
        log.info("获取角色权限树 by token");
        return getRouteMenusByUserId(actor, actor.userId().value());
    }

    private List<MenuBO> getAllTree(ActorContext actor) {
        log.info("获取权限树 all");
        List<MenuBO> allMenuBOs = menuRepository.selectAll(actor.tenantId());
        return buildMenuTree(allMenuBOs);
    }

    /** 构建菜单树形结构（O(n) Map 分组，替代原 O(n²) 递归） */
    private List<MenuBO> buildMenuTree(List<MenuBO> allMenus) {
        if (allMenus == null || allMenus.isEmpty()) {
            return new ArrayList<>();
        }

        // 一次遍历建立 parentId → children 映射
        Map<Long, List<MenuBO>> childrenMap = new HashMap<>();
        List<MenuBO> roots = new ArrayList<>();

        for (MenuBO menu : allMenus) {
            Long pid = menu.getParentId();
            if (pid == null) {
                roots.add(menu);
            } else {
                childrenMap.computeIfAbsent(pid, k -> new ArrayList<>()).add(menu);
            }
        }

        // 递归挂载子节点
        for (MenuBO root : roots) {
            attachChildren(root, childrenMap);
        }
        return roots;
    }

    private void attachChildren(MenuBO parent, Map<Long, List<MenuBO>> childrenMap) {
        List<MenuBO> children = childrenMap.get(parent.getId());
        if (children != null && !children.isEmpty()) {
            parent.setChildren(children);
            for (MenuBO child : children) {
                attachChildren(child, childrenMap);
            }
        }
    }

    /**
     * 删除当前租户的菜单，成功后清空全部路由菜单缓存；本层不校验子菜单与角色关联。
     *
     * @param actor 当前操作主体，决定可删除的租户范围
     * @param id 待删除菜单标识
     * @return 删除成功为 true；菜单不存在为 false
     */
    @Override
    public boolean deleteMenu(ActorContext actor, Long id) {
        log.info("删除菜单，menuIdPresent: {}", id != null);
        actor = requireActor(actor);
        if (menuRepository.selectById(actor.tenantId(), id) == null) {
            return false;
        }
        boolean result = menuRepository.deleteById(actor.tenantId(), id);
        if (result) {
            evictAllRouteMenuCache();
        }
        return result;
    }

    private boolean createMenu(ActorContext actor, MenuBO menuBO) {
        log.info("新增菜单");
        if (!isSupportedMenuType(menuBO)) {
            return false;
        }
        normalizeMenuType(menuBO);
        Long currentTenantId = actor.tenantId().value();
        if (!isParentChainValid(actor, null, menuBO.getParentId())) return false;
        menuBO.setTenantId(currentTenantId);
        menuRepository.insert(menuBO);
        evictAllRouteMenuCache();
        return true;
    }

    private boolean updateMenu(ActorContext actor, Long id, MenuBO menuBO) {
        log.info("修改菜单，menuIdPresent: {}", id != null);

        MenuBO existingMenu = menuRepository.selectById(actor.tenantId(), id);
        if (existingMenu == null) {
            return false;
        }
        if (!isSupportedMenuType(menuBO)) {
            return false;
        }
        normalizeMenuType(menuBO);
        Long currentTenantId = actor.tenantId().value();
        if (!isParentChainValid(actor, id, menuBO.getParentId())) {
            return false;
        }

        menuBO.setId(id);
        menuBO.setTenantId(currentTenantId);
        boolean result = menuRepository.update(menuBO);
        if (result) {
            evictAllRouteMenuCache();
        }
        return result;
    }

    private List<MenuBO> getMenuRoots(ActorContext actor) {
        log.info("获取根节点菜单（parentId 为 null）");
        List<MenuBO> allMenus = menuRepository.selectAll(actor.tenantId());
        return allMenus.stream()
                .filter(m -> m.getParentId() == null)
                .sorted(
                        Comparator.comparing(
                                        MenuBO::getOrder,
                                        Comparator.nullsLast(Comparator.naturalOrder()))
                                .thenComparing(
                                        MenuBO::getId,
                                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private List<MenuBO> getChildrenByParentId(ActorContext actor, Long parentId) {
        log.info("获取子菜单，parentIdPresent: {}", parentId != null);
        return menuRepository.selectByParentId(actor.tenantId(), parentId);
    }

    /**
     * 检查菜单名称在当前租户内是否已被占用，供新建/改名前唯一性校验。
     *
     * @param actor 当前操作主体，决定检查的租户范围
     * @param name 待检查的菜单名称
     * @param id 编辑时排除的菜单自身标识，新建时传 null
     * @return 已被其他菜单占用为 true
     */
    @Override
    public boolean isMenuNameExists(ActorContext actor, String name, Long id) {
        log.info("检查菜单名称是否存在，namePresent: {}, menuIdPresent: {}", name != null, id != null);
        // SQL COUNT，替代原全表加载 + 内存过滤
        return menuRepository.existsByName(requireActor(actor).tenantId(), name, id);
    }

    /**
     * 检查菜单路径在当前租户内是否已被占用，供新建/改路径前唯一性校验。
     *
     * @param actor 当前操作主体，决定检查的租户范围
     * @param path 待检查的菜单路径
     * @param id 编辑时排除的菜单自身标识，新建时传 null
     * @return 已被其他菜单占用为 true
     */
    @Override
    public boolean isMenuPathExists(ActorContext actor, String path, Long id) {
        log.info("检查菜单路径是否存在，pathPresent: {}, menuIdPresent: {}", path != null, id != null);
        // SQL COUNT，替代原全表加载 + 内存过滤
        return menuRepository.existsByPath(requireActor(actor).tenantId(), path, id);
    }

    private List<MenuBO> getRouteMenusByUserId(ActorContext actor, Long userId) {
        log.info("获取用户路由菜单，userIdPresent: {}", userId != null);
        String cacheKey = buildRouteMenuCacheKey(actor, userId);

        // 1. 查缓存
        List<MenuBO> cached = routeMenuCache.getIfPresent(cacheKey);
        if (cached != null) {
            log.debug("路由菜单缓存命中，cacheKeyPresent: {}", cacheKey != null);
            return cached;
        }

        // 2. 单 SQL JOIN 查询，替代原来的 查角色→遍历查菜单→全表查→内存过滤 流程
        List<MenuBO> userMenus =
                menuRepository.selectMenusByUserId(
                        actor.tenantId(),
                        userId,
                        actor.activeRoleCode(),
                        actor.parentSuperAdminSwitch(),
                        null);
        if (userMenus.isEmpty()) {
            log.warn(
                    "用户没有分配菜单，userId={}, tenantId={}", userId, actor.tenantId().value());
            return new ArrayList<>();
        }

        // 3. 建树
        List<MenuBO> tree = buildMenuTree(userMenus);

        // 4. 写入缓存
        routeMenuCache.put(cacheKey, tree);
        log.info("路由菜单已缓存，cacheKeyPresent: {}", cacheKey != null);
        return tree;
    }

    private String buildRouteMenuCacheKey(ActorContext actor, Long userId) {
        return userId
                + ":"
                + actor.tenantId().value()
                + ":"
                + actor.activeRoleId()
                + ":"
                + actor.activeRoleCode()
                + ":"
                + actor.parentSuperAdminSwitch();
    }

    /** 清除指定用户的路由菜单缓存 */
    public void evictRouteMenuCache(Long userId) {
        if (userId != null) {
            routeMenuCache.asMap().keySet().removeIf(key -> key.startsWith(userId + ":"));
            log.debug("路由菜单缓存已清除，userIdPresent: {}", userId != null);
        }
    }

    /** 清除所有用户的路由菜单缓存（菜单增删改后调用） */
    public void evictAllRouteMenuCache() {
        routeMenuCache.invalidateAll();
        log.info("全部路由菜单缓存已清除（菜单结构变更）");
    }

    private boolean isSupportedMenuType(MenuBO menuBO) {
        if (menuBO == null || menuBO.getType() == null) {
            return false;
        }
        return SUPPORTED_MENU_TYPES.contains(menuBO.getType().trim().toUpperCase(Locale.ROOT));
    }

    /**
     * 分页查询当前租户菜单，可按名称、编码、类型与状态过滤。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @param name 名称过滤条件，可为空
     * @param code 编码过滤条件，可为空
     * @param type 菜单类型过滤条件，可为空
     * @param status 状态过滤条件，可为空
     * @return 当前页菜单及符合条件的总数
     */
    @Override
    public PageData<MenuVO> getMenuPage(
            ActorContext actor,
            Number pageNo,
            Number pageSize,
            String name,
            String code,
            String type,
            Integer status) {
        actor = requireActor(actor);
        var page =
                menuRepository.selectPage(
                        actor.tenantId(),
                        PageQuery.normalizePageNumOrNull(pageNo),
                        PageQuery.normalizePageSizeOrNull(pageSize),
                        name,
                        code,
                        type,
                        status);
        return new PageData<>(
                MapstructUtils.convert(page.getItems(), MenuVO.class), page.getTotal());
    }

    private void normalizeMenuType(MenuBO menuBO) {
        menuBO.setType(menuBO.getType().trim().toUpperCase(Locale.ROOT));
    }

    private boolean isParentChainValid(ActorContext actor, Long menuId, Long parentId) {
        Set<Long> visited = new HashSet<>();
        Long currentId = parentId;
        while (currentId != null) {
            if (Objects.equals(currentId, menuId) || !visited.add(currentId)) {
                return false;
            }
            MenuBO parent = menuRepository.selectById(actor.tenantId(), currentId);
            if (parent == null || !Objects.equals(actor.tenantId().value(), parent.getTenantId())) {
                return false;
            }
            currentId = parent.getParentId();
        }
        return true;
    }

    private ActorContext requireActor(ActorContext actor) {
        if (actor == null) throw new IllegalArgumentException("actor context is required");
        return actor;
    }
}

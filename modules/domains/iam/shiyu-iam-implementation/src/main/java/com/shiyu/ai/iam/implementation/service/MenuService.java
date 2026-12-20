package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.request.MenuRequest;
import com.shiyu.ai.iam.implementation.vo.MenuVO;
import com.shiyu.ai.iam.implementation.vo.RouteMenuVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 菜单服务：actor 当前租户内菜单目录的树形/分页查询与增删改，
 * 以及当前用户按角色授权可见的路由菜单（本地缓存 5 分钟，菜单结构或授权变更后失效）。
 * 角色与菜单的授权关系写入归 RoleService，本服务只读授权结果。
 */
public interface MenuService {
    /**
     * 当前用户在 actor 当前租户、当前角色下被授权的菜单，建树后转为前端路由结构；
     * 父租户超级管理员切换进入子租户时按委派角色取菜单。结果按用户/租户/角色组合缓存。
     *
     * @param actor 操作者上下文，含当前用户、租户与当前角色
     * @return 路由菜单树，无授权菜单时为空列表
     */
    List<RouteMenuVO> routeMenusView(ActorContext actor);

    /**
     * actor 当前租户的全部菜单建树，不按当前用户授权过滤，供菜单管理与授权勾选使用。
     *
     * @param actor 操作者上下文，取其当前租户
     * @return 全部菜单树
     */
    List<MenuVO> allTreeView(ActorContext actor);

    /**
     * actor 当前租户的根菜单（parentId 为空）列表，按排序值、id 升序，不展开子级。
     *
     * @param actor 操作者上下文，取其当前租户
     * @return 根菜单列表
     */
    List<RouteMenuVO> menuRootsView(ActorContext actor);

    /**
     * 查询指定父菜单的直接子菜单，不递归展开更深层级。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param parentId 父菜单 id
     * @return 直接子菜单列表
     */
    List<RouteMenuVO> childrenView(ActorContext actor, Long parentId);

    /**
     * 权限树：按当前用户在当前租户与当前角色下的菜单授权过滤后转路由结构，
     * 与路由菜单同一口径；treeView 才是未过滤的全量管理视图。
     *
     * @param actor 操作者上下文，提供用户、租户与当前角色
     * @return 当前角色可见菜单的路由结构树，无授权时为空集合
     */
    List<RouteMenuVO> permissionsView(ActorContext actor);

    /**
     * actor 当前租户的全部菜单建树后转路由结构，不按当前用户授权过滤。
     *
     * @param actor 操作者上下文，取其当前租户
     * @return 全部菜单的路由结构树
     */
    List<RouteMenuVO> treeView(ActorContext actor);

    /**
     * 在 actor 当前租户下新建菜单，归属租户以 actor 当前租户为准，落库后清空全部
     * 用户的路由菜单缓存。类型须为 CATALOG / MENU / LINK / EMBEDDED（不区分
     * 大小写，落库规范为大写），父菜单链须全部属于当前租户且无环；类型不支持或
     * 父级链无效时返回 false 且不落库。
     *
     * @param actor 操作者上下文，新菜单归属其当前租户
     * @param request 菜单名称、编码、类型、父菜单、路径、组件、图标、排序等字段
     *
     * @return 是否创建成功
     */
    boolean createMenu(ActorContext actor, MenuRequest request);

    /**
     * 更新 actor 当前租户内的菜单，归属租户强制为当前租户，更新成功后清空全部
     * 用户的路由菜单缓存。类型与父级链校验同新建，且父级链不得包含菜单自身；
     * 菜单不存在、类型不支持或父级链无效时返回 false。
     *
     * @param actor 操作者上下文，限定可更新的租户范围
     * @param id 待更新菜单 id
     * @param request 更新后的菜单名称、编码、类型、父菜单、路径、组件、图标、排序等字段
     *
     * @return 是否更新成功
     */
    boolean updateMenu(ActorContext actor, Long id, MenuRequest request);

    /**
     * 分页查询 actor 当前租户的菜单，可按名称、编码、类型、状态筛选。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @param name 菜单名称筛选条件，空表示不按名称过滤
     * @param code 菜单编码筛选条件，空表示不按编码过滤
     * @param type 菜单类型筛选条件，空表示不按类型过滤
     * @param status 菜单状态筛选条件，null 表示不按状态过滤
     * @return 当前页菜单与筛选后总数
     */
    PageData<MenuVO> getMenuPage(
            ActorContext actor,
            Number pageNo,
            Number pageSize,
            String name,
            String code,
            String type,
            Integer status);

    /**
     * 删除 actor 当前租户内的菜单，删除成功后清空全部用户的路由菜单缓存；
     * 本方法不校验子菜单与角色授权关联。菜单不存在或不属于当前租户时返回 false。
     *
     * @param actor 操作者上下文，限定可删除的租户范围
     * @param id 待删除菜单 id
     *
     * @return 是否删除成功
     */
    boolean deleteMenu(ActorContext actor, Long id);

    /**
     * 判断菜单名称在 actor 当前租户内是否已被占用，供新建/编辑时查重。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param name 待检查的菜单名称
     * @param id 编辑时排除的菜单自身 id，新建时传 null
     *
     * @return 名称已被其他菜单占用时为 true
     */
    boolean isMenuNameExists(ActorContext actor, String name, Long id);

    /**
     * 判断菜单路径在 actor 当前租户内是否已被占用，供新建/编辑时查重。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param path 待检查的菜单路径
     * @param id 编辑时排除的菜单自身 id，新建时传 null
     * @return 路径已被其他菜单占用时为 true
     */
    boolean isMenuPathExists(ActorContext actor, String path, Long id);

    /**
     * 清除指定用户在所有租户/角色组合下的路由菜单缓存，
     * 在其角色、租户切换或授权变更后调用，下次查询时重建；userId 为 null 时不做任何事。
     *
     * @param userId 目标用户 id
     */
    void evictRouteMenuCache(Long userId);

    /**
     * 清除全部用户的路由菜单缓存，在菜单结构或角色菜单授权变更后调用，下次查询时逐个重建。
     */
    void evictAllRouteMenuCache();
}

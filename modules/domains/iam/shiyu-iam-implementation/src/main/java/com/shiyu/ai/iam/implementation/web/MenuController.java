package com.shiyu.ai.iam.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.request.MenuPageRequest;
import com.shiyu.ai.iam.implementation.request.MenuRequest;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.vo.MenuVO;
import com.shiyu.ai.iam.implementation.vo.RouteMenuVO;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 菜单管理端点，前缀 {@code /api/iam/menus}：当前用户可见的路由菜单、系统菜单列表与分页、菜单根节点/子节点/权限树/全量树查询，以及菜单的新增、修改与删除。
 */
@Slf4j
@Tag(name = "Menu", description = "Menu")
@RestController
@RequestMapping("/api/iam/menus")
public class MenuController {

    /**
     * 菜单服务，构建用户可见菜单树。
     */
    private final MenuService menuService;

    /**
     * 注入菜单服务，承接路由菜单拼装、菜单树查询与菜单增删改。
     *
     * @param menuService 菜单查询与增删改服务
     */
    public MenuController(MenuService menuService) {
        this.menuService = menuService;
    }

    /**
     * GET {@code /all}：返回当前登录用户可见的全部路由菜单，供前端生成路由；未标注权限码，以当前登录上下文为准。
     *
     * @return 路由菜单列表；查询异常时返回失败
     */
    @Operation(summary = "Get All Menus")
    @GetMapping("/all")
    public Result<List<RouteMenuVO>> getAllMenus() {
        log.info("getAllMenus");
        try {
            return Result.success(
                    menuService.routeMenusView(ActorContextHttpAdapter.currentActor()));
        } catch (Exception e) {
            log.error("操作失败", e);
            return Result.fail("操作失败");
        }
    }

    /**
     * GET {@code /list}：返回系统全部菜单组成的树，供菜单管理界面展示（需 {@code system:menu:list} 权限）。
     *
     * @return 菜单树列表
     */
    @Operation(summary = "Get System Menu List")
    @SaCheckPermission("system:menu:list")
    @GetMapping("/list")
    public Result<List<MenuVO>> getSystemMenuList() {
        return Result.success(menuService.allTreeView(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * GET {@code /api/iam/menus}：分页查询菜单（需 {@code system:menu:list} 权限）。
     *
     * @param request 分页参数及名称、编码、类型、状态过滤条件
     * @return 菜单分页数据
     */
    @Operation(summary = "Get System Menu Page")
    @SaCheckPermission("system:menu:list")
    @GetMapping
    public Result<PageData<MenuVO>> getMenuPage(@Valid MenuPageRequest request) {
        return Result.success(
                menuService.getMenuPage(
                        ActorContextHttpAdapter.currentActor(),
                        request.getPageNum(),
                        request.getPageSize(),
                        request.getName(),
                        request.getCode(),
                        request.getType(),
                        request.getStatus()));
    }

    /**
     * GET {@code /roots}：列出菜单树的根节点（需 {@code system:menu:list} 权限）。
     *
     * @return 根菜单路由列表
     */
    @Operation(summary = "Get Menu Roots")
    @SaCheckPermission("system:menu:list")
    @GetMapping("/roots")
    public Result<List<RouteMenuVO>> getMenuRoots() {
        return Result.success(menuService.menuRootsView(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * GET {@code /children}：列出指定父菜单下的子菜单（需 {@code system:menu:list} 权限）。
     *
     * @param parentId 父菜单 id
     * @return 子菜单路由列表
     */
    @Operation(summary = "Get Menu Children")
    @SaCheckPermission("system:menu:list")
    @GetMapping("/children")
    public Result<List<RouteMenuVO>> getMenuChildren(@RequestParam Long parentId) {
        return Result.success(
                menuService.childrenView(ActorContextHttpAdapter.currentActor(), parentId));
    }

    /**
     * GET {@code /permissions}：返回当前用户当前角色授权范围内的菜单权限树（需 {@code system:menu:list} 权限）；全量勾选树走 {@code /tree}。
     *
     * @return 菜单权限树路由列表
     */
    @Operation(summary = "Get Menu Permissions Tree")
    @SaCheckPermission("system:menu:list")
    @GetMapping("/permissions")
    public Result<List<RouteMenuVO>> getMenuPermissionsTree() {
        return Result.success(menuService.permissionsView(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * GET {@code /tree}：返回全部菜单组成的路由树（需 {@code system:menu:list} 权限）。
     *
     * @return 全量菜单路由树
     */
    @Operation(summary = "Get All Tree")
    @SaCheckPermission("system:menu:list")
    @GetMapping("/tree")
    public Result<List<RouteMenuVO>> getAllTree() {
        return Result.success(menuService.treeView(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * DELETE {@code /{id}}：删除指定菜单（需 {@code system:menu:delete} 权限）。
     *
     * @param id 待删除的菜单 id
     * @return 成功返回空数据；删除未生效时返回失败
     */
    @Operation(summary = "Delete Menu")
    @SaCheckPermission("system:menu:delete")
    @DeleteMapping("/{id}")
    public Result<Void> deleteMenu(@PathVariable Long id) {
        return menuService.deleteMenu(ActorContextHttpAdapter.currentActor(), id)
                ? Result.success()
                : Result.fail("delete fail");
    }

    /**
     * POST {@code /api/iam/menus}：新建菜单（需 {@code system:menu:create} 权限）。
     *
     * @param request 菜单内容，含名称、编码、类型、父菜单、路径、组件、图标、是否显示、状态与排序
     * @return 成功返回空数据；创建未生效时返回失败
     */
    @Operation(summary = "Create Menu")
    @SaCheckPermission("system:menu:create")
    @PostMapping
    public Result<Void> createMenu(@Valid @RequestBody MenuRequest request) {
        return menuService.createMenu(ActorContextHttpAdapter.currentActor(), request)
                ? Result.success()
                : Result.fail("create fail");
    }

    /**
     * PUT {@code /{id}}：修改已有菜单（需 {@code system:menu:update} 权限）。
     *
     * @param id 待修改的菜单 id
     * @param request 修改内容，含名称、编码、类型、父菜单、路径、组件、图标、是否显示、状态与排序
     * @return 成功返回空数据；修改未生效时返回失败
     */
    @Operation(summary = "Update Menu")
    @SaCheckPermission("system:menu:update")
    @PutMapping("/{id}")
    public Result<Void> updateMenu(
            @PathVariable Long id, @Valid @RequestBody MenuRequest request) {
        return menuService.updateMenu(ActorContextHttpAdapter.currentActor(), id, request)
                ? Result.success()
                : Result.fail("update fail");
    }

    /**
     * {@code isMenuNameExists} 校验当前操作的输入或状态是否满足约束。
     *
     * @param name 名称
     * @param id 标识
     *
     * @return 返回当前操作产生的结果。
     */
    @Operation(summary = "Is Menu Name Exists")
    @SaCheckPermission("system:menu:list")
    @GetMapping("/name-exists")
    public Result<Boolean> isMenuNameExists(
            @RequestParam String name, @RequestParam(required = false) Long id) {
        return Result.success(
                menuService.isMenuNameExists(ActorContextHttpAdapter.currentActor(), name, id));
    }

    /**
     * {@code isMenuPathExists} 校验当前操作的输入或状态是否满足约束。
     *
     * @param path 路径
     * @param id 标识
     *
     * @return 返回当前操作产生的结果。
     */
    @Operation(summary = "Is Menu Path Exists")
    @SaCheckPermission("system:menu:list")
    @GetMapping("/path-exists")
    public Result<Boolean> isMenuPathExists(
            @RequestParam String path, @RequestParam(required = false) Long id) {
        return Result.success(
                menuService.isMenuPathExists(ActorContextHttpAdapter.currentActor(), path, id));
    }
}

package com.shiyu.ai.iam.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.request.AssignUserRolesRequest;
import com.shiyu.ai.iam.implementation.request.RolePageRequest;
import com.shiyu.ai.iam.implementation.request.RoleRequest;
import com.shiyu.ai.iam.implementation.service.RoleService;
import com.shiyu.ai.iam.implementation.vo.RoleVO;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 角色管理端点，前缀 {@code /api/iam/roles}：角色分页、全量与详情查询，角色新增、修改与删除，角色菜单授权整体替换，以及把用户加入或移出角色；查询与授权均按租户作用域限定。
 */
@RestController
@RequestMapping("/api/iam/roles")
@RequiredArgsConstructor
public class RoleController {
    /**
     * 角色服务，表示当前对象中的对应属性。
     */
    private final RoleService roleService;

    /**
     * GET {@code /api/iam/roles}：分页查询角色（需 {@code system:role:list} 权限）。
     *
     * @param r 分页参数及角色名称 {@code name} 过滤条件
     * @return 角色分页数据
     */
    @SaCheckPermission("system:role:list")
    @GetMapping
    public Result<PageData<RoleVO>> getRoleList(@Valid RolePageRequest r) {
        return Result.success(
                roleService.getRoleList(
                        ActorContextHttpAdapter.currentActor(),
                        r.getPageNum(),
                        r.getPageSize(),
                        r.getName()));
    }

    /**
     * GET {@code /all}：列出指定租户下的全部角色，可按状态过滤（需 {@code system:role:list} 权限）。
     *
     * @param status 角色状态过滤条件，可不传
     * @param tenantId 租户 id，限定角色所属作用域
     * @return 角色列表；无匹配时为空列表
     */
    @SaCheckPermission("system:role:list")
    @GetMapping("/all")
    public Result<List<RoleVO>> getAllRoles(
            @RequestParam(required = false) String status, @RequestParam Long tenantId) {
        return Result.success(
                roleService.allRolesView(
                        ActorContextHttpAdapter.currentActor(), status, tenantId(tenantId)));
    }

    /**
     * GET {@code /{id}}：查询指定租户下单个角色的详情（需 {@code system:role:list} 权限）。
     *
     * @param id 角色 id
     * @param tenantId 租户 id，限定角色所属作用域
     * @return 角色详情；角色不存在时返回失败
     */
    @SaCheckPermission("system:role:list")
    @GetMapping("/{id}")
    public Result<RoleVO> getRoleDetail(
            @PathVariable Long id, @RequestParam Long tenantId) {
        var v =
                roleService.detailView(
                        ActorContextHttpAdapter.currentActor(), id, tenantId(tenantId));
        return v == null ? Result.fail("角色不存在") : Result.success(v);
    }

    /**
     * POST {@code /api/iam/roles}：新建角色（需 {@code system:role:create} 权限）。
     *
     * @param r 角色内容，含编码、所属租户、名称、状态、备注与权限 id 列表
     * @return 成功返回空数据；新增未生效时返回失败
     */
    @SaCheckPermission("system:role:create")
    @PostMapping
    public Result<Void> createRole(@Valid @RequestBody RoleRequest r) {
        return roleService.createRole(ActorContextHttpAdapter.currentActor(), r)
                ? Result.success()
                : Result.fail("新增失败");
    }

    /**
     * PUT {@code /{id}}：修改已有角色（需 {@code system:role:update} 权限）。
     *
     * @param id 待修改的角色 id
     * @param r 修改内容，含编码、所属租户、名称、状态、备注与权限 id 列表
     * @return 成功返回空数据；角色不存在时返回失败
     */
    @SaCheckPermission("system:role:update")
    @PutMapping("/{id}")
    public Result<Void> updateRole(
            @PathVariable Long id, @Valid @RequestBody RoleRequest r) {
        return roleService.updateRole(ActorContextHttpAdapter.currentActor(), id, r)
                ? Result.success()
                : Result.fail("角色不存在");
    }

    /**
     * POST {@code /menus/replace}：整体替换角色在指定租户下被授权的菜单集合（需 {@code system:role:assign} 权限）。
     *
     * @param id 角色 id
     * @param tenantId 租户 id，限定角色所属作用域
     * @param menuIds 替换后的完整菜单 id 列表
     * @return 成功返回空数据；授权未生效时返回失败
     */
    @SaCheckPermission("system:role:assign")
    @PostMapping("/menus/replace")
    public Result<Void> replaceRoleMenus(
            @RequestParam Long id, @RequestParam Long tenantId, @RequestBody List<Long> menuIds) {
        return roleService.replaceRoleMenus(
                        ActorContextHttpAdapter.currentActor(), id, tenantId(tenantId), menuIds)
                ? Result.success()
                : Result.fail("授权失败");
    }

    /**
     * DELETE {@code /{id}}：删除指定角色（需 {@code system:role:delete} 权限）。
     *
     * @param id 待删除的角色 id
     * @return 成功返回空数据；角色不存在时返回失败
     */
    @SaCheckPermission("system:role:delete")
    @DeleteMapping("/{id}")
    public Result<Void> deleteRole(@PathVariable Long id) {
        return roleService.deleteRole(ActorContextHttpAdapter.currentActor(), id)
                ? Result.success()
                : Result.fail("角色不存在");
    }

    /**
     * POST {@code /users/remove}：把一批用户移出指定租户下的该角色（需 {@code system:role:assign} 权限）。
     *
     * @param id 角色 id
     * @param r 含租户 id 与待移出的用户 id 列表
     * @return 成功返回空数据；取消分配未生效时返回失败
     */
    @SaCheckPermission("system:role:assign")
    @PostMapping("/users/remove")
    public Result<Void> removeUserRoles(
            @RequestParam Long id, @Valid @RequestBody AssignUserRolesRequest r) {
        return roleService.removeUserRoles(
                        ActorContextHttpAdapter.currentActor(),
                        id,
                        tenantId(r.getTenantId()),
                        r.getUserIds())
                ? Result.success()
                : Result.fail("取消分配失败");
    }

    /**
     * POST {@code /users/add}：把一批用户加入指定租户下的该角色（需 {@code system:role:assign} 权限）。
     *
     * @param id 角色 id
     * @param r 含租户 id 与待加入的用户 id 列表
     * @return 成功返回空数据；分配未生效时返回失败
     */
    @SaCheckPermission("system:role:assign")
    @PostMapping("/users/add")
    public Result<Void> assignUserRoles(
            @RequestParam Long id, @Valid @RequestBody AssignUserRolesRequest r) {
        return roleService.assignUserRoles(
                        ActorContextHttpAdapter.currentActor(),
                        id,
                        tenantId(r.getTenantId()),
                        r.getUserIds())
                ? Result.success()
                : Result.fail("分配失败");
    }

    private static TenantId tenantId(Long value) {
        return value == null ? null : new TenantId(value);
    }
}

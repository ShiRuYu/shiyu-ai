package com.shiyu.ai.iam.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.api.request.AuthCodeRequest;
import com.shiyu.ai.iam.implementation.api.response.AuthCodeResponse;
import com.shiyu.ai.iam.implementation.request.AuthCodePageRequest;
import com.shiyu.ai.iam.implementation.service.AuthCodeService;
import com.shiyu.ai.iam.implementation.vo.AuthCodeOptionVO;
import com.shiyu.ai.kernel.context.TenantId;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 权限码管理与角色授权端点，前缀 {@code /api/iam/auth-codes}：维护权限码，并按租户作用域为角色授予、整体替换或撤销权限码。
 */
@Tag(name = "Auth Code", description = "Auth Code")
@RestController
@RequestMapping("/api/iam/auth-codes")
@RequiredArgsConstructor
public class AuthCodeController {

    /**
     * 服务，表示当前对象中的对应属性。
     */
    private final AuthCodeService service;

    /**
     * GET {@code /roles/list}：列出某角色在指定租户下已授予的权限码字符串（需 {@code system:role:list} 权限）。
     *
     * @param roleId 角色 id
     * @param tenantId 租户 id，限定角色所属作用域
     * @return 权限码字符串列表
     */
    @Operation(summary = "List role auth codes")
    @SaCheckPermission("system:role:list")
    @GetMapping("/roles/list")
    public Result<List<String>> listRoleAuthCodes(
            @RequestParam Long roleId, @RequestParam Long tenantId) {
        return Result.success(
                service.listRoleAuthCodes(
                        ActorContextHttpAdapter.currentActor(), roleId, new TenantId(tenantId)));
    }

    /**
     * GET {@code /options}：列出全部可选权限码，供授权界面勾选（需 {@code system:auth-code:list} 权限）。
     *
     * @return 权限码选项列表，含 id、名称、编码、模块、资源、动作与状态
     */
    @Operation(summary = "Auth code options")
    @SaCheckPermission("system:auth-code:list")
    @GetMapping("/options")
    public Result<List<AuthCodeOptionVO>> options() {
        return Result.success(service.options(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * POST {@code /api/iam/auth-codes}：新建权限码（需 {@code system:auth-code:create} 权限）。
     *
     * @param authCode 新建内容，含权限码编码 {@code code} 与名称 {@code name}
     * @return 新建后的权限码，含 id、编码、名称与状态
     */
    @Operation(summary = "Create Auth Code")
    @SaCheckPermission("system:auth-code:create")
    @PostMapping
    public Result<AuthCodeResponse> create(@RequestBody AuthCodeRequest authCode) {
        return Result.success(service.create(ActorContextHttpAdapter.currentActor(), authCode));
    }

    /**
     * PUT {@code /{id}}：修改已有权限码的编码与名称（需 {@code system:auth-code:update} 权限）。
     *
     * @param id 待修改的权限码 id
     * @param authCode 修改内容，含编码 {@code code} 与名称 {@code name}
     * @return 成功返回空数据；权限码不存在时返回失败
     */
    @Operation(summary = "Update Auth Code")
    @SaCheckPermission("system:auth-code:update")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody AuthCodeRequest authCode) {
        return service.update(ActorContextHttpAdapter.currentActor(), id, authCode)
                ? Result.success()
                : Result.fail("权限码不存在");
    }

    /**
     * DELETE {@code /{id}}：删除指定权限码（需 {@code system:auth-code:delete} 权限）。
     *
     * @param id 待删除的权限码 id
     * @return 成功返回空数据；权限码不存在时返回失败
     */
    @Operation(summary = "Delete Auth Code")
    @SaCheckPermission("system:auth-code:delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        return service.delete(ActorContextHttpAdapter.currentActor(), id)
                ? Result.success()
                : Result.fail("权限码不存在");
    }

    /**
     * POST {@code /roles/grant}：按权限码 id 批量为角色授予权限码（需 {@code system:role:assign} 权限）。
     *
     * @param roleId 被授权的角色 id
     * @param tenantId 租户 id，限定角色所属作用域
     * @param authCodeIds 待授予的权限码 id 列表
     * @return 成功返回空数据；角色、作用域或权限码参数无效时返回失败
     */
    @Operation(summary = "Grant role auth codes")
    @SaCheckPermission("system:role:assign")
    @PostMapping("/roles/grant")
    public Result<Void> grant(
            @RequestParam Long roleId,
            @RequestParam Long tenantId,
            @RequestBody List<Long> authCodeIds) {
        return service.grant(
                        ActorContextHttpAdapter.currentActor(),
                        roleId,
                        new TenantId(tenantId),
                        authCodeIds)
                ? Result.success()
                : Result.fail("角色、作用域或权限码参数无效");
    }

    /**
     * POST {@code /roles/replace}：按权限码字符串整体替换角色在指定租户下的权限码集合（需 {@code system:role:assign} 权限）。
     *
     * @param roleId 被授权的角色 id
     * @param tenantId 租户 id，限定角色所属作用域
     * @param authCodes 替换后的完整权限码字符串列表
     * @return 成功返回空数据；角色不属于该租户作用域时返回失败
     */
    @Operation(summary = "Replace role auth codes")
    @SaCheckPermission("system:role:assign")
    @PostMapping("/roles/replace")
    public Result<Void> replace(
            @RequestParam Long roleId,
            @RequestParam Long tenantId,
            @RequestBody List<String> authCodes) {
        return service.replace(
                        ActorContextHttpAdapter.currentActor(),
                        roleId,
                        new TenantId(tenantId),
                        authCodes)
                ? Result.success()
                : Result.fail("角色不属于当前租户作用域");
    }

    /**
     * POST {@code /roles/revoke}：撤销角色在指定租户下的单个权限码（需 {@code system:role:assign} 权限）。
     *
     * @param roleId 角色 id
     * @param tenantId 租户 id，限定角色所属作用域
     * @param authCodeId 待撤销的权限码 id
     * @return 成功返回空数据；角色不属于该租户作用域时返回失败
     */
    @Operation(summary = "Revoke role auth code")
    @SaCheckPermission("system:role:assign")
    @PostMapping("/roles/revoke")
    public Result<Void> revoke(
            @RequestParam Long roleId, @RequestParam Long tenantId, @RequestParam Long authCodeId) {
        return service.revoke(
                        ActorContextHttpAdapter.currentActor(),
                        roleId,
                        new TenantId(tenantId),
                        authCodeId)
                ? Result.success()
                : Result.fail("角色不属于当前租户作用域");
    }

    /**
     * GET {@code /api/iam/auth-codes}：分页查询权限码（需 {@code system:auth-code:list} 权限）。
     *
     * @param request 分页参数及编码 {@code code}、名称 {@code name} 过滤条件
     * @return 权限码分页数据
     */
    @Operation(summary = "Page Auth Codes")
    @SaCheckPermission("system:auth-code:list")
    @GetMapping
    public Result<PageData<AuthCodeOptionVO>> page(AuthCodePageRequest request) {
        return Result.success(service.page(ActorContextHttpAdapter.currentActor(), request));
    }
}

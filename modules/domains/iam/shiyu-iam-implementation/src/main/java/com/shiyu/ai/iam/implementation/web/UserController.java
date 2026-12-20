package com.shiyu.ai.iam.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.request.*;
import com.shiyu.ai.iam.implementation.service.AuthService;
import com.shiyu.ai.iam.implementation.service.UserService;
import com.shiyu.ai.iam.implementation.vo.UserTenantAssignmentVO;
import com.shiyu.ai.iam.implementation.vo.UserVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 用户管理端点，前缀 {@code /api/iam/users}：当前登录用户信息、用户分页查询、新增、修改与删除，用户租户-角色分配的查询与整体替换，以及管理员重置密码与修改密码；管理类端点需对应的 {@code system:user:*} 权限码。
 */
@RestController
@RequestMapping("/api/iam/users")
@RequiredArgsConstructor
public class UserController {
    /**
     * 用户服务，用户 CRUD、密码与角色绑定。
     */
    private final UserService userService;
    /**
     * 认证服务门面，委托各认证/身份/会话用例。
     */
    private final AuthService authService;

    /**
     * GET {@code /detail}：返回当前登录用户的详情，并附其可访问租户、当前租户、主租户与切换模式；未标注权限码，以当前登录上下文识别用户。
     *
     * @return 当前用户详情；用户不存在时返回失败
     */
    @GetMapping("/detail")
    public Result<UserVO> getUserInfo() {
        var actor = ActorContextHttpAdapter.currentActor();
        long id = actor.userId().value();
        UserVO v = userService.detailView(actor, id);
        if (v == null) return Result.fail("用户不存在");
        v.setTenants(authService.getUserTenants(actor, id));
        v.setCurrentTenantId(actor.tenantId().value());
        if (ActorContextHttpAdapter.homeTenantId() != null)
            v.setHomeTenantId(ActorContextHttpAdapter.homeTenantId());
        if (ActorContextHttpAdapter.switchMode() != null)
            v.setSwitchMode(ActorContextHttpAdapter.switchMode());
        return Result.success(v);
    }

    /**
     * GET {@code /api/iam/users}：分页查询用户（需 {@code system:user:list} 权限）。
     *
     * @param r 分页参数及用户名 {@code username} 过滤条件
     * @return 用户分页数据
     */
    @SaCheckPermission("system:user:list")
    @GetMapping
    public Result<PageData<UserVO>> getUserList(@Valid UserPageRequest r) {
        return Result.success(
                userService.getUserList(
                        ActorContextHttpAdapter.currentActor(),
                        r.getUsername(),
                        r.getPageNum(),
                        r.getPageSize()));
    }

    /**
     * POST {@code /api/iam/users}：新建用户并绑定其角色与租户（需 {@code system:user:create} 权限）。
     *
     * @param r 用户内容，含用户名、初始密码、昵称、邮箱、手机号、状态、角色 id 数组与租户 id
     * @return 创建结果；密码强度等校验不通过时返回具体失败原因
     */
    @SaCheckPermission("system:user:create")
    @PostMapping
    public Result<Map<String, Object>> createUser(@Valid @RequestBody UserRequest r) {
        try {
            return Result.success(
                    userService.createUser(
                            ActorContextHttpAdapter.currentActor(),
                            r,
                            r.getRoleIds(),
                            r.getTenantId()));
        } catch (IllegalArgumentException e) {
            // 密码强度不足等校验失败直接返回具体原因。
            return Result.fail(e.getMessage());
        }
    }

    /**
     * PUT {@code /{id}}：修改已有用户及其角色、租户绑定（需 {@code system:user:update} 权限）。
     *
     * @param userId 待修改的用户 id（路径参数 {@code id}）
     * @param r 修改内容，含昵称、邮箱、手机号、状态、角色 id 数组与租户 id
     * @return 成功返回空数据；用户不存在或密码强度等校验不通过时返回失败
     */
    @SaCheckPermission("system:user:update")
    @PutMapping("/{id}")
    public Result<Void> updateUser(
            @PathVariable("id") Long userId, @Valid @RequestBody UserRequest r) {
        try {
            return userService.updateUser(
                            ActorContextHttpAdapter.currentActor(),
                            userId,
                            r,
                            r.getRoleIds(),
                            r.getTenantId())
                    ? Result.success()
                    : Result.fail("用户不存在");
        } catch (IllegalArgumentException e) {
            // 密码强度不足等校验失败直接返回具体原因。
            return Result.fail(e.getMessage());
        }
    }

    /**
     * GET {@code /tenant-assignments}：列出某用户在各租户下的角色分配（需 {@code system:user:list} 权限）。
     *
     * @param userId 被查询的用户 id
     * @return 租户-角色分配列表，含租户与角色的名称、编码
     */
    @SaCheckPermission("system:user:list")
    @GetMapping("/tenant-assignments")
    public Result<List<UserTenantAssignmentVO>> getTenantAssignments(@RequestParam Long userId) {
        return Result.success(
                userService.getTenantAssignments(ActorContextHttpAdapter.currentActor(), userId));
    }

    /**
     * POST {@code /tenant-assignments/replace}：整体替换某用户的租户-角色分配（需 {@code system:user:update} 权限）。
     *
     * @param userId 被调整的用户 id
     * @param a 替换后的完整分配列表，每项含租户 id 与角色 id
     * @return 成功返回空数据；分配未生效时返回失败
     */
    @SaCheckPermission("system:user:update")
    @PostMapping("/tenant-assignments/replace")
    public Result<Void> replaceTenantAssignments(
            @RequestParam Long userId, @RequestBody List<UserTenantRoleRequest> a) {
        return userService.replaceTenantAssignments(
                        ActorContextHttpAdapter.currentActor(), userId, a)
                ? Result.success()
                : Result.fail("租户分配失败");
    }

    /**
     * DELETE {@code /{id}}：删除指定用户（需 {@code system:user:delete} 权限）。
     *
     * @param userId 待删除的用户 id（路径参数 {@code id}）
     * @return 成功返回空数据；用户不存在时返回失败
     */
    @SaCheckPermission("system:user:delete")
    @DeleteMapping("/{id}")
    public Result<Void> deleteUser(@PathVariable("id") Long userId) {
        return userService.deleteUser(ActorContextHttpAdapter.currentActor(), userId)
                ? Result.success()
                : Result.fail("用户不存在");
    }

    /**
     * 管理员重置指定用户的登录密码（需 system:user:password 权限）。
     *
     * <p>请求体未带新密码时自动生成随机强密码；带密码时先过强度校验。
     * 成功后一次性明文密码只在本次响应返回，之后无法再查看。
     *
     * @param userId 被重置密码的用户 id
     * @param r 重置请求，password 为空表示自动生成随机密码
     * @return 成功时 data 含一次性明文密码（键 password）；用户不存在或无权管理
     *     该用户时返回失败，密码强度不足时失败原因为具体校验信息
     */
    @SaCheckPermission("system:user:password")
    @PostMapping("/password/reset")
    public Result<Map<String, String>> resetPassword(
            @RequestParam Long userId, @Valid @RequestBody ResetPasswordRequest r) {
        try {
            String plainPassword =
                    userService.resetUserPassword(
                            ActorContextHttpAdapter.currentActor(), userId, r.getPassword());
            if (plainPassword == null) {
                return Result.fail("用户不存在");
            }
            // 一次性明文密码只当次返回，关闭后无法再次查看。
            return Result.success(Map.of("password", plainPassword));
        } catch (IllegalArgumentException e) {
            // 密码强度不足等校验失败直接返回具体原因。
            return Result.fail(e.getMessage());
        }
    }

    /**
     * POST {@code /password/change}：凭旧密码修改登录密码，新密码须通过强度校验；未标注权限码。
     *
     * @param userId 被修改密码的用户 id
     * @param r 含旧密码 {@code oldPassword} 与新密码 {@code newPassword}
     * @return 成功返回空数据；旧密码不符等情形返回失败，强度不足时返回具体校验原因
     */
    @PostMapping("/password/change")
    public Result<Void> changePassword(
            @RequestParam Long userId, @Valid @RequestBody ChangePasswordRequest r) {
        try {
            return userService.changePassword(
                            ActorContextHttpAdapter.currentActor(),
                            userId,
                            r.getOldPassword(),
                            r.getNewPassword())
                    ? Result.success()
                    : Result.fail("密码修改失败");
        } catch (IllegalArgumentException e) {
            // 密码强度不足等校验失败直接返回具体原因。
            return Result.fail(e.getMessage());
        }
    }
}

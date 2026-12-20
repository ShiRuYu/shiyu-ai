package com.shiyu.ai.iam.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.request.TenantPageRequest;
import com.shiyu.ai.iam.implementation.request.TenantRequest;
import com.shiyu.ai.iam.implementation.service.AuthService;
import com.shiyu.ai.iam.implementation.service.TenantService;
import com.shiyu.ai.iam.implementation.vo.TenantVO;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.knowledge.contract.KnowledgeTenantProvisioning;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 租户管理端点，前缀 {@code /api/iam/tenants}：租户全量、分页与详情查询，以及租户新增、修改与删除；新建成功后按租户编码定位新租户并初始化其知识库默认空间。
 */
@RestController
@RequestMapping("/api/iam/tenants")
@RequiredArgsConstructor
public class TenantController {
    /**
     * 租户服务，租户 CRUD 与开通初始化。
     */
    private final TenantService tenantService;
    /**
     * 认证服务门面，委托各认证/身份/会话用例。
     */
    private final AuthService authService;
    /**
     * 知识库租户开通端口，新租户创建时初始化默认知识空间。
     */
    private final KnowledgeTenantProvisioning knowledgeSpaceService;

    /**
     * GET {@code /tree}：列出全部租户（需 {@code system:tenant:list} 权限）。
     *
     * @return 租户列表
     */
    @SaCheckPermission("system:tenant:list")
    @GetMapping("/tree")
    public Result<List<TenantVO>> getAllTenants() {
        return Result.success(tenantService.allTenantsView(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * GET {@code /api/iam/tenants}：分页查询租户（需 {@code system:tenant:list} 权限）。
     *
     * @param r 分页参数及名称、编码、状态过滤条件
     * @return 租户分页数据
     */
    @SaCheckPermission("system:tenant:list")
    @GetMapping
    public Result<PageData<TenantVO>> getTenantPage(@Valid TenantPageRequest r) {
        return Result.success(
                tenantService.getTenantPage(
                        ActorContextHttpAdapter.currentActor(),
                        r.getPageNum(),
                        r.getPageSize(),
                        r.getName(),
                        r.getCode(),
                        r.getStatus()));
    }

    /**
     * GET {@code /{id}}：查询单个租户详情（需 {@code system:tenant:list} 权限）。
     *
     * @param id 租户 id
     * @return 租户详情；租户不存在时返回失败
     */
    @SaCheckPermission("system:tenant:list")
    @GetMapping("/{id}")
    public Result<TenantVO> getTenantById(@PathVariable Long id) {
        var v = tenantService.detailView(ActorContextHttpAdapter.currentActor(), id);
        return v == null ? Result.fail("租户不存在") : Result.success(v);
    }

    /**
     * POST {@code /api/iam/tenants}：新建租户，成功后在新租户作用域内初始化知识库默认空间（需 {@code system:tenant:create} 权限）。
     *
     * @param r 租户内容，含父租户、编码、名称、联系人、域名、状态、授权菜单/权限码及初始管理员信息
     * @return 成功返回空数据；新增未生效时返回失败
     */
    @SaCheckPermission("system:tenant:create")
    @PostMapping
    public Result<Void> createTenant(@Valid @RequestBody TenantRequest r) {
        var actor = ActorContextHttpAdapter.currentActor();
        boolean ok = tenantService.createTenant(actor, r);
        if (ok) {
            var all = tenantService.allTenantsView(actor);
            all.stream()
                    .filter(t -> r.getCode() != null && r.getCode().equals(t.getCode()))
                    .findFirst()
                    .ifPresent(
                            t -> TenantScope.withTenant(new TenantId(t.getId()), () -> {
                                knowledgeSpaceService.initializeTenantDefaults(new TenantId(t.getId()));
                                return null;
                            }));
            return Result.success();
        }
        return Result.fail("新增失败");
    }

    /**
     * PUT {@code /{id}}：修改已有租户（需 {@code system:tenant:update} 权限）。
     *
     * @param id 待修改的租户 id
     * @param r 修改内容，含父租户、编码、名称、联系人、域名、状态与授权信息
     * @return 成功返回空数据；修改未生效时返回失败
     */
    @SaCheckPermission("system:tenant:update")
    @PutMapping("/{id}")
    public Result<Void> updateTenant(@PathVariable Long id, @Valid @RequestBody TenantRequest r) {
        return tenantService.updateTenant(ActorContextHttpAdapter.currentActor(), id, r)
                ? Result.success()
                : Result.fail("修改失败");
    }

    /**
     * DELETE {@code /{id}}：删除指定租户（需 {@code system:tenant:delete} 权限）。
     *
     * @param id 待删除的租户 id
     * @return 成功返回空数据；删除未生效时返回失败
     */
    @SaCheckPermission("system:tenant:delete")
    @DeleteMapping("/{id}")
    public Result<Void> deleteTenant(@PathVariable Long id) {
        return tenantService.deleteTenant(ActorContextHttpAdapter.currentActor(), id)
                ? Result.success()
                : Result.fail("删除失败");
    }
}

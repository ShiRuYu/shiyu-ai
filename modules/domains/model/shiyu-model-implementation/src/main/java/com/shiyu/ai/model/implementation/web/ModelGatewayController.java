package com.shiyu.ai.model.implementation.web;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelRoutePolicy;

import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ProviderHealth;

import com.shiyu.ai.model.implementation.infrastructure.gateway.service.ModelRouter;

import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelProviderCapabilities;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.validation.Valid;

import lombok.Data;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;

/**
 * 模型网关管理接口（/api/model，类级权限 model:admin）：查看供应商能力与健康状态，维护当前租户的模型路由策略并试选路由。
 */
@RestController
@RequestMapping("/api/model")
@SaCheckPermission("model:admin")
public class ModelGatewayController {
    /**
     * 模型路由器，负责策略存取、选型与健康查询。
     */
    private final ModelRouter router;

    /**
     * 注入模型路由器。
     *
     * @param router 模型路由器
     */
    public ModelGatewayController(ModelRouter router) {
        this.router = router;
    }

    /**
     * 列出全部已注册供应商及其能力。
     *
     * @return 供应商能力列表
     */
    @GetMapping("/providers")
    public Result<List<ModelProviderCapabilities>> models() {
        return Result.success(router.models());
    }

    /**
     * 列出当前租户的全部路由策略。
     *
     * @return 路由策略列表
     */
    @GetMapping("/routes")
    public Result<List<ModelRoutePolicy>> routes() {
        return Result.success(router.policies(tenant()));
    }

    /**
     * 新建路由策略：ID 随机生成、租户取当前登录主体，保存后立即生效。
     *
     * @param request 策略名称、有序候选模型、超时、失败回退与 token 上限
     * @return 保存后的路由策略
     */
    @PostMapping("/routes")
    public Result<ModelRoutePolicy> save(@Valid @RequestBody RouteRequest request) {
        ModelRoutePolicy p =
                new ModelRoutePolicy(
                        Ids.hyphenated(),
                        tenant().value(),
                        request.name,
                        request.orderedModels,
                        request.timeoutMs,
                        request.fallbackOnError,
                        request.maxTokens);
        router.savePolicy(p);
        return Result.success(p);
    }

    /**
     * 按策略试选一个满足所需特性的供应商，不真正发起模型调用。
     *
     * @param id 路由策略 ID
     * @param request 所需特性集合，可空，默认只要求 chat
     * @return 选中的供应商能力
     */
    @PostMapping("/routes/{id}/test")
    public Result<ModelProviderCapabilities> test(
            @PathVariable String id, @RequestBody(required = false) TestRequest request) {
        return Result.success(
                router.choose(
                        id, tenant(), request == null ? Set.of("chat") : request.requiredFeatures));
    }

    /**
     * 查询指定供应商模型的健康状态。
     *
     * @param provider 供应商标识
     * @param model 模型名称
     * @return 健康状态
     */
    @GetMapping("/providers/{provider}/{model}/health")
    public Result<ProviderHealth> health(
            @PathVariable String provider, @PathVariable String model) {
        return Result.success(router.health(provider, model));
    }

    /**
     * 以 provider:model 组合 ID 查询健康状态，格式不合法时返回 422。
     *
     * @param id 形如 provider:model 的组合标识
     * @return 健康状态
     */
    @GetMapping("/providers/{id}/health")
    public Result<ProviderHealth> healthById(@PathVariable String id) {
        int separator = id.indexOf(':');
        if (separator <= 0 || separator == id.length() - 1)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "provider id must be provider:model");
        return Result.success(
                router.health(id.substring(0, separator), id.substring(separator + 1)));
    }

    private TenantId tenant() {
        return new TenantId(ActorContextHttpAdapter.tenantId());
    }

    /**
     * 新建路由策略的请求参数，未传字段取默认值：超时 30 秒、失败时回退到下一候选、token 上限 16000。
     */
    @Data
    public static class RouteRequest {
        private String name;
        /**
         * 有序候选模型列表，排在前面的优先选用。
         */
        private List<String> orderedModels;
        /**
         * 单次调用超时，毫秒，默认 30000。
         */
        private int timeoutMs = 30000;
        /**
         * 候选调用失败时是否回退到下一候选，默认 true。
         */
        private boolean fallbackOnError = true;
        /**
         * 策略允许的最大 token 数，默认 16000。
         */
        private long maxTokens = 16000;
    }

    /**
     * 试选路由的请求参数，requiredFeatures 为供应商必须支持的特性，默认只要求 chat。
     */
    @Data
    public static class TestRequest {
        private Set<String> requiredFeatures = Set.of("chat");
    }
}

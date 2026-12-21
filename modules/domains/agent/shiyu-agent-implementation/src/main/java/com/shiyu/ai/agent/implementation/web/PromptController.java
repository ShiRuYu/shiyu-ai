package com.shiyu.ai.agent.implementation.web;

import com.shiyu.ai.agent.implementation.runtime.service.PromptService;
import com.shiyu.ai.agent.implementation.runtime.model.PromptTemplate;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.validation.Valid;

import lombok.Data;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 提示词模板接口（/api/conversation/prompts）：模板列表、新建、发布与渲染预览。模板按当前租户与用户归属隔离；预览不落库且不校验归属。
 */
@RestController
@RequestMapping("/api/conversation/prompts")
public class PromptController {
    /**
     * 提示词模板服务。
     */
    private final PromptService prompts;

    /**
     * 创建提示词模板入口。
     *
     * @param prompts 提示词模板服务。
     */
    public PromptController(PromptService prompts) {
        this.prompts = prompts;
    }

    /**
     * 列出当前租户下本人归属的提示词模板。
     *
     * @return 模板列表。
     */
    @GetMapping
    public Result<List<PromptTemplate>> list() {
        return Result.success(prompts.list(tenant(), user()));
    }

    /**
     * 新建提示词模板（草稿状态）。
     *
     * @param request 模板名称、模板正文与声明的变量名列表。
     * @return 新建的模板。
     */
    @PostMapping
    public Result<PromptTemplate> create(@Valid @RequestBody CreateRequest request) {
        return Result.success(
                prompts.create(
                        tenant(), user(), request.name, request.template, request.variables));
    }

    /**
     * 发布本人归属的提示词模板，使其可被正式引用。
     *
     * @param id 模板标识。
     * @return 发布后的模板；不存在或不属于本人时抛错。
     */
    @PostMapping("/{id}/publish")
    public Result<PromptTemplate> publish(@PathVariable String id) {
        return Result.success(prompts.publish(id, tenant(), user()));
    }

    /**
     * 删除本人归属的提示词模板。
     *
     * @param id 模板标识。
     * @return 成功返回空数据；不存在或不属于本人时抛错。
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        prompts.delete(id, tenant(), user());
        return Result.success();
    }

    /**
     * 预览模板渲染结果：把正文中的变量占位替换为给定值（缺失值以空串填充），并估算令牌数，不保存。
     *
     * @param request 模板正文与变量取值。
     * @return 渲染后内容、估算令牌数与正文中识别出的变量名列表。
     */
    @PostMapping("/preview")
    public Result<PromptService.PromptPreview> preview(@Valid @RequestBody PreviewRequest request) {
        return Result.success(prompts.preview(request.template, request.variables));
    }

    private TenantId tenant() {
        return new TenantId(ActorContextHttpAdapter.tenantId());
    }

    private long user() {
        return ActorContextHttpAdapter.userId();
    }

    /**
     * 新建提示词模板的请求体。
     */
    @Data
    public static class CreateRequest {
        /**
         * 模板名称。
         */
        private String name;
        /**
         * 模板正文，含变量占位符。
         */
        private String template;
        /**
         * 模板声明的变量名列表。
         */
        private List<String> variables;
    }

    /**
     * 模板渲染预览的请求体。
     */
    @Data
    public static class PreviewRequest {
        /**
         * 待预览的模板正文，含变量占位符。
         */
        private String template;
        /**
         * 变量取值表，键为变量名；未提供的变量渲染为空串。
         */
        private Map<String, Object> variables;
    }
}

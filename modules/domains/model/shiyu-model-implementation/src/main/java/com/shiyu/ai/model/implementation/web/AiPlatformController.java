package com.shiyu.ai.model.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.model.implementation.application.service.AiPlatformService;
import com.shiyu.ai.model.implementation.infrastructure.service.ModelManager;
import com.shiyu.ai.model.implementation.web.request.AiPlatformRequest;
import com.shiyu.ai.model.implementation.web.response.AiPlatformResponse;
import com.shiyu.ai.model.implementation.web.response.AiPlatformVO;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * AI 平台配置接口（/api/model/platforms）：按 agent:platform:* 权限管控，租户取自当前登录主体；增删改、设默认与 reload 成功后调用 modelManager.markDirty() 使运行时模型配置失效重载，响应 VO/Response 均不回传 apiKey。
 */
@Slf4j
@Tag(name = "Ai Platform", description = "Ai Platform")
@RestController
@RequestMapping("/api/model/platforms")
public class AiPlatformController {

    /**
     * 平台配置应用服务。
     */
    private final AiPlatformService aiPlatformService;
    /**
     * 运行时模型管理器，配置变更后标记失效。
     */
    private final ModelManager modelManager;

    /**
     * 注入平台服务与运行时模型管理器。
     *
     * @param aiPlatformService 平台配置应用服务
     * @param modelManager 运行时模型管理器
     */
    public AiPlatformController(AiPlatformService aiPlatformService, ModelManager modelManager) {
        this.aiPlatformService = aiPlatformService;
        this.modelManager = modelManager;
    }

    /**
     * 分页查询平台，名称与编码支持模糊匹配。
     *
     * @param name 名称关键字，可空
     * @param code 编码关键字，可空
     * @param pageNo 页码，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 总数与当前页平台 VO
     */
    @Operation(summary = "Get Page")
    @SaCheckPermission("agent:platform:list")
    @GetMapping
    public Result<PageData<AiPlatformVO>> getPage(
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String code,
            @RequestParam(required = false, defaultValue = "1") Integer pageNo,
            @RequestParam(required = false, defaultValue = "10") Integer pageSize) {
        var result =
                aiPlatformService.pageResponse(
                        ActorContextHttpAdapter.currentActor(),
                        PageQuery.normalizePageNum(pageNo),
                        PageQuery.normalizePageSize(pageSize),
                        name,
                        code);
        var vos =
                com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                        result.getItems(), AiPlatformVO.class);
        return Result.success(new PageData<>(vos, result.getTotal()));
    }

    /**
     * 查询全部启用的平台。
     *
     * @return 平台 VO 列表
     */
    @Operation(summary = "Get All Enabled")
    @SaCheckPermission("agent:platform:list")
    @GetMapping("/enabled")
    public Result<List<AiPlatformVO>> getAllEnabled() {
        var list = aiPlatformService.enabledResponse(ActorContextHttpAdapter.currentActor());
        return Result.success(
                com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(list, AiPlatformVO.class));
    }

    /**
     * 查询平台下拉选项（ID、名称、编码）。
     *
     * @return 平台选项列表
     */
    @Operation(summary = "Get Options")
    @SaCheckPermission("agent:platform:list")
    @GetMapping("/options")
    public Result<List<IdNameOptionVO>> getOptions() {
        return Result.success(aiPlatformService.getOptions(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * 按 ID 查询平台详情。
     *
     * @param id 平台 ID
     * @return 平台响应，不存在时返回 NOT_FOUND（平台不存在）
     */
    @Operation(summary = "Get by Id")
    @SaCheckPermission("agent:platform:list")
    @GetMapping("/{id}")
    public Result<AiPlatformResponse> getById(@PathVariable Long id) {
        AiPlatformResponse response =
                aiPlatformService.detailResponse(ActorContextHttpAdapter.currentActor(), id);
        if (response != null) {
            return Result.success(response);
        }
        return Result.fail(BizResultCode.NOT_FOUND, "平台不存在");
    }

    /**
     * 按编码查询平台详情。
     *
     * @param code 平台编码
     * @return 平台响应，不存在时返回 NOT_FOUND（平台不存在）
     */
    @Operation(summary = "Get by Code")
    @SaCheckPermission("agent:platform:list")
    @GetMapping("/code")
    public Result<AiPlatformResponse> getByCode(@RequestParam String code) {
        AiPlatformResponse response =
                aiPlatformService.codeResponse(ActorContextHttpAdapter.currentActor(), code);
        if (response != null) {
            return Result.success(response);
        }
        return Result.fail(BizResultCode.NOT_FOUND, "平台不存在");
    }

    /**
     * 查询租户默认平台。
     *
     * @return 默认平台响应，未配置时返回 NOT_FOUND（未配置默认平台）
     */
    @Operation(summary = "Get Default")
    @SaCheckPermission("agent:platform:list")
    @GetMapping("/default")
    public Result<AiPlatformResponse> getDefault() {
        AiPlatformResponse response =
                aiPlatformService.defaultResponse(ActorContextHttpAdapter.currentActor());
        if (response != null) {
            return Result.success(response);
        }
        return Result.fail(BizResultCode.NOT_FOUND, "未配置默认平台");
    }

    /**
     * 新增平台，成功后标记运行时配置失效。
     *
     * @param request 平台参数，name 与 code 必填
     * @return 创建后的平台 VO，异常时返回失败（新增失败）
     */
    @Operation(summary = "Create")
    @SaCheckPermission("agent:platform:create")
    @PostMapping
    public Result<AiPlatformVO> create(@Valid @RequestBody AiPlatformRequest request) {
        try {
            AiPlatformResponse created =
                    aiPlatformService.createResponse(
                            ActorContextHttpAdapter.currentActor(), request);
            modelManager.markDirty();
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            created, AiPlatformVO.class));
        } catch (Exception e) {
            log.error(
                    "新增平台失败: code={}, name={}", request.getCode(), request.getName(), e);
            return Result.fail("新增失败");
        }
    }

    /**
     * 更新指定平台，成功后标记运行时配置失效；密钥保留/替换/清除规则见 AiPlatformServiceImpl。
     *
     * @param id 平台 ID
     * @param request 平台新参数
     * @return 更新后的平台 VO，异常时返回失败（修改失败）
     */
    @Operation(summary = "Update")
    @SaCheckPermission("agent:platform:edit")
    @PutMapping("/{id}")
    public Result<AiPlatformVO> update(
            @PathVariable Long id, @Valid @RequestBody AiPlatformRequest request) {
        try {
            AiPlatformResponse updated =
                    aiPlatformService.updateResponse(
                            ActorContextHttpAdapter.currentActor(), id, request);
            modelManager.markDirty();
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            updated, AiPlatformVO.class));
        } catch (Exception e) {
            log.error(
                    "修改平台失败: id={}, code={}, name={}",
                    id,
                    request.getCode(),
                    request.getName(),
                    e);
            return Result.fail("修改失败");
        }
    }

    /**
     * 删除指定平台，成功后标记运行时配置失效。
     *
     * @param id 平台 ID
     * @return 成功或失败（删除失败）
     */
    @Operation(summary = "Delete")
    @SaCheckPermission("agent:platform:delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        try {
            aiPlatformService.deleteById(ActorContextHttpAdapter.currentActor(), id);
            modelManager.markDirty();
            return Result.success();
        } catch (Exception e) {
            log.error("删除平台失败: id={}", id, e);
            return Result.fail("删除失败");
        }
    }

    /**
     * 把指定平台设为租户默认平台，成功后标记运行时配置失效。
     *
     * @param id 平台 ID
     * @return 设为默认后的平台 VO，异常时返回失败（设置失败）
     */
    @Operation(summary = "Set Default")
    @SaCheckPermission("agent:platform:set-default")
    @PostMapping("/set-default")
    public Result<AiPlatformVO> setDefault(@RequestParam Long id) {
        try {
            AiPlatformResponse response =
                    aiPlatformService.setDefaultResponse(
                            ActorContextHttpAdapter.currentActor(), id);
            modelManager.markDirty();
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            response, AiPlatformVO.class));
        } catch (Exception e) {
            log.error("设置默认平台失败: id={}", id, e);
            return Result.fail("设置失败");
        }
    }

    /**
     * 仅标记运行时模型配置失效，触发下次调用时重载，不改动库中数据。
     *
     * @return 成功或失败（重新加载失败）
     */
    @Operation(summary = "Reload")
    @SaCheckPermission("agent:platform:edit")
    @PostMapping("/reload")
    public Result<Void> reload() {
        try {
            modelManager.markDirty();
            return Result.success();
        } catch (Exception e) {
            log.error("重新加载失败", e);
            return Result.fail("重新加载失败");
        }
    }
}

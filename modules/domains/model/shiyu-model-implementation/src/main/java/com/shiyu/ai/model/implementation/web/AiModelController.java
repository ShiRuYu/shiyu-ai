package com.shiyu.ai.model.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.model.implementation.application.service.AiModelService;
import com.shiyu.ai.model.implementation.infrastructure.service.ModelManager;
import com.shiyu.ai.model.implementation.web.request.AiModelRequest;
import com.shiyu.ai.model.implementation.web.response.AiModelResponse;
import com.shiyu.ai.model.implementation.web.response.AiModelVO;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * AI 模型配置接口（/api/model/model-configurations）：按 agent:model:* 权限管控，租户取自当前登录主体；增删改与设默认成功后调用 modelManager.markDirty() 使运行时模型配置失效重载，异常统一返回失败结果。
 */
@Slf4j
@Tag(name = "Ai Model", description = "Ai Model")
@RestController
@RequestMapping("/api/model/model-configurations")
public class AiModelController {

    /**
     * 模型配置应用服务。
     */
    private final AiModelService aiModelService;
    /**
     * 运行时模型管理器，配置变更后标记失效。
     */
    private final ModelManager modelManager;

    /**
     * 注入模型服务与运行时模型管理器。
     *
     * @param aiModelService 模型配置应用服务
     * @param modelManager 运行时模型管理器
     */
    public AiModelController(AiModelService aiModelService, ModelManager modelManager) {
        this.aiModelService = aiModelService;
        this.modelManager = modelManager;
    }

    /**
     * 分页查询模型，可按平台过滤。
     *
     * @param platformId 平台 ID，可空表示不限平台
     * @param pageNo 页码，默认 1
     * @param pageSize 每页条数，默认 10
     * @return 总数与当前页模型 VO
     */
    @Operation(summary = "Get Page")
    @SaCheckPermission("agent:model:list")
    @GetMapping
    public Result<PageData<AiModelVO>> getPage(
            @RequestParam(required = false) Long platformId,
            @RequestParam(required = false, defaultValue = "1") Integer pageNo,
            @RequestParam(required = false, defaultValue = "10") Integer pageSize) {
        var result =
                aiModelService.pageResponse(
                        ActorContextHttpAdapter.currentActor(),
                        platformId,
                        PageQuery.normalizePageNum(pageNo),
                        PageQuery.normalizePageSize(pageSize));
        var vos =
                com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                        result.getItems(), AiModelVO.class);
        return Result.success(new PageData<>(vos, result.getTotal()));
    }

    /**
     * 查询某平台下启用的全部模型。
     *
     * @param platformId 平台 ID
     * @return 模型 VO 列表
     */
    @Operation(summary = "Get by Platform Id")
    @SaCheckPermission("agent:model:list")
    @GetMapping("/platform")
    public Result<List<AiModelVO>> getByPlatformId(@RequestParam Long platformId) {
        var list =
                aiModelService.byPlatformResponse(
                        ActorContextHttpAdapter.currentActor(), platformId);
        return Result.success(
                com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(list, AiModelVO.class));
    }

    /**
     * 按平台编码查询该平台启用的全部模型，平台不存在时为空列表。
     *
     * @param platformCode 平台编码
     * @return 模型响应列表
     */
    @Operation(summary = "Get by Platform Code")
    @SaCheckPermission("agent:model:list")
    @GetMapping("/platform/by-code")
    public Result<List<AiModelResponse>> getByPlatformCode(@RequestParam String platformCode) {
        List<AiModelResponse> list =
                aiModelService.byPlatformCodeResponse(
                        ActorContextHttpAdapter.currentActor(), platformCode);
        return Result.success(list);
    }

    /**
     * 查询模型下拉选项，可按平台过滤。
     *
     * @param platformId 平台 ID，可空表示不限平台
     * @return 模型 ID/名称选项列表
     */
    @Operation(summary = "Get Options")
    @SaCheckPermission("agent:model:list")
    @GetMapping("/options")
    public Result<List<IdNameOptionVO>> getOptions(
            @RequestParam(required = false) Long platformId) {
        List<IdNameOptionVO> list =
                aiModelService.getOptions(ActorContextHttpAdapter.currentActor(), platformId);
        return Result.success(list);
    }

    /**
     * 按 ID 查询模型详情。
     *
     * @param id 模型 ID
     * @return 模型 VO，不存在时返回失败（模型不存在）
     */
    @Operation(summary = "Get by Id")
    @SaCheckPermission("agent:model:list")
    @GetMapping("/{id}")
    public Result<AiModelVO> getById(@PathVariable Long id) {
        AiModelResponse response =
                aiModelService.detailResponse(ActorContextHttpAdapter.currentActor(), id);
        if (response != null) {
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            response, AiModelVO.class));
        }
        return Result.fail("模型不存在");
    }

    /**
     * 查询某平台的默认模型。
     *
     * @param platformId 平台 ID
     * @return 默认模型 VO，未配置时返回失败（未配置默认模型）
     */
    @Operation(summary = "Get Default By Platform Id")
    @SaCheckPermission("agent:model:list")
    @GetMapping("/platform/default")
    public Result<AiModelVO> getDefaultByPlatformId(@RequestParam Long platformId) {
        AiModelResponse response =
                aiModelService.defaultResponse(ActorContextHttpAdapter.currentActor(), platformId);
        if (response != null) {
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            response, AiModelVO.class));
        }
        return Result.fail("未配置默认模型");
    }

    /**
     * 新增模型，成功后标记运行时配置失效。
     *
     * @param request 模型参数，modelName 必填
     * @return 创建后的模型 VO，异常时返回失败（新增失败）
     */
    @Operation(summary = "Create")
    @SaCheckPermission("agent:model:create")
    @PostMapping
    public Result<AiModelVO> create(@Valid @RequestBody AiModelRequest request) {
        try {
            AiModelResponse created =
                    aiModelService.createResponse(ActorContextHttpAdapter.currentActor(), request);
            modelManager.markDirty();
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            created, AiModelVO.class));
        } catch (Exception e) {
            log.error(
                    "新增模型失败: platformId={}, modelName={}",
                    request.getPlatformId(),
                    request.getModelName(),
                    e);
            return Result.fail("新增失败");
        }
    }

    /**
     * 更新指定模型，成功后标记运行时配置失效。
     *
     * @param id 模型 ID
     * @param request 模型新参数
     * @return 更新后的模型 VO，异常时返回失败（修改失败）
     */
    @Operation(summary = "Update")
    @SaCheckPermission("agent:model:edit")
    @PutMapping("/{id}")
    public Result<AiModelVO> update(
            @PathVariable Long id, @Valid @RequestBody AiModelRequest request) {
        try {
            AiModelResponse updated =
                    aiModelService.updateResponse(
                            ActorContextHttpAdapter.currentActor(), id, request);
            modelManager.markDirty();
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            updated, AiModelVO.class));
        } catch (Exception e) {
            log.error(
                    "修改模型失败: id={}, platformId={}, modelName={}",
                    id,
                    request.getPlatformId(),
                    request.getModelName(),
                    e);
            return Result.fail("修改失败");
        }
    }

    /**
     * 删除指定模型，成功后标记运行时配置失效。
     *
     * @param id 模型 ID
     * @return 成功或失败（删除失败）
     */
    @Operation(summary = "Delete")
    @SaCheckPermission("agent:model:delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        try {
            aiModelService.deleteById(ActorContextHttpAdapter.currentActor(), id);
            modelManager.markDirty();
            return Result.success();
        } catch (Exception e) {
            log.error("删除模型失败: id={}", id, e);
            return Result.fail("删除失败");
        }
    }

    /**
     * 批量删除模型，成功后标记运行时配置失效。
     *
     * @param ids 模型 ID 列表
     * @return 成功或失败（批量删除失败）
     */
    @Operation(summary = "Delete Batch")
    @SaCheckPermission("agent:model:delete")
    @PostMapping("/batch-delete")
    public Result<Void> deleteBatch(@RequestBody List<Long> ids) {
        try {
            aiModelService.deleteByIds(ActorContextHttpAdapter.currentActor(), ids);
            modelManager.markDirty();
            return Result.success();
        } catch (Exception e) {
            log.error("批量删除模型失败: ids={}", ids, e);
            return Result.fail("批量删除失败");
        }
    }

    /**
     * 把指定模型设为所属平台的默认模型，成功后标记运行时配置失效。
     *
     * @param id 模型 ID
     * @return 设为默认后的模型 VO，异常时返回失败（设置失败）
     */
    @Operation(summary = "Set Default")
    @SaCheckPermission("agent:model:set-default")
    @PostMapping("/set-default")
    public Result<AiModelVO> setDefault(@RequestParam Long id) {
        try {
            AiModelResponse response =
                    aiModelService.setDefaultResponse(ActorContextHttpAdapter.currentActor(), id);
            modelManager.markDirty();
            return Result.success(
                    com.shiyu.ai.common.foundation.utils.MapstructUtils.convert(
                            response, AiModelVO.class));
        } catch (Exception e) {
            log.error("设置默认模型失败: id={}", id, e);
            return Result.fail("设置失败");
        }
    }
}

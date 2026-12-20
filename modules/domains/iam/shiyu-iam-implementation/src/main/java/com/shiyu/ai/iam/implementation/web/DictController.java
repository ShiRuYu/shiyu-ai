package com.shiyu.ai.iam.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.request.DictPageRequest;
import com.shiyu.ai.iam.implementation.request.DictRequest;
import com.shiyu.ai.iam.implementation.service.DictService;
import com.shiyu.ai.iam.implementation.vo.DictVO;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 字典管理端点，前缀 {@code /api/iam/dicts}：字典项分页查询、按字典类型查询，以及字典项的新增、修改、单个删除与批量删除。
 */
@Slf4j
@Tag(name = "Dict", description = "Dict")
@RestController
@RequestMapping("/api/iam/dicts")
public class DictController {

    /**
     * 字典服务，查字典项并维护类型缓存。
     */
    private final DictService dictService;

    /**
     * 注入字典服务，承接字典项的查询与增删改。
     *
     * @param dictService 字典项查询与增删改服务
     */
    public DictController(DictService dictService) {
        this.dictService = dictService;
    }

    /**
     * GET {@code /api/iam/dicts}：分页查询字典项（需 {@code system:dict:list} 权限）。
     *
     * @param request 分页参数 {@code pageNum}、{@code pageSize}
     * @return 字典项分页数据
     */
    @Operation(summary = "Get Dict List")
    @SaCheckPermission("system:dict:list")
    @GetMapping
    public Result<PageData<DictVO>> getDictList(@Valid DictPageRequest request) {
        log.info("获取字典列表，pageNum: {}, pageSize: {}", request.getPageNum(), request.getPageSize());
        var result =
                dictService.pageView(
                        ActorContextHttpAdapter.currentActor(),
                        request.getPageNum(),
                        request.getPageSize());
        return Result.success(new PageData<>(result.getRight(), result.getLeft()));
    }

    /**
     * GET {@code /type}：按字典类型列出该类型下的全部字典项（需 {@code system:dict:list} 权限）。
     *
     * @param dictType 字典类型编码
     * @return 该类型下的字典项列表
     */
    @Operation(summary = "Get Dict By Type")
    @SaCheckPermission("system:dict:list")
    @GetMapping("/type")
    public Result<List<DictVO>> getDictByType(@RequestParam String dictType) {
        log.info("根据字典类型查询字典列表，dictType: {}", dictType);
        return Result.success(
                dictService.byTypeView(ActorContextHttpAdapter.currentActor(), dictType));
    }

    /**
     * POST {@code /api/iam/dicts}：新增字典项（需 {@code system:dict:create} 权限）。
     *
     * @param dictBO 字典项内容，含类型、标签、值、排序、样式类、是否默认、备注与状态
     * @return 新增后的字典项
     */
    @Operation(summary = "Create Dict")
    @SaCheckPermission("system:dict:create")
    @PostMapping
    public Result<DictVO> createDict(@Valid @RequestBody DictRequest dictBO) {
        log.info("新增字典");
        return Result.success(dictService.create(ActorContextHttpAdapter.currentActor(), dictBO));
    }

    /**
     * PUT {@code /{id}}：修改已有字典项（需 {@code system:dict:update} 权限）。
     *
     * @param id 待修改的字典项 id
     * @param dictBO 修改内容，含类型、标签、值、排序、样式类、是否默认、备注与状态
     * @return 修改后的字典项
     */
    @Operation(summary = "Update Dict")
    @SaCheckPermission("system:dict:update")
    @PutMapping("/{id}")
    public Result<DictVO> updateDict(
            @PathVariable Long id, @Valid @RequestBody DictRequest dictBO) {
        log.info("修改字典，id: {}", id);
        return Result.success(
                dictService.update(ActorContextHttpAdapter.currentActor(), id, dictBO));
    }

    /**
     * DELETE {@code /{id}}：删除单个字典项（需 {@code system:dict:delete} 权限）。
     *
     * @param id 待删除的字典项 id
     * @return 成功返回空数据
     */
    @Operation(summary = "Delete Dict")
    @SaCheckPermission("system:dict:delete")
    @DeleteMapping("/{id}")
    public Result<Void> deleteDict(@PathVariable Long id) {
        log.info("删除字典，id: {}", id);
        dictService.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }

    /**
     * POST {@code /batch-delete}：按 id 列表批量删除字典项（需 {@code system:dict:delete} 权限）。
     *
     * @param ids 待删除的字典项 id 列表
     * @return 成功返回空数据
     */
    @Operation(summary = "Delete Dicts")
    @SaCheckPermission("system:dict:delete")
    @PostMapping("/batch-delete")
    public Result<Void> deleteDicts(@RequestBody List<Long> ids) {
        log.info("批量删除字典，ids: {}", ids);
        dictService.deleteByIds(ActorContextHttpAdapter.currentActor(), ids);
        return Result.success();
    }
}

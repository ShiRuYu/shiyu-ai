package com.shiyu.ai.agent.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.agent.implementation.request.IntentDefRequest;
import com.shiyu.ai.agent.implementation.service.IntentDefService;
import com.shiyu.ai.agent.implementation.vo.IntentDefVO;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 意图定义管理接口（/api/agent/intents）：意图的分页、详情、增删改与下拉选项。各端点以 Sa-Token 权限码鉴权（选项接口除外），数据范围由当前登录主体的租户限定。
 */
@RestController
@RequestMapping("/api/agent/intents")
@RequiredArgsConstructor
public class IntentDefController {
    /**
     * 意图定义服务。
     */
    private final IntentDefService service;

    /**
     * 分页查询当前租户的意图定义。需 agent:intent:list 权限。
     *
     * @param agentId 所属 Agent 筛选，为空不过滤。
     * @param name 名称筛选，为空不过滤。
     * @param code 编码筛选，为空不过滤。
     * @param category 分类筛选，为空不过滤。
     * @param pageNo 页码，从 1 开始，默认 1。
     * @param pageSize 每页条数，默认 10。
     * @return 当前页意图定义与总条数。
     */
    @SaCheckPermission("agent:intent:list")
    @GetMapping
    public Result<PageData<IntentDefVO>> page(
            @RequestParam(required = false) String agentId,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "1") Integer pageNo,
            @RequestParam(defaultValue = "10") Integer pageSize) {
        var p =
                service.pageView(
                        ActorContextHttpAdapter.currentActor(),
                        PageQuery.normalizePageNum(pageNo),
                        PageQuery.normalizePageSize(pageSize),
                        agentId,
                        name,
                        code,
                        category);
        return Result.success(new PageData<>(p.getRight(), p.getLeft()));
    }

    /**
     * 按主键查询意图定义详情。需 agent:intent:list 权限。
     *
     * @param id 意图定义主键 ID。
     * @return 意图定义；不存在或不属于当前租户时返回失败。
     */
    @SaCheckPermission("agent:intent:list")
    @GetMapping("/{id}")
    public Result<IntentDefVO> detail(@PathVariable Long id) {
        var v = service.detailView(ActorContextHttpAdapter.currentActor(), id);
        return v == null ? Result.fail("意图定义不存在") : Result.success(v);
    }

    /**
     * 新增意图定义。需 agent:intent:create 权限。
     *
     * @param r 新增内容，agentId、code、name 必填。
     * @return 新增后的意图定义。
     */
    @SaCheckPermission("agent:intent:create")
    @PostMapping
    public Result<IntentDefVO> create(@Valid @RequestBody IntentDefRequest r) {
        return Result.success(service.create(ActorContextHttpAdapter.currentActor(), r));
    }

    /**
     * 修改意图定义。需 agent:intent:edit 权限。
     *
     * @param id 意图定义主键 ID。
     * @param r 修改内容。
     * @return 修改后的意图定义。
     */
    @SaCheckPermission("agent:intent:edit")
    @PutMapping("/{id}")
    public Result<IntentDefVO> update(
            @PathVariable Long id, @Valid @RequestBody IntentDefRequest r) {
        return Result.success(service.update(ActorContextHttpAdapter.currentActor(), id, r));
    }

    /**
     * 删除单个意图定义。需 agent:intent:delete 权限。
     *
     * @param id 意图定义主键 ID。
     * @return 删除结果。
     */
    @SaCheckPermission("agent:intent:delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.deleteById(ActorContextHttpAdapter.currentActor(), id);
        return Result.success();
    }

    /**
     * 批量删除意图定义。需 agent:intent:delete 权限。
     *
     * @param ids 待删除的主键 ID 列表。
     * @return 删除结果。
     */
    @SaCheckPermission("agent:intent:delete")
    @DeleteMapping
    public Result<Void> deleteBatch(@RequestBody List<Long> ids) {
        service.deleteByIds(ActorContextHttpAdapter.currentActor(), ids);
        return Result.success();
    }

    /**
     * 列出当前租户意图定义的下拉选项（不校验权限码，仅按租户隔离）。
     *
     * @return 选项列表，含主键、名称与编码。
     */
    @GetMapping("/options")
    public Result<List<IdNameOptionVO>> options() {
        return Result.success(service.listAllOptions(ActorContextHttpAdapter.currentActor()));
    }
}

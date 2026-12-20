package com.shiyu.ai.agent.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.agent.implementation.request.EdgeRequest;
import com.shiyu.ai.agent.implementation.request.GraphConfigRequest;
import com.shiyu.ai.agent.implementation.request.NodeConfigRequest;
import com.shiyu.ai.agent.implementation.request.VersionRequest;
import com.shiyu.ai.agent.implementation.service.AgentGraphEditService;
import com.shiyu.ai.agent.implementation.service.AgentVersionService;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVersionVO;
import com.shiyu.ai.agent.implementation.vo.GraphValidationVO;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

/**
 * Agent 版本与图编辑接口（/api/agent/versions）：版本发布/归档/激活/复制，以及草稿版本的图、节点、边与画布编辑。各端点以 Sa-Token 权限码鉴权，版本定位同时校验所属 Agent 与当前租户；图结构修改仅允许在草稿版本上进行。
 */
@Slf4j
@Tag(name = "Agent Version", description = "Agent Version & Graph")
@RestController
@RequestMapping("/api/agent/versions")
public class AgentVersionController {

    /**
     * 版本生命周期服务（发布、归档、激活、复制）。
     */
    private final AgentVersionService agentVersionService;
    private final AgentGraphEditService agentGraphEditService;

    /**
     * 创建版本生命周期与图编辑的 HTTP 入口。
     *
     * @param agentVersionService 版本生命周期服务（发布、归档、激活、复制）。
     * @param agentGraphEditService 图编辑服务（图配置、节点、边与画布）。
     */
    public AgentVersionController(
            AgentVersionService agentVersionService,
            AgentGraphEditService agentGraphEditService) {
        this.agentVersionService = agentVersionService;
        this.agentGraphEditService = agentGraphEditService;
    }

    private ActorContext actor() {
        return ActorContextHttpAdapter.currentActor();
    }

    // ======================== 版本生命周期 ========================

    /**
     * 发布草稿版本：须为草稿状态且图配置非空并通过结构校验，发布后失效运行时缓存。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @return 发布结果；状态不符或图无效时返回「发布失败」。
     */
    @Operation(summary = "Publish")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/publish")
    public Result<Void> publish(@RequestParam String agentId, @RequestParam Long versionId) {
        try {
            agentVersionService.publishVersion(actor(), agentId, versionId);
            return Result.success();
        } catch (Exception e) {
            log.error("发布版本失败", e);
            return Result.fail("发布失败");
        }
    }

    /**
     * 归档版本：已归档版本不可重复归档，当前激活版本须先被其他版本替换。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @return 归档结果；不满足条件时返回「归档失败」。
     */
    @Operation(summary = "Archive")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/archive")
    public Result<Void> archive(@RequestParam String agentId, @RequestParam Long versionId) {
        try {
            agentVersionService.archiveVersion(actor(), agentId, versionId);
            return Result.success();
        } catch (Exception e) {
            log.error("归档版本失败", e);
            return Result.fail("归档失败");
        }
    }

    /**
     * 激活已发布版本为 Agent 当前版本，并失效运行时缓存。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID，须为已发布状态且图结构有效。
     * @return 激活结果；不满足条件时返回「激活失败」。
     */
    @Operation(summary = "Activate")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/activate")
    public Result<Void> activate(@RequestParam String agentId, @RequestParam Long versionId) {
        try {
            agentVersionService.activateVersion(actor(), agentId, versionId);
            return Result.success();
        } catch (Exception e) {
            log.error("激活版本失败", e);
            return Result.fail("激活失败");
        }
    }

    /**
     * 新建草稿版本，可从同 Agent 的已有版本复制图与画布配置；版本号重复时失败。需 agent:admin:create 权限。
     *
     * @param agentId Agent 业务标识。
     * @param request 新版本号、说明及可选的复制来源版本 ID。
     * @return 新建的草稿版本摘要；失败时返回「复制失败」。
     */
    @Operation(summary = "Copy")
    @SaCheckPermission("agent:admin:create")
    @PostMapping("/copy")
    public Result<AgentVersionVO> copy(
            @RequestParam String agentId, @Valid @RequestBody VersionRequest request) {
        try {
            return Result.success(agentVersionService.copyVersion(actor(), agentId, request));
        } catch (Exception e) {
            log.error("复制版本失败", e);
            return Result.fail("复制失败");
        }
    }

    // ======================== Graph 配置（来自 AgentGraphController） ========================

    /**
     * 查询指定版本的图配置详情。需 agent:admin:list 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @return 版本详情（含解析后的图与画布配置）；版本不存在时返回 NOT_FOUND。
     */
    @Operation(summary = "Get Graph")
    @SaCheckPermission("agent:admin:list")
    @GetMapping("/graph/detail")
    public Result<AgentVersionDetailVO> getGraph(
            @RequestParam String agentId, @RequestParam Long versionId) {
        AgentVersionDetailVO vo = agentGraphEditService.getGraphConfig(actor(), agentId, versionId);
        if (vo == null) return Result.fail(BizResultCode.NOT_FOUND, "版本不存在");
        return Result.success(vo);
    }

    /**
     * 整体替换草稿版本的图配置，并同步提取节点必填入参到版本扩展信息。需 agent:admin:edit 权限；非草稿版本拒绝修改。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @param request 完整图配置（节点、边、条件路由与起止节点）。
     * @return 更新后的版本详情；失败时返回「更新失败」。
     */
    @Operation(summary = "Update Graph")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/graph/update")
    public Result<AgentVersionDetailVO> updateGraph(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @Valid @RequestBody GraphConfigRequest request) {
        try {
            return Result.success(
                    agentGraphEditService.updateGraphConfig(actor(), agentId, versionId, request));
        } catch (Exception e) {
            log.error("更新Graph配置失败", e);
            return Result.fail("更新失败");
        }
    }

    /**
     * 仅校验提交的图配置结构，不落库；agentId 与 versionId 不参与校验。需 agent:admin:list 权限。
     *
     * @param agentId Agent 业务标识（占位，不参与校验）。
     * @param versionId 版本主键 ID（占位，不参与校验）。
     * @param request 待校验的图配置。
     * @return 校验结果，含错误与警告列表。
     */
    @Operation(summary = "Validate Graph")
    @SaCheckPermission("agent:admin:list")
    @PostMapping("/graph/validate")
    public Result<GraphValidationVO> validate(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @Valid @RequestBody GraphConfigRequest request) {
        return Result.success(agentGraphEditService.validateGraphConfig(request));
    }

    /**
     * 向草稿版本图配置新增节点，同 nodeId 时覆盖原配置，未填的运行参数补默认值。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @param request 节点配置，nodeId、nodeName、nodeType 必填。
     * @return 新增结果；非草稿或保存失败时返回「添加失败」。
     */
    @Operation(summary = "Add Node")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/graph/node/create")
    public Result<Void> addNode(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @Valid @RequestBody NodeConfigRequest request) {
        try {
            agentGraphEditService.addNode(actor(), agentId, versionId, request);
            return Result.success();
        } catch (Exception e) {
            log.error("添加节点失败", e);
            return Result.fail("添加失败");
        }
    }

    /**
     * 局部更新草稿版本中的已有节点，仅非空字段生效，节点不存在时失败。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @param nodeId 待更新的节点 ID。
     * @param request 节点新配置。
     * @return 更新结果；失败时返回「更新失败」。
     */
    @Operation(summary = "Update Node")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/graph/node/update")
    public Result<Void> updateNode(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @RequestParam String nodeId,
            @Valid @RequestBody NodeConfigRequest request) {
        try {
            agentGraphEditService.updateNode(actor(), agentId, versionId, nodeId, request);
            return Result.success();
        } catch (Exception e) {
            log.error("更新节点失败", e);
            return Result.fail("更新失败");
        }
    }

    /**
     * 删除草稿版本中的节点，并清理指向它的边、条件路由与起止节点引用。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @param nodeId 待删除的节点 ID。
     * @return 删除结果；失败时返回「删除失败」。
     */
    @Operation(summary = "Delete Node")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/graph/node/delete")
    public Result<Void> deleteNode(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @RequestParam String nodeId) {
        try {
            agentGraphEditService.deleteNode(actor(), agentId, versionId, nodeId);
            return Result.success();
        } catch (Exception e) {
            log.error("删除节点失败", e);
            return Result.fail("删除失败");
        }
    }

    /**
     * 向草稿版本新增边：带 conditionType 时写条件路由（覆盖该源节点原路由），否则追加普通边且不重复。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @param request 边配置，源、目标节点必填。
     * @return 新增结果；失败时返回「添加失败」。
     */
    @Operation(summary = "Add Edge")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/graph/edge/create")
    public Result<Void> addEdge(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @Valid @RequestBody EdgeRequest request) {
        try {
            agentGraphEditService.addEdge(actor(), agentId, versionId, request);
            return Result.success();
        } catch (Exception e) {
            log.error("添加边失败", e);
            return Result.fail("添加失败");
        }
    }

    /**
     * 删除草稿版本中源到目标的普通边，并清理条件路由中指向该目标的映射与默认去向。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @param sourceNodeId 源节点 ID。
     * @param targetNodeId 目标节点 ID。
     * @return 删除结果；失败时返回「删除失败」。
     */
    @Operation(summary = "Delete Edge")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/graph/edge/delete")
    public Result<Void> deleteEdge(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @RequestParam String sourceNodeId,
            @RequestParam String targetNodeId) {
        try {
            agentGraphEditService.deleteEdge(actor(), agentId, versionId, sourceNodeId, targetNodeId);
            return Result.success();
        } catch (Exception e) {
            log.error("删除边失败", e);
            return Result.fail("删除失败");
        }
    }

    /**
     * 查询指定版本的画布布局配置 JSON。需 agent:admin:list 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @return 画布配置 JSON 原文，未保存过时为空。
     */
    @Operation(summary = "Get Canvas")
    @SaCheckPermission("agent:admin:list")
    @GetMapping("/graph/canvas")
    public Result<String> getCanvas(@RequestParam String agentId, @RequestParam Long versionId) {
        String canvas = agentGraphEditService.getCanvasConfig(actor(), agentId, versionId);
        return Result.success(canvas);
    }

    /**
     * 保存指定版本的画布布局配置，不要求草稿状态，也不影响图结构与执行。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param versionId 版本主键 ID。
     * @param canvasConfig 画布配置 JSON 原文。
     * @return 保存结果；失败时返回「更新失败」。
     */
    @Operation(summary = "Update Canvas")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/graph/canvas-update")
    public Result<Void> updateCanvas(
            @RequestParam String agentId,
            @RequestParam Long versionId,
            @RequestBody String canvasConfig) {
        try {
            agentGraphEditService.updateCanvasConfig(actor(), agentId, versionId, canvasConfig);
            return Result.success();
        } catch (Exception e) {
            log.error("更新画布失败", e);
            return Result.fail("更新失败");
        }
    }
}

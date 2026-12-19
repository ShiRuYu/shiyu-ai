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
 * 处理 智能体 Version 相关的 Web 请求，并将请求转换为应用服务调用。
 */
@Slf4j
@Tag(name = "Agent Version", description = "Agent Version & Graph")
@RestController
@RequestMapping("/api/agent/versions")
public class AgentVersionController {

    /**
     * agentVersionService 属性，保存当前对象中的业务数据或协作依赖。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Publish 用于完成本次业务处理的 Publish 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Archive 用于完成本次业务处理的 Archive 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Activate 用于完成本次业务处理的 Activate 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Copy 用于完成本次业务处理的 Copy 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Graph 用于完成本次业务处理的 Graph 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Graph 用于完成本次业务处理的 Graph 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Graph 用于完成本次业务处理的 Graph 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Node 用于完成本次业务处理的 Node 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Node 用于完成本次业务处理的 Node 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Node 用于完成本次业务处理的 Node 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Edge 用于完成本次业务处理的 Edge 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Edge 用于完成本次业务处理的 Edge 参数。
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
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Canvas 用于完成本次业务处理的 Canvas 参数。
     */
    @Operation(summary = "Get Canvas")
    @SaCheckPermission("agent:admin:list")
    @GetMapping("/graph/canvas")
    public Result<String> getCanvas(@RequestParam String agentId, @RequestParam Long versionId) {
        String canvas = agentGraphEditService.getCanvasConfig(actor(), agentId, versionId);
        return Result.success(canvas);
    }

    /**
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param Canvas 用于完成本次业务处理的 Canvas 参数。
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

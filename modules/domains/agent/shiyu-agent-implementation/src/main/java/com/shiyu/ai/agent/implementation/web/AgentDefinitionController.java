package com.shiyu.ai.agent.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.implementation.request.AgentRequest;
import com.shiyu.ai.agent.implementation.service.AgentAdminService;
import com.shiyu.ai.agent.implementation.service.AgentService;
import com.shiyu.ai.agent.implementation.vo.AgentDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVO;
import com.shiyu.ai.agent.implementation.vo.NodeTypeMetaVO;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.tuple.Pair;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Agent 定义管理接口（/api/agent/agents）：定义的增删改查、启停、运行时注册与版本切换、节点类型元数据。各端点以 Sa-Token 权限码鉴权，数据范围由当前登录主体的租户限定。
 */
@Slf4j
@Tag(name = "Agent Definition", description = "Agent Definition")
@RestController
@RequestMapping("/api/agent/agents")
public class AgentDefinitionController {

    /**
     * Agent 定义管理服务（分页、详情、增删改、节点类型元数据）。
     */
    private final AgentAdminService agentAdminService;
    /**
     * 运行时 Agent 注册服务（注册、查询、注销、切换当前版本）。
     */
    private final AgentService agentService;

    /**
     * 创建 Agent 定义管理入口。
     *
     * @param agentAdminService Agent 定义管理服务。
     * @param agentService 运行时 Agent 注册服务。
     */
    public AgentDefinitionController(
            AgentAdminService agentAdminService, AgentService agentService) {
        this.agentAdminService = agentAdminService;
        this.agentService = agentService;
    }

    // ======================== 来自 AgentAdminController ========================

    /**
     * 分页查询当前租户的 Agent 定义。需 agent:admin:list 权限。
     *
     * @param pageNo 页码，从 1 开始，默认 1。
     * @param pageSize 每页条数，默认 10。
     * @param name 名称筛选条件，为空不过滤。
     * @param status 启停状态筛选（1 启用），为空不过滤。
     * @return 当前页 Agent 摘要与总条数。
     */
    @Operation(summary = "Get Page")
    @SaCheckPermission("agent:admin:list")
    @GetMapping
    public Result<PageData<AgentVO>> getPage(
            @RequestParam(required = false, defaultValue = "1") Integer pageNo,
            @RequestParam(required = false, defaultValue = "10") Integer pageSize,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) Integer status) {
        Pair<Long, List<AgentVO>> result =
                agentAdminService.getPage(actor(), pageNo, pageSize, name, status);
        return Result.success(new PageData<>(result.getRight(), result.getLeft()));
    }

    /**
     * 按主键查询 Agent 详情（含全部版本）。需 agent:admin:list 权限；不存在或不属于当前租户时返回失败。
     *
     * @param id Agent 定义主键 ID。
     * @return Agent 详情；不存在时返回「Agent不存在」失败结果。
     */
    @Operation(summary = "Get by Id")
    @SaCheckPermission("agent:admin:list")
    @GetMapping("/{id}")
    public Result<AgentDetailVO> getById(@PathVariable Long id) {
        AgentDetailVO vo = agentAdminService.getById(actor(), id);
        if (vo == null) return Result.fail("Agent不存在");
        return Result.success(vo);
    }

    /**
     * 新增 Agent 定义，agentId 在当前租户内重复时失败。需 agent:admin:create 权限。
     *
     * @param request 新增内容，agentId 与 name 必填，status 为空默认启用。
     * @return 新增后的 Agent 摘要；失败时返回「新增失败」。
     */
    @Operation(summary = "Create")
    @SaCheckPermission("agent:admin:create")
    @PostMapping
    public Result<AgentVO> create(@Valid @RequestBody AgentRequest request) {
        try {
            AgentVO vo = agentAdminService.create(actor(), request);
            return Result.success(vo);
        } catch (Exception e) {
            log.error(
                    "新增Agent失败: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return Result.fail("新增失败");
        }
    }

    /**
     * 修改 Agent 定义，仅非空的 name、description、status 生效。需 agent:admin:edit 权限。
     *
     * @param id Agent 定义主键 ID。
     * @param request 修改内容，agentId 不可改。
     * @return 修改后的 Agent 摘要；失败时返回「修改失败」。
     */
    @Operation(summary = "Update")
    @SaCheckPermission("agent:admin:edit")
    @PutMapping("/{id}")
    public Result<AgentVO> update(@PathVariable Long id, @Valid @RequestBody AgentRequest request) {
        try {
            AgentVO vo = agentAdminService.update(actor(), id, request);
            return Result.success(vo);
        } catch (Exception e) {
            log.error(
                    "修改Agent失败: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return Result.fail("修改失败");
        }
    }

    /**
     * 删除 Agent 定义并失效其运行时缓存。需 agent:admin:delete 权限。
     *
     * @param id Agent 定义主键 ID。
     * @return 删除结果；失败时返回「删除失败」。
     */
    @Operation(summary = "Delete")
    @SaCheckPermission("agent:admin:delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        try {
            agentAdminService.deleteById(actor(), id);
            return Result.success();
        } catch (Exception e) {
            log.error(
                    "删除Agent失败: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return Result.fail("删除失败");
        }
    }

    /**
     * 单独更新 Agent 启停状态（复用修改逻辑，仅写 status）。需 agent:admin:edit 权限。
     *
     * @param id Agent 定义主键 ID。
     * @param status 目标状态，1 启用、其他值停用。
     * @return 更新结果；失败时返回「更新失败」。
     */
    @Operation(summary = "Update Status")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/status")
    public Result<Void> updateStatus(@RequestParam Long id, @RequestParam Integer status) {
        AgentRequest request = new AgentRequest();
        request.setStatus(status);
        try {
            agentAdminService.update(actor(), id, request);
            return Result.success();
        } catch (Exception e) {
            log.error(
                    "更新Agent状态失败: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return Result.fail("更新失败");
        }
    }

    /**
     * 列出当前租户启用中 Agent 的下拉选项。需 agent:admin:list 权限。
     *
     * @return 选项列表，含主键、名称与 agentId 编码。
     */
    @Operation(summary = "List All Options")
    @SaCheckPermission("agent:admin:list")
    @GetMapping("/options")
    public Result<List<IdNameOptionVO>> listAllOptions() {
        return Result.success(agentAdminService.listAllOptions(actor()));
    }

    // ======================== 来自 AgentController（非执行部分） ========================

    /**
     * 以运行时定义形式注册 Agent：带 graph 时同时建一个版本并设为当前版本（版本号为空默认 v1.0.0），不带 graph 时仅注册定义。需 agent:admin:create 权限。
     *
     * @param request 注册内容，含 agentId、名称及可选的图与版本信息。
     * @return 仅含 agentId 的结果映射；失败时返回「Agent 注册失败」。
     */
    @Operation(summary = "Register Agent")
    @SaCheckPermission("agent:admin:create")
    @PostMapping("/register")
    public Result<Map<String, Object>> registerAgent(@RequestBody RegisterAgentRequest request) {
        log.info(
                "收到 Agent 注册请求：agentIdPresent={}, namePresent={}",
                request.getAgentId() != null,
                request.getName() != null);
        try {
            AgentDefinition definition =
                    AgentDefinition.builder()
                            .agentId(request.getAgentId())
                            .name(request.getName())
                            .description(request.getDescription())
                            .createdAt(System.currentTimeMillis())
                            .updatedAt(System.currentTimeMillis())
                            .build();

            if (request.getGraph() != null) {
                com.shiyu.ai.agent.AgentVersion version =
                        com.shiyu.ai.agent.AgentVersion.builder()
                                .versionNumber(
                                        request.getVersionNumber() != null
                                                ? request.getVersionNumber()
                                                : "v1.0.0")
                                .description(request.getVersionDescription())
                                .graph(request.getGraph())
                                .createdAt(System.currentTimeMillis())
                                .build();
                definition.addVersion(version);
                definition.setCurrentVersion(version.getVersionNumber());
            }

            agentService.registerAgent(actor(), definition);
            return Result.success(Map.of("agentId", request.getAgentId()));
        } catch (Exception e) {
            log.error(
                    "Agent 注册失败：agentIdPresent={}, errorType={}, errorMessageLength={}",
                    request.getAgentId() != null,
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return Result.fail("Agent 注册失败");
        }
    }

    /**
     * 按 agentId 查询运行时 Agent 定义（含版本与图）。需 agent:execute 权限。
     *
     * @param agentId Agent 业务标识。
     * @return Agent 定义；不存在时返回失败结果。
     */
    @Operation(summary = "Get Agent")
    @SaCheckPermission("agent:execute")
    @GetMapping("/definitions/{agentId}")
    public Result<AgentDefinition> getAgent(@PathVariable String agentId) {
        log.info("收到 Agent 查询请求：agentIdPresent={}", agentId != null);
        AgentDefinition definition = agentService.getAgent(actor(), agentId);
        if (definition == null) {
            return Result.fail("Agent 不存在");
        }
        return Result.success(definition);
    }

    /**
     * 注销运行时 Agent 定义。需 agent:admin:delete 权限。
     *
     * @param agentId Agent 业务标识。
     * @return 注销结果；Agent 不存在时返回失败。
     */
    @Operation(summary = "Delete Agent")
    @SaCheckPermission("agent:admin:delete")
    @DeleteMapping("/definitions/{agentId}")
    public Result<Void> deleteAgent(@PathVariable String agentId) {
        log.info("收到 Agent 删除请求：agentIdPresent={}", agentId != null);
        boolean success = agentService.unregisterAgent(actor(), agentId);
        if (success) {
            return Result.success();
        } else {
            return Result.fail("Agent 不存在，删除失败");
        }
    }

    /**
     * 切换 Agent 当前生效版本。需 agent:admin:edit 权限。
     *
     * @param agentId Agent 业务标识。
     * @param version 目标版本号。
     * @return 切换结果；版本不存在时返回失败。
     */
    @Operation(summary = "Switch Version")
    @SaCheckPermission("agent:admin:edit")
    @PostMapping("/version/switch")
    public Result<Void> switchVersion(@RequestParam String agentId, @RequestParam String version) {
        log.info(
                "收到 Agent 版本切换请求：agentIdPresent={}, versionPresent={}",
                agentId != null,
                version != null);
        boolean success = agentService.switchVersion(actor(), agentId, version);
        if (success) {
            return Result.success();
        } else {
            return Result.fail("版本切换失败，版本不存在");
        }
    }

    /**
     * 列出当前租户可执行的全部运行时 Agent 定义。需 agent:execute 权限。
     *
     * @return Agent 定义列表。
     */
    @Operation(summary = "List Agents")
    @SaCheckPermission("agent:execute")
    @GetMapping("/definitions")
    public Result<List<AgentDefinition>> listAgents() {
        log.info("收到 Agent 列表查询请求");
        return Result.success(agentService.listAgents(actor()));
    }

    // ======================== 来自 NodeTypeController ========================

    /**
     * 列出全部已注册节点类型的元数据，供图编辑器渲染节点面板与配置表单。需 agent:admin:list 权限。
     *
     * @return 节点类型元数据列表。
     */
    @Operation(summary = "Get Node Types")
    @SaCheckPermission("agent:admin:list")
    @GetMapping("/node-types")
    public Result<List<NodeTypeMetaVO>> getNodeTypes() {
        return Result.success(agentAdminService.getNodeTypes());
    }

    /**
     * 按类型编码查询单个节点类型元数据（编码不区分大小写）。需 agent:admin:list 权限。
     *
     * @param nodeType 节点类型编码。
     * @return 该类型元数据；不存在时返回失败结果。
     */
    @Operation(summary = "Get Node Type")
    @SaCheckPermission("agent:admin:list")
    @GetMapping("/node-types/detail")
    public Result<NodeTypeMetaVO> getNodeType(@RequestParam String nodeType) {
        List<NodeTypeMetaVO> types = agentAdminService.getNodeTypes();
        return types.stream()
                .filter(t -> t.getCode().equalsIgnoreCase(nodeType))
                .findFirst()
                .map(Result::success)
                .orElse(Result.fail("节点类型不存在: " + nodeType));
    }

    private ActorContext actor() {
        return ActorContextHttpAdapter.currentActor();
    }

    // ======================== 内嵌请求模型 ========================

    /**
     * 运行时注册 Agent 的请求体：graph 非空时一并创建版本并设为当前版本。
     */
    @lombok.Getter
    @lombok.Setter
    public static class RegisterAgentRequest {
        /**
         * Agent 业务标识。
         */
        private String agentId;
        /**
         * Agent 展示名称。
         */
        private String name;
        /**
         * Agent 用途说明。
         */
        private String description;
        /**
         * 随注册创建的版本号；为空默认 v1.0.0，仅在带 graph 时使用。
         */
        private String versionNumber;
        /**
         * 随注册创建的版本说明，仅在带 graph 时使用。
         */
        private String versionDescription;
        /**
         * 随注册创建的版本图结构；为空时只注册定义、不建版本。
         */
        private com.shiyu.ai.agent.implementation.graph.Graph graph;
    }
}

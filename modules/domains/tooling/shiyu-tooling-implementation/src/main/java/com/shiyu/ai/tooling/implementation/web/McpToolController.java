package com.shiyu.ai.tooling.implementation.web;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.tooling.contract.api.ToolService;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolDescriptor;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolRegistry;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MCP 工具市场 HTTP 接口（{@code /api/tooling/tools/mcp}）：列表、详情、分类与
 * 统计读工具注册表，执行走 {@link ToolService}；各接口以 Sa-Token 权限码
 * {@code tool:mcp:*} 把关，需要审批的工具拒绝经 HTTP 直接执行。
 */
@Slf4j
@Tag(name = "MCP 工具市场", description = "MCP Tool Marketplace")
@RestController
@RequestMapping("/api/tooling/tools/mcp")
public class McpToolController {

    /** 工具描述符注册表，列表/详情/分类/统计的数据来源。 */
    private final McpToolRegistry registry;
    /** 工具执行服务，负责审批判定与实际执行。 */
    private final ToolService toolService;

    /**
     * 注入工具注册表与执行服务：读接口查注册表，执行接口走执行服务做审批判定。
     *
     * @param registry 工具描述符注册表
     * @param toolService 工具执行服务
     */
    public McpToolController(McpToolRegistry registry, ToolService toolService) {
        this.registry = registry;
        this.toolService = toolService;
    }

    /**
     * 列出工具。筛选为单选而非组合，优先级 keyword &gt; category &gt; tag，
     * 三者均为空时返回全部；keyword 对名称、描述、标签做不区分大小写的包含匹配。
     *
     * @param category 工具分类，可空
     * @param tag 检索标签，可空
     * @param keyword 搜索关键词，可空
     * @return 符合筛选条件的工具描述列表
     */
    @Operation(summary = "列出所有工具")
    @SaCheckPermission("tool:mcp:list")
    @GetMapping("/tools")
    public Result<List<McpToolDescriptor>> listTools(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String keyword) {
        List<McpToolDescriptor> tools;
        if (keyword != null && !keyword.isBlank()) {
            tools = registry.searchTools(keyword);
        } else if (category != null && !category.isBlank()) {
            tools = registry.getToolsByCategory(category);
        } else if (tag != null && !tag.isBlank()) {
            tools = registry.getToolsByTag(tag);
        } else {
            tools = registry.listTools();
        }
        return Result.success(tools);
    }

    /**
     * 按名称查询工具详情。
     *
     * @param name 工具名称
     * @return 工具描述；未注册时返回失败结果「工具不存在」
     */
    @Operation(summary = "获取工具详情")
    @SaCheckPermission("tool:mcp:detail")
    @GetMapping("/tools/detail")
    public Result<McpToolDescriptor> getTool(@RequestParam String name) {
        McpToolDescriptor tool = registry.getTool(name);
        if (tool == null) {
            return Result.fail("工具不存在: " + name);
        }
        return Result.success(tool);
    }

    /**
     * 经 HTTP 执行工具。未注册直接失败；需要审批的工具（非内置）在此 fail-closed
     * 拒绝，提示改走 Agent 审批流程；执行失败只回通用提示，不透传内部错误信息。
     *
     * @param name 工具名称
     * @param params 工具参数，可空
     * @return 执行结果值；工具不存在、需审批或执行失败时返回失败结果
     */
    @Operation(summary = "执行工具")
    @SaCheckPermission("tool:mcp:execute")
    @PostMapping("/tools/execute")
    public Result<Object> executeTool(
            @RequestParam String name, @RequestBody(required = false) Map<String, Object> params) {
        McpToolDescriptor tool = registry.getTool(name);
        if (tool == null) {
            return Result.fail("工具不存在: " + name);
        }
        // 与 Agent 路径一致：需要审批的工具（非内置）不经 HTTP 直接执行；HTTP 入口没有
        // 审批授予流程，fail-closed 拒绝，改走 Agent 审批流程。
        if (toolService.requiresApproval(name)) {
            log.warn("MCP 工具需要审批，HTTP 入口拒绝执行: tool={}", name);
            return Result.fail("工具需要审批，请通过 Agent 审批流程执行");
        }
        ToolService.ToolExecutionResult result = toolService.execute(name, params);
        if (result.success()) {
            return Result.success(result.result());
        }
        log.warn(
                "MCP 工具执行失败: tool={}, errorMessageLength={}",
                name,
                result.errorMessage() == null ? 0 : result.errorMessage().length());
        return Result.fail("工具执行失败，请稍后重试");
    }

    /**
     * 获取注册表中出现过的全部分类。
     *
     * @return 分类名称集合
     */
    @Operation(summary = "获取工具分类")
    @SaCheckPermission("tool:mcp:categories")
    @GetMapping("/categories")
    public Result<Set<String>> getCategories() {
        return Result.success(registry.getCategories());
    }

    /**
     * 获取工具统计：{@code totalTools} 为已注册工具总数，
     * {@code categories} 为分类个数。
     *
     * @return 含 totalTools 与 categories 两项的统计 Map
     */
    @Operation(summary = "获取工具统计")
    @SaCheckPermission("tool:mcp:stats")
    @GetMapping("/stats")
    public Result<Map<String, Object>> getStats() {
        return Result.success(
                Map.of(
                        "totalTools", registry.size(),
                        "categories", registry.getCategories().size()));
    }
}

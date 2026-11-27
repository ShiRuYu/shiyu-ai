package com.shiyu.ai.tooling.implementation.tool.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.shiyu.ai.tooling.contract.api.ToolService;
import com.shiyu.ai.tooling.implementation.tool.ToolServiceImpl;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolRegistry;

import org.junit.jupiter.api.Test;

import java.util.Map;

/**
 * 验证 Mcp 工具 Auto Configuration 相关功能、边界条件、异常路径和协作行为。
 */
class McpToolAutoConfigurationTest {
    @Test
    void registryBeanSharesTheServiceImplementationRegistry() {
        McpToolAutoConfiguration configuration = new McpToolAutoConfiguration();
        ToolServiceImpl implementation = new ToolServiceImpl();
        implementation.init();

        // 市场侧拿到的就是 ToolServiceImpl 持有的注册表：同一实例，不再做快照同步。
        McpToolRegistry registry = configuration.mcpToolRegistry(implementation);
        assertSame(implementation.getDescriptorRegistry(), registry);
        assertEquals(5, registry.size());

        // 注册/注销实时同步到市场侧。
        implementation.registerTool("external.write", "external action", Map.of(), args -> "done");
        assertNotNull(registry.getTool("external.write"));
        implementation.unregisterTool("external.write");
        assertNull(registry.getTool("external.write"));
    }

    @Test
    void nonImplementationServiceGetsAnEmptyRegistry() {
        McpToolAutoConfiguration configuration = new McpToolAutoConfiguration();
        McpToolRegistry registry =
                configuration.mcpToolRegistry(
                        new ToolService() {
                            @Override
                            public ToolExecutionResult execute(
                                    String toolName, java.util.Map<String, Object> parameters) {
                                return new ToolExecutionResult(false, null, "not used");
                            }
                        });
        assertEquals(0, registry.size());
    }
}

package com.shiyu.ai.tooling.implementation.tool.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.shiyu.ai.tooling.contract.api.ToolService;
import com.shiyu.ai.tooling.implementation.tool.ToolServiceImpl;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolRegistry;

import org.junit.jupiter.api.Test;


/**
 * 验证 MCP 工具自动装配：注册表 Bean 与服务实现共享同一注册表、非实现服务得到空注册表。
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

        // 内置工具直接出现在市场侧注册表中。
        assertNotNull(registry.getTool("CALCULATOR"));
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

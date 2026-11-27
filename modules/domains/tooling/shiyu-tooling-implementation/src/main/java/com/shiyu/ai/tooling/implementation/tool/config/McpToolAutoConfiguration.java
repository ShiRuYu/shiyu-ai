package com.shiyu.ai.tooling.implementation.tool.config;

import com.shiyu.ai.tooling.contract.api.ToolService;
import com.shiyu.ai.tooling.implementation.tool.ToolServiceImpl;
import com.shiyu.ai.tooling.implementation.tool.mcp.McpToolRegistry;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 定义 Mcp 工具 Auto 基础设施或应用能力的配置项及装配规则。
 *
 * <p>MCP 工具市场没有自己的描述符副本：{@link #mcpToolRegistry(ToolService)} 直接返回
 * {@link ToolServiceImpl} 持有的唯一注册表，注册/注销只经过 {@code ToolServiceImpl}，
 * 读侧（列表、详情、执行入口）看到的永远是同一份数据，不会静默漂移。
 */
@Slf4j
@Configuration
public class McpToolAutoConfiguration {

    /**
     * 返回 MCP 工具市场使用的注册表：与 ToolServiceImpl 共用同一实例。
     *
     * @param toolService 工具服务；是 {@link ToolServiceImpl} 时返回其持有的注册表。
     * @return 与工具服务同源的工具注册表。
     */
    @Bean
    @ConditionalOnMissingBean
    public McpToolRegistry mcpToolRegistry(ToolService toolService) {
        if (toolService instanceof ToolServiceImpl impl) {
            return impl.getDescriptorRegistry();
        }
        log.warn("ToolService 不是 ToolServiceImpl 实例，MCP 工具市场使用空注册表");
        return new McpToolRegistry();
    }
}

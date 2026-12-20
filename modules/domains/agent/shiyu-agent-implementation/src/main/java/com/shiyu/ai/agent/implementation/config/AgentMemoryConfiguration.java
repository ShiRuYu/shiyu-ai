package com.shiyu.ai.agent.implementation.config;

import com.shiyu.ai.agent.implementation.runtime.model.AgentExecutionContext;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 注册执行记忆上下文 Bean：{@code AgentExecutionContext} 按租户与执行标识在内存中保存对话状态
 * （Caffeine，2 小时未访问过期、上限 10000 条）。
 */
@Configuration
public class AgentMemoryConfiguration {
    /**
     * 创建执行记忆上下文实例，单例由容器保证。
     *
     * @return 新的执行记忆上下文
     */
    @Bean
    public AgentExecutionContext agentExecutionContext() {
        return new AgentExecutionContext();
    }
}

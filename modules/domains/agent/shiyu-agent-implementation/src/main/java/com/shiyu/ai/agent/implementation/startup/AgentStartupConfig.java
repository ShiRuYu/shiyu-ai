package com.shiyu.ai.agent.implementation.startup;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 应用启动后的占位 Runner：仅记录日志说明 Agent 采用惰性加载、定义与版本由领域 seed 数据初始化，
 * 不在启动时预热缓存。
 */
@Slf4j
@Component
public final class AgentStartupConfig implements ApplicationRunner {
    /**
     * 启动完成后记录惰性加载说明日志，不做任何初始化动作。
     *
     * @param args 启动参数，未使用
     */
    @Override
    public void run(ApplicationArguments args) {
        log.info("Agent 使用惰性加载，定义和版本由领域 seed 数据初始化");
    }
}
